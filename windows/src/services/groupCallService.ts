import {
  arrayRemove,
  arrayUnion,
  collection,
  deleteDoc,
  doc,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc,
  updateDoc,
  where,
  type Unsubscribe
} from "firebase/firestore";
import { requireDb } from "../firebase";
import { getSoundPrefs } from "./soundService";
import { timestampToMs, type GroupChat, type UserProfile } from "../types";

export type GroupCallPhase = "idle" | "outgoing" | "incoming" | "connecting" | "connected" | "ended";

export interface GroupCallParticipant {
  uid: string;
  displayName: string;
  username: string;
  initials: string;
  photoUrl?: string;
}

export interface GroupCallDoc {
  id: string;
  groupId?: string;
  groupName: string;
  groupPhotoUrl?: string;
  hostId: string;
  participantUids: string[];
  activeUids: string[];
  invitedUids: string[];
  memberNames?: Record<string, string>;
  memberUsernames?: Record<string, string>;
  memberInitials?: Record<string, string>;
  memberPhotos?: Record<string, string>;
  status: "RINGING" | "ACTIVE" | "ENDED";
  createdAt?: unknown;
  updatedAt?: unknown;
}

export interface GroupCallUiState {
  phase: GroupCallPhase;
  callId: string | null;
  groupName: string;
  groupPhotoUrl?: string;
  hostId: string;
  participantUids: string[];
  activeUids: string[];
  invitedUids: string[];
  memberNames: Record<string, string>;
  memberUsernames: Record<string, string>;
  memberInitials: Record<string, string>;
  memberPhotos: Record<string, string>;
  isMuted: boolean;
  durationSec: number;
  endReason?: string;
}

export const IDLE_GROUP_CALL_STATE: GroupCallUiState = {
  phase: "idle",
  callId: null,
  groupName: "",
  hostId: "",
  participantUids: [],
  activeUids: [],
  invitedUids: [],
  memberNames: {},
  memberUsernames: {},
  memberInitials: {},
  memberPhotos: {},
  isMuted: false,
  durationSec: 0
};

const ICE_SERVERS: RTCIceServer[] = [
  { urls: ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] },
  { urls: ["stun:stun2.l.google.com:19302", "stun:openrelay.metered.ca:80"] },
  {
    urls: "turn:openrelay.metered.ca:80",
    username: "openrelayproject",
    credential: "openrelayproject"
  },
  {
    urls: "turn:openrelay.metered.ca:443",
    username: "openrelayproject",
    credential: "openrelayproject"
  },
  {
    urls: "turn:openrelay.metered.ca:443?transport=tcp",
    username: "openrelayproject",
    credential: "openrelayproject"
  }
];

const STALE_MS = 120_000;

function randomGroupCallId(): string {
  const bytes = new Uint8Array(6);
  crypto.getRandomValues(bytes);
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `gcall_${Date.now()}_${hex}`;
}

class GroupRingtone {
  private ctx: AudioContext | null = null;
  private timer: number | null = null;

  start(mode: "incoming" | "outgoing"): void {
    this.stop();
    if (mode === "incoming" && !getSoundPrefs().callRingtoneEnabled) return;
    try {
      const ctx = new AudioContext();
      this.ctx = ctx;
      const playBurst = () => {
        if (!this.ctx || this.ctx.state === "closed") return;
        const now = this.ctx.currentTime;
        const osc = this.ctx.createOscillator();
        const gain = this.ctx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(mode === "incoming" ? 520 : 440, now);
        if (mode === "incoming") {
          osc.frequency.setValueAtTime(660, now + 0.14);
        }
        gain.gain.setValueAtTime(0.001, now);
        gain.gain.exponentialRampToValueAtTime(0.055, now + 0.04);
        gain.gain.exponentialRampToValueAtTime(0.001, now + 0.36);
        osc.connect(gain);
        gain.connect(this.ctx.destination);
        osc.start(now);
        osc.stop(now + 0.38);
      };
      playBurst();
      this.timer = window.setInterval(playBurst, mode === "incoming" ? 2100 : 2800);
    } catch {
      // AudioContext unavailable
    }
  }

  stop(): void {
    if (this.timer !== null) {
      clearInterval(this.timer);
      this.timer = null;
    }
    if (this.ctx) {
      this.ctx.close().catch(() => {});
      this.ctx = null;
    }
  }
}

interface Callbacks {
  onStateChange: (state: GroupCallUiState) => void;
  onIncomingNotify?: (doc: GroupCallDoc) => void;
  onError?: (msg: string) => void;
}

export class DesktopGroupCallController {
  private myUid = "";
  private state: GroupCallUiState = IDLE_GROUP_CALL_STATE;
  private cb: Callbacks;
  private ringtone = new GroupRingtone();
  private localStream: MediaStream | null = null;
  private peers = new Map<string, RTCPeerConnection>();
  private remoteAudios = new Map<string, HTMLAudioElement>();
  private pendingIce = new Map<string, RTCIceCandidateInit[]>();
  private handledSignals = new Set<string>();
  private activeCallUnsub: Unsubscribe | null = null;
  private signalsUnsub: Unsubscribe | null = null;
  private durationTimer: number | null = null;
  private resetTimer: number | null = null;
  private declinedIds = new Set<string>();
  private pendingIncoming: GroupCallDoc | null = null;
  private isMuted = false;

  constructor(cb: Callbacks) {
    this.cb = cb;
  }

  private emit(next: GroupCallUiState): void {
    this.state = next;
    this.cb.onStateChange(next);
  }

  observeIncomingGroupCalls(myUid: string): Unsubscribe {
    this.myUid = myUid;
    const db = requireDb();
    const q = query(
      collection(db, "groupCalls"),
      where("participantUids", "array-contains", myUid)
    );
    return onSnapshot(
      q,
      (snap) => {
        if (this.state.phase !== "idle") return;
        const now = Date.now();
        for (const ch of snap.docChanges()) {
          if (ch.type === "removed") continue;
          const raw = ch.doc.data() as Omit<GroupCallDoc, "id">;
          const docData: GroupCallDoc = { id: ch.doc.id, ...raw };
          if (this.declinedIds.has(docData.id)) continue;
          if (docData.status === "ENDED") continue;
          if (!docData.invitedUids?.includes(myUid)) continue;
          if (docData.activeUids?.includes(myUid)) continue;
          const createdMs = timestampToMs(docData.createdAt);
          if (createdMs > 0 && now - createdMs > STALE_MS) continue;
          this.pendingIncoming = docData;
          this.ringtone.start("incoming");
          this.emit({
            phase: "incoming",
            callId: docData.id,
            groupName: docData.groupName || "Group Call",
            groupPhotoUrl: docData.groupPhotoUrl,
            hostId: docData.hostId,
            participantUids: docData.participantUids || [],
            activeUids: docData.activeUids || [],
            invitedUids: docData.invitedUids || [],
            memberNames: docData.memberNames || {},
            memberUsernames: docData.memberUsernames || {},
            memberInitials: docData.memberInitials || {},
            memberPhotos: docData.memberPhotos || {},
            isMuted: false,
            durationSec: 0
          });
          this.cb.onIncomingNotify?.(docData);
          break;
        }
      },
      (err) => {
        console.warn("Incoming group call listener error:", err);
      }
    );
  }

  async startFromGroup(me: UserProfile, group: GroupChat): Promise<void> {
    if (this.state.phase !== "idle") {
      this.cb.onError?.("Already in a call.");
      return;
    }
    const others = group.memberUids.filter((u) => u && u !== me.userId);
    if (others.length === 0) {
      this.cb.onError?.("Add members to this group to start a voice call.");
      return;
    }
    const participants: GroupCallParticipant[] = group.memberUids.slice(0, 12).map((uid) => {
      if (uid === me.userId) {
        return {
          uid,
          displayName: me.displayName,
          username: me.username,
          initials: me.avatarInitials,
          photoUrl: me.photoUrl
        };
      }
      const m = group.members?.[uid];
      return {
        uid,
        displayName: m?.displayName || "Member",
        username: m?.username || "user",
        initials: m?.initials || "?",
        photoUrl: m?.photoUrl
      };
    });
    await this.createGroupCall(me, group.name, group.id, group.photoUrl, participants);
  }

  async startAdHocGroupCall(
    me: UserProfile,
    callTitle: string,
    invitees: GroupCallParticipant[],
    delayStartMs = 0
  ): Promise<void> {
    if (this.state.phase !== "idle") {
      this.cb.onError?.("End current call first.");
      return;
    }
    const all: GroupCallParticipant[] = [
      {
        uid: me.userId,
        displayName: me.displayName,
        username: me.username,
        initials: me.avatarInitials,
        photoUrl: me.photoUrl
      },
      ...invitees.filter((p) => p.uid !== me.userId)
    ].slice(0, 12);
    if (all.length < 2) {
      this.cb.onError?.("Select at least one person to call.");
      return;
    }
    if (delayStartMs > 0) {
      await new Promise((r) => window.setTimeout(r, delayStartMs));
    }
    await this.createGroupCall(me, callTitle.slice(0, 58) || "Group Voice Call", "", undefined, all);
  }

  private async createGroupCall(
    me: UserProfile,
    groupName: string,
    groupId: string,
    groupPhotoUrl: string | undefined,
    participants: GroupCallParticipant[]
  ): Promise<void> {
    this.myUid = me.userId;
    try {
      await this.ensureMic();
    } catch {
      this.cb.onError?.("Microphone permission required for voice calls.");
      return;
    }

    const callId = randomGroupCallId();
    const participantUids = Array.from(new Set(participants.map((p) => p.uid)));
    const invitedUids = participantUids.filter((u) => u !== me.userId);
    const memberNames: Record<string, string> = {};
    const memberUsernames: Record<string, string> = {};
    const memberInitials: Record<string, string> = {};
    const memberPhotos: Record<string, string> = {};
    for (const p of participants) {
      memberNames[p.uid] = p.displayName.slice(0, 48);
      memberUsernames[p.uid] = p.username.slice(0, 32);
      memberInitials[p.uid] = (p.initials || "K").slice(0, 4);
      if (p.photoUrl && p.photoUrl.length < 180_000) {
        memberPhotos[p.uid] = p.photoUrl;
      }
    }

    const payload: Record<string, unknown> = {
      groupId,
      groupName: groupName.slice(0, 58) || "Group Voice Call",
      hostId: me.userId,
      participantUids,
      activeUids: [me.userId],
      invitedUids,
      memberNames,
      memberUsernames,
      memberInitials,
      memberPhotos,
      status: "RINGING",
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    };
    if (groupPhotoUrl && groupPhotoUrl.length < 180_000) {
      payload.groupPhotoUrl = groupPhotoUrl;
    }

    this.isMuted = false;
    this.ringtone.start("outgoing");
    this.emit({
      phase: "outgoing",
      callId,
      groupName: String(payload.groupName),
      groupPhotoUrl,
      hostId: me.userId,
      participantUids,
      activeUids: [me.userId],
      invitedUids,
      memberNames,
      memberUsernames,
      memberInitials,
      memberPhotos,
      isMuted: false,
      durationSec: 0
    });

    try {
      await setDoc(doc(requireDb(), "groupCalls", callId), payload);
      this.subscribeToActiveCall(callId);
    } catch {
      this.cleanup("Could not start group call");
    }
  }

  async inviteParticipant(p: GroupCallParticipant): Promise<void> {
    const callId = this.state.callId;
    if (!callId || this.state.phase === "idle" || this.state.phase === "ended") return;
    if (this.state.participantUids.includes(p.uid)) {
      this.cb.onError?.(`@${p.username} is already in this call.`);
      return;
    }
    if (this.state.participantUids.length >= 12) {
      this.cb.onError?.("Maximum 12 participants per call.");
      return;
    }
    try {
      const updates: Record<string, unknown> = {
        participantUids: arrayUnion(p.uid),
        invitedUids: arrayUnion(p.uid),
        [`memberNames.${p.uid}`]: p.displayName.slice(0, 48),
        [`memberUsernames.${p.uid}`]: p.username.slice(0, 32),
        [`memberInitials.${p.uid}`]: (p.initials || "K").slice(0, 4),
        updatedAt: serverTimestamp()
      };
      if (p.photoUrl && p.photoUrl.length < 180_000) {
        updates[`memberPhotos.${p.uid}`] = p.photoUrl;
      }
      await updateDoc(doc(requireDb(), "groupCalls", callId), updates);
    } catch {
      this.cb.onError?.("Could not add participant.");
    }
  }

  async acceptIncoming(): Promise<void> {
    const callDoc = this.pendingIncoming;
    const callId = this.state.callId || callDoc?.id;
    if (!callId) return;
    this.ringtone.stop();
    try {
      await this.ensureMic();
    } catch {
      this.cb.onError?.("Microphone permission required to join call.");
      return;
    }
    this.emit({ ...this.state, phase: "connecting" });
    try {
      await updateDoc(doc(requireDb(), "groupCalls", callId), {
        activeUids: arrayUnion(this.myUid),
        invitedUids: arrayRemove(this.myUid),
        status: "ACTIVE",
        updatedAt: serverTimestamp()
      });
      this.subscribeToActiveCall(callId);
    } catch {
      this.cleanup("Could not join call");
    }
  }

  async declineIncoming(): Promise<void> {
    const callId = this.state.callId;
    this.ringtone.stop();
    if (callId) {
      this.declinedIds.add(callId);
      updateDoc(doc(requireDb(), "groupCalls", callId), {
        invitedUids: arrayRemove(this.myUid),
        updatedAt: serverTimestamp()
      }).catch(() => {});
    }
    this.pendingIncoming = null;
    this.emit(IDLE_GROUP_CALL_STATE);
  }

  async leaveCall(): Promise<void> {
    const callId = this.state.callId;
    if (!callId) {
      this.cleanup();
      return;
    }
    const remainingActive = this.state.activeUids.filter((u) => u !== this.myUid);
    const shouldEnd = remainingActive.length === 0;
    try {
      await updateDoc(doc(requireDb(), "groupCalls", callId), {
        activeUids: arrayRemove(this.myUid),
        invitedUids: arrayRemove(this.myUid),
        ...(shouldEnd ? { status: "ENDED" } : {}),
        updatedAt: serverTimestamp()
      });
    } catch {
      // ignore
    }
    this.cleanup("Left group call");
  }

  toggleMute(): void {
    this.isMuted = !this.isMuted;
    this.localStream?.getAudioTracks().forEach((t) => {
      t.enabled = !this.isMuted;
    });
    if (this.state.phase !== "idle") {
      this.emit({ ...this.state, isMuted: this.isMuted });
    }
  }

  private async ensureMic(): Promise<MediaStream> {
    if (this.localStream) return this.localStream;
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
      video: false
    });
    stream.getAudioTracks().forEach((t) => {
      t.enabled = !this.isMuted;
    });
    this.localStream = stream;
    return stream;
  }

  private subscribeToActiveCall(callId: string): void {
    this.activeCallUnsub?.();
    this.signalsUnsub?.();
    const db = requireDb();

    this.activeCallUnsub = onSnapshot(doc(db, "groupCalls", callId), (snap) => {
      if (!snap.exists()) {
        this.cleanup("Call ended");
        return;
      }
      const data = snap.data() as Omit<GroupCallDoc, "id">;
      if (data.status === "ENDED") {
        this.cleanup("Call ended");
        return;
      }
      const activeUids = data.activeUids || [];
      const othersActive = activeUids.filter((u) => u !== this.myUid);
      let nextPhase: GroupCallPhase = this.state.phase;
      if (othersActive.length > 0) {
        this.ringtone.stop();
        nextPhase = "connected";
        this.startDurationTimer();
      } else if (this.state.phase === "connected" && (data.invitedUids || []).length === 0) {
        this.cleanup("Call ended");
        return;
      }

      this.emit({
        phase: nextPhase,
        callId,
        groupName: data.groupName || "Group Call",
        groupPhotoUrl: data.groupPhotoUrl,
        hostId: data.hostId,
        participantUids: data.participantUids || [],
        activeUids,
        invitedUids: data.invitedUids || [],
        memberNames: data.memberNames || {},
        memberUsernames: data.memberUsernames || {},
        memberInitials: data.memberInitials || {},
        memberPhotos: data.memberPhotos || {},
        isMuted: this.isMuted,
        durationSec: this.state.durationSec
      });

      // Establish WebRTC mesh connections with active peers
      for (const peerUid of othersActive) {
        if (!this.peers.has(peerUid) && this.myUid < peerUid) {
          this.createOfferForPeer(callId, peerUid).catch(() => {});
        }
      }
      // Remove departed peers
      for (const [peerUid, pc] of this.peers.entries()) {
        if (!othersActive.includes(peerUid)) {
          pc.close();
          this.peers.delete(peerUid);
          this.remoteAudios.get(peerUid)?.remove();
          this.remoteAudios.delete(peerUid);
        }
      }
    });

    const sigQ = query(
      collection(db, "groupCalls", callId, "signals"),
      where("toUid", "==", this.myUid)
    );
    this.signalsUnsub = onSnapshot(sigQ, (snap) => {
      for (const ch of snap.docChanges()) {
        if (ch.type !== "added") continue;
        if (this.handledSignals.has(ch.doc.id)) continue;
        this.handledSignals.add(ch.doc.id);
        const s = ch.doc.data() as {
          fromUid: string;
          type: "OFFER" | "ANSWER" | "ICE";
          sdp?: string;
          candidate?: string;
          sdpMid?: string | null;
          sdpMLineIndex?: number | null;
        };
        this.handleSignal(callId, s).catch(() => {});
        deleteDoc(ch.doc.ref).catch(() => {});
      }
    });
  }

  private createPeerConnection(callId: string, peerUid: string): RTCPeerConnection {
    const existing = this.peers.get(peerUid);
    if (existing) return existing;

    const pc = new RTCPeerConnection({ iceServers: ICE_SERVERS });
    this.localStream?.getTracks().forEach((track) => {
      if (this.localStream) pc.addTrack(track, this.localStream);
    });

    pc.onicecandidate = (ev) => {
      if (!ev.candidate) return;
      const sigRef = doc(collection(requireDb(), "groupCalls", callId, "signals"));
      setDoc(sigRef, {
        fromUid: this.myUid,
        toUid: peerUid,
        type: "ICE",
        candidate: ev.candidate.candidate,
        sdpMid: ev.candidate.sdpMid ?? "",
        sdpMLineIndex: ev.candidate.sdpMLineIndex ?? 0,
        createdAt: serverTimestamp()
      }).catch(() => {});
    };

    pc.ontrack = (ev) => {
      const stream = ev.streams[0] || new MediaStream([ev.track]);
      let audio = this.remoteAudios.get(peerUid);
      if (!audio) {
        audio = document.createElement("audio");
        audio.autoplay = true;
        audio.setAttribute("playsinline", "true");
        audio.style.display = "none";
        document.body.appendChild(audio);
        this.remoteAudios.set(peerUid, audio);
      }
      audio.srcObject = stream;
      audio.play().catch(() => {});
    };

    this.peers.set(peerUid, pc);
    return pc;
  }

  private async createOfferForPeer(callId: string, peerUid: string): Promise<void> {
    const pc = this.createPeerConnection(callId, peerUid);
    const offer = await pc.createOffer({ offerToReceiveAudio: true });
    await pc.setLocalDescription(offer);
    const sigRef = doc(collection(requireDb(), "groupCalls", callId, "signals"));
    await setDoc(sigRef, {
      fromUid: this.myUid,
      toUid: peerUid,
      type: "OFFER",
      sdp: offer.sdp || "",
      createdAt: serverTimestamp()
    });
  }

  private async handleSignal(
    callId: string,
    s: {
      fromUid: string;
      type: "OFFER" | "ANSWER" | "ICE";
      sdp?: string;
      candidate?: string;
      sdpMid?: string | null;
      sdpMLineIndex?: number | null;
    }
  ): Promise<void> {
    const pc = this.createPeerConnection(callId, s.fromUid);
    if (s.type === "OFFER" && s.sdp) {
      await pc.setRemoteDescription({ type: "offer", sdp: s.sdp });
      await this.flushPendingIce(s.fromUid, pc);
      const answer = await pc.createAnswer();
      await pc.setLocalDescription(answer);
      const sigRef = doc(collection(requireDb(), "groupCalls", callId, "signals"));
      await setDoc(sigRef, {
        fromUid: this.myUid,
        toUid: s.fromUid,
        type: "ANSWER",
        sdp: answer.sdp || "",
        createdAt: serverTimestamp()
      });
    } else if (s.type === "ANSWER" && s.sdp) {
      if (pc.signalingState === "have-local-offer") {
        await pc.setRemoteDescription({ type: "answer", sdp: s.sdp });
        await this.flushPendingIce(s.fromUid, pc);
      }
    } else if (s.type === "ICE" && s.candidate) {
      const init: RTCIceCandidateInit = {
        candidate: s.candidate,
        sdpMid: s.sdpMid || undefined,
        sdpMLineIndex: s.sdpMLineIndex ?? undefined
      };
      if (pc.remoteDescription) {
        await pc.addIceCandidate(init).catch(() => {});
      } else {
        const list = this.pendingIce.get(s.fromUid) || [];
        list.push(init);
        this.pendingIce.set(s.fromUid, list);
      }
    }
  }

  private async flushPendingIce(peerUid: string, pc: RTCPeerConnection): Promise<void> {
    const list = this.pendingIce.get(peerUid);
    if (!list) return;
    this.pendingIce.delete(peerUid);
    for (const c of list) {
      await pc.addIceCandidate(c).catch(() => {});
    }
  }

  private startDurationTimer(): void {
    if (this.durationTimer !== null) return;
    this.durationTimer = window.setInterval(() => {
      if (this.state.phase === "connected") {
        this.emit({ ...this.state, durationSec: this.state.durationSec + 1 });
      }
    }, 1000);
  }

  private cleanup(reason?: string): void {
    this.ringtone.stop();
    this.activeCallUnsub?.();
    this.activeCallUnsub = null;
    this.signalsUnsub?.();
    this.signalsUnsub = null;
    if (this.durationTimer !== null) {
      clearInterval(this.durationTimer);
      this.durationTimer = null;
    }
    this.peers.forEach((pc) => pc.close());
    this.peers.clear();
    this.remoteAudios.forEach((a) => {
      a.srcObject = null;
      a.remove();
    });
    this.remoteAudios.clear();
    this.pendingIce.clear();
    this.handledSignals.clear();
    this.localStream?.getTracks().forEach((t) => t.stop());
    this.localStream = null;
    this.pendingIncoming = null;

    if (reason) {
      this.emit({ ...this.state, phase: "ended", endReason: reason });
      if (this.resetTimer !== null) clearTimeout(this.resetTimer);
      this.resetTimer = window.setTimeout(() => {
        this.emit(IDLE_GROUP_CALL_STATE);
      }, 2000);
    } else {
      this.emit(IDLE_GROUP_CALL_STATE);
    }
  }

  dispose(): void {
    if (this.resetTimer !== null) {
      clearTimeout(this.resetTimer);
      this.resetTimer = null;
    }
    this.cleanup();
  }
}

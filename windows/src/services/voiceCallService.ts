import {
  collection,
  deleteDoc,
  doc,
  getDocs,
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
import { conversationIdFor, timestampToMs, type Conversation, type UserProfile } from "../types";

export type CallStatus = "RINGING" | "ACCEPTED" | "DECLINED" | "ENDED" | "MISSED";

export type CallPhase = "idle" | "outgoing" | "incoming" | "connecting" | "connected" | "ended";

export interface CallDoc {
  id: string;
  conversationId: string;
  participantUids: string[];
  callerId: string;
  calleeId: string;
  callerDisplayName: string;
  calleeDisplayName: string;
  callerUsername: string;
  calleeUsername: string;
  callerInitials: string;
  calleeInitials: string;
  callerPhotoUrl?: string;
  calleePhotoUrl?: string;
  status: CallStatus;
  offerSdp: string;
  answerSdp?: string;
  createdAt?: unknown;
  updatedAt?: unknown;
}

export interface CallUiState {
  phase: CallPhase;
  callId: string | null;
  isCaller: boolean;
  peerUid: string;
  peerDisplayName: string;
  peerUsername: string;
  peerInitials: string;
  peerPhotoUrl?: string;
  isMuted: boolean;
  durationSec: number;
  endReason?: string;
}

export const IDLE_CALL_STATE: CallUiState = {
  phase: "idle",
  callId: null,
  isCaller: false,
  peerUid: "",
  peerDisplayName: "",
  peerUsername: "",
  peerInitials: "WZ",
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

const STALE_RING_MS = 120_000;
const OUTGOING_TIMEOUT_MS = 45_000;
const CONNECTING_TIMEOUT_MS = 30_000;
const CLEANUP_DELAY_MS = 2_500;

function randomCallId(): string {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `call_${Date.now()}_${hex}`;
}

function peerFromCallDoc(call: CallDoc, myUid: string) {
  const isCaller = call.callerId === myUid;
  return {
    isCaller,
    peerUid: isCaller ? call.calleeId : call.callerId,
    peerDisplayName: isCaller ? call.calleeDisplayName : call.callerDisplayName,
    peerUsername: isCaller ? call.calleeUsername : call.callerUsername,
    peerInitials: isCaller ? call.calleeInitials : call.callerInitials,
    peerPhotoUrl: isCaller ? call.calleePhotoUrl : call.callerPhotoUrl
  };
}

class SubtleRingtone {
  private ctx: AudioContext | null = null;
  private timer: number | null = null;

  start(mode: "incoming" | "outgoing"): void {
    this.stop();
    if (mode === "incoming" && !getSoundPrefs().callRingtoneEnabled) return;
    try {
      const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (!AudioCtx) return;
      this.ctx = new AudioCtx();
      const pulse = () => {
        if (!this.ctx) return;
        if (this.ctx.state === "suspended") {
          this.ctx.resume().catch(() => {});
        }
        const now = this.ctx.currentTime;
        const osc = this.ctx.createOscillator();
        const gain = this.ctx.createGain();
        osc.type = "sine";
        if (mode === "incoming") {
          osc.frequency.setValueAtTime(660, now);
          osc.frequency.setValueAtTime(880, now + 0.16);
          gain.gain.setValueAtTime(0.0001, now);
          gain.gain.exponentialRampToValueAtTime(0.08, now + 0.04);
          gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.55);
          osc.connect(gain);
          gain.connect(this.ctx.destination);
          osc.start(now);
          osc.stop(now + 0.58);
        } else {
          osc.frequency.setValueAtTime(440, now);
          gain.gain.setValueAtTime(0.0001, now);
          gain.gain.exponentialRampToValueAtTime(0.045, now + 0.04);
          gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.65);
          osc.connect(gain);
          gain.connect(this.ctx.destination);
          osc.start(now);
          osc.stop(now + 0.68);
        }
      };
      pulse();
      this.timer = window.setInterval(pulse, mode === "incoming" ? 2100 : 2800);
    } catch {
      // AudioContext unavailable or blocked before gesture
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

export class DesktopVoiceCallController {
  private pc: RTCPeerConnection | null = null;
  private localStream: MediaStream | null = null;
  private remoteStream: MediaStream | null = null;
  private remoteAudioEl: HTMLAudioElement | null = null;
  private callDocUnsub: Unsubscribe | null = null;
  private remoteCandUnsub: Unsubscribe | null = null;
  private pendingRemoteCandidates: RTCIceCandidateInit[] = [];
  private pendingLocalCandidates: Array<{ candId: string; payload: Record<string, unknown> }> = [];
  private remoteDescSet = false;
  private callDocCreated = false;
  private addedCandidateIds = new Set<string>();
  private state: CallUiState = IDLE_CALL_STATE;
  private incomingCallDoc: CallDoc | null = null;
  private durationTimer: number | null = null;
  private timeoutTimer: number | null = null;
  private resetTimer: number | null = null;
  private ringtone = new SubtleRingtone();
  private myUid = "";
  private onStateChange: (state: CallUiState) => void;
  private onIncomingNotify?: (call: CallDoc) => void;
  private onError?: (msg: string) => void;

  constructor(opts: {
    onStateChange: (state: CallUiState) => void;
    onIncomingNotify?: (call: CallDoc) => void;
    onError?: (msg: string) => void;
  }) {
    this.onStateChange = opts.onStateChange;
    this.onIncomingNotify = opts.onIncomingNotify;
    this.onError = opts.onError;
  }

  attachAudioElement(el: HTMLAudioElement | null): void {
    this.remoteAudioEl = el;
    if (el && this.remoteStream) {
      el.srcObject = this.remoteStream;
      el.play().catch(() => {});
    }
  }

  private emit(next: CallUiState): void {
    this.state = next;
    this.onStateChange(next);
  }

  private clearTimers(): void {
    if (this.durationTimer !== null) {
      clearInterval(this.durationTimer);
      this.durationTimer = null;
    }
    if (this.timeoutTimer !== null) {
      clearTimeout(this.timeoutTimer);
      this.timeoutTimer = null;
    }
    if (this.resetTimer !== null) {
      clearTimeout(this.resetTimer);
      this.resetTimer = null;
    }
  }

  private startDurationTimer(): void {
    if (this.durationTimer !== null) return;
    const startedAt = Date.now();
    this.durationTimer = window.setInterval(() => {
      if (this.state.phase === "connected") {
        this.emit({
          ...this.state,
          durationSec: Math.max(0, Math.floor((Date.now() - startedAt) / 1000))
        });
      }
    }, 1000);
  }

  observeIncomingCalls(myUid: string): Unsubscribe {
    this.myUid = myUid;
    const db = requireDb();
    const q = query(
      collection(db, "calls"),
      where("participantUids", "array-contains", myUid)
    );
    return onSnapshot(
      q,
      (snap) => {
        const now = Date.now();
        let ringingForMe: CallDoc | null = null;
        snap.docs.forEach((d) => {
          const data = { id: d.id, ...(d.data() as Omit<CallDoc, "id">) };
          const createdMs = timestampToMs(data.createdAt as never);
          const isFresh = createdMs === 0 || now - createdMs <= STALE_RING_MS;
          if (data.status === "RINGING" && data.calleeId === myUid && isFresh) {
            if (!ringingForMe || createdMs > timestampToMs(ringingForMe.createdAt as never)) {
              ringingForMe = data;
            }
          }
        });

        if (ringingForMe && this.state.phase === "idle") {
          const docData = ringingForMe as CallDoc;
          this.incomingCallDoc = docData;
          const info = peerFromCallDoc(docData, myUid);
          this.ringtone.start("incoming");
          this.emit({
            phase: "incoming",
            callId: docData.id,
            isCaller: false,
            peerUid: info.peerUid,
            peerDisplayName: info.peerDisplayName,
            peerUsername: info.peerUsername,
            peerInitials: info.peerInitials,
            peerPhotoUrl: info.peerPhotoUrl,
            isMuted: false,
            durationSec: 0
          });
          this.onIncomingNotify?.(docData);
          this.watchCallDoc(docData.id, myUid, false);
        }
      },
      (err) => {
        if ((err as { code?: string })?.code === "permission-denied") {
          this.onError?.("Call listener permission denied. Check Firestore rules or retry.");
        }
      }
    );
  }

  private async acquireAudioStream(): Promise<MediaStream> {
    if (!navigator.mediaDevices?.getUserMedia) {
      throw new Error("Microphone is not supported on this device.");
    }
    return navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true
      },
      video: false
    });
  }

  private createPeerConnection(callId: string, participantUids: string[], isCaller: boolean): RTCPeerConnection {
    const pc = new RTCPeerConnection({
      iceServers: ICE_SERVERS,
      iceCandidatePoolSize: 4
    });
    const db = requireDb();
    const myCandCol = isCaller ? "callerCandidates" : "calleeCandidates";

    this.remoteStream = new MediaStream();
    pc.ontrack = (event) => {
      event.streams[0]?.getAudioTracks().forEach((track) => {
        this.remoteStream?.addTrack(track);
      });
      if (!event.streams[0] && event.track.kind === "audio") {
        this.remoteStream?.addTrack(event.track);
      }
      if (this.remoteAudioEl && this.remoteStream) {
        this.remoteAudioEl.srcObject = this.remoteStream;
        this.remoteAudioEl.play().catch(() => {});
      }
    };

    pc.onicecandidate = (event) => {
      if (!event.candidate || !event.candidate.candidate) return;
      const candId = `c_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;
      const payload: Record<string, unknown> = {
        participantUids,
        senderId: this.myUid,
        candidate: event.candidate.candidate,
        sdpMLineIndex: event.candidate.sdpMLineIndex ?? 0,
        createdAt: serverTimestamp()
      };
      if (event.candidate.sdpMid) {
        payload.sdpMid = event.candidate.sdpMid;
      }
      if (!this.callDocCreated) {
        this.pendingLocalCandidates.push({ candId, payload });
        return;
      }
      setDoc(doc(db, "calls", callId, myCandCol, candId), payload).catch(() => {});
    };

    const handleConnected = () => {
      if (this.state.callId !== callId) return;
      this.ringtone.stop();
      if (this.timeoutTimer !== null) {
        clearTimeout(this.timeoutTimer);
        this.timeoutTimer = null;
      }
      if (this.state.phase !== "connected") {
        this.emit({ ...this.state, phase: "connected" });
        this.startDurationTimer();
      }
    };

    const handleFailed = () => {
      if (this.state.callId !== callId) return;
      if (this.state.phase === "connected" || this.state.phase === "connecting") {
        this.endCurrentCall("Call disconnected");
      }
    };

    pc.onconnectionstatechange = () => {
      if (pc.connectionState === "connected") {
        handleConnected();
      } else if (pc.connectionState === "failed" || pc.connectionState === "closed") {
        handleFailed();
      }
    };

    pc.oniceconnectionstatechange = () => {
      if (pc.iceConnectionState === "connected" || pc.iceConnectionState === "completed") {
        handleConnected();
      } else if (pc.iceConnectionState === "failed") {
        handleFailed();
      }
    };

    return pc;
  }

  private flushPendingLocalCandidates(callId: string, isCaller: boolean): void {
    const db = requireDb();
    const myCandCol = isCaller ? "callerCandidates" : "calleeCandidates";
    const queued = [...this.pendingLocalCandidates];
    this.pendingLocalCandidates = [];
    for (const { candId, payload } of queued) {
      setDoc(doc(db, "calls", callId, myCandCol, candId), payload).catch(() => {});
    }
  }

  private startConnectingTimeout(callId: string): void {
    if (this.timeoutTimer !== null) {
      clearTimeout(this.timeoutTimer);
    }
    this.timeoutTimer = window.setTimeout(() => {
      if (this.state.callId === callId && this.state.phase === "connecting") {
        this.endCurrentCall("Connection failed");
      }
    }, CONNECTING_TIMEOUT_MS);
  }

  private async flushPendingCandidates(): Promise<void> {
    if (!this.pc || !this.remoteDescSet) return;
    const queued = [...this.pendingRemoteCandidates];
    this.pendingRemoteCandidates = [];
    for (const c of queued) {
      try {
        await this.pc.addIceCandidate(new RTCIceCandidate(c));
      } catch {
        // Ignore stale ICE candidate
      }
    }
  }

  private watchRemoteCandidates(callId: string, myUid: string, isCaller: boolean): void {
    const db = requireDb();
    const remoteCol = isCaller ? "calleeCandidates" : "callerCandidates";
    const q = query(
      collection(db, "calls", callId, remoteCol),
      where("participantUids", "array-contains", myUid)
    );
    this.remoteCandUnsub = onSnapshot(q, (snap) => {
      snap.docChanges().forEach(async (change) => {
        if (change.type !== "added") return;
        if (this.addedCandidateIds.has(change.doc.id)) return;
        this.addedCandidateIds.add(change.doc.id);
        const data = change.doc.data();
        const candInit: RTCIceCandidateInit = {
          candidate: String(data.candidate || ""),
          sdpMid: typeof data.sdpMid === "string" ? data.sdpMid : null,
          sdpMLineIndex: typeof data.sdpMLineIndex === "number" ? data.sdpMLineIndex : 0
        };
        if (!candInit.candidate) return;
        if (this.pc && this.remoteDescSet) {
          try {
            await this.pc.addIceCandidate(new RTCIceCandidate(candInit));
          } catch {
            // Ignore malformed or late candidate
          }
        } else {
          this.pendingRemoteCandidates.push(candInit);
        }
      });
    });
  }

  private watchCallDoc(callId: string, myUid: string, isCaller: boolean): void {
    const db = requireDb();
    this.callDocUnsub?.();
    this.callDocUnsub = onSnapshot(doc(db, "calls", callId), async (snap) => {
      if (!snap.exists()) {
        if (this.state.callId === callId && this.state.phase !== "ended" && this.state.phase !== "idle") {
          this.teardownMediaAndSubs();
          this.emitEnded("Call ended");
        }
        return;
      }
      const data = snap.data() as Omit<CallDoc, "id">;
      if (isCaller && this.state.callId === callId && data.answerSdp && this.pc && !this.remoteDescSet) {
        try {
          this.ringtone.stop();
          await this.pc.setRemoteDescription(new RTCSessionDescription({ type: "answer", sdp: data.answerSdp }));
          this.remoteDescSet = true;
          this.emit({ ...this.state, phase: "connecting" });
          this.startConnectingTimeout(callId);
          await this.flushPendingCandidates();
        } catch {
          this.endCurrentCall("Connection failed");
          return;
        }
      }
      if (
        (data.status === "DECLINED" || data.status === "ENDED" || data.status === "MISSED") &&
        this.state.callId === callId &&
        this.state.phase !== "ended"
      ) {
        const label =
          data.status === "DECLINED"
            ? "Call declined"
            : data.status === "MISSED"
              ? "No answer"
              : "Call ended";
        this.teardownMediaAndSubs();
        this.emitEnded(label);
      }
    });
    if (isCaller) {
      this.watchRemoteCandidates(callId, myUid, true);
    }
  }

  async startOutgoingCall(me: UserProfile, conv: Conversation): Promise<void> {
    if (this.state.phase !== "idle") return;
    const isMeA = conv.userA === me.userId;
    const peerUid = isMeA ? conv.userB : conv.userA;
    const peerDisplayName = isMeA ? conv.displayNameB : conv.displayNameA;
    const peerUsername = isMeA ? conv.usernameB : conv.usernameA;
    const peerInitials = isMeA ? conv.initialsB : conv.initialsA;
    const peerPhotoUrl = isMeA ? conv.photoUrlB : conv.photoUrlA;

    this.myUid = me.userId;
    const callId = randomCallId();
    const sortedUids = [me.userId, peerUid].sort();
    const convId = conversationIdFor(me.userId, peerUid);

    try {
      this.localStream = await this.acquireAudioStream();
      this.remoteDescSet = false;
      this.callDocCreated = false;
      this.pendingRemoteCandidates = [];
      this.pendingLocalCandidates = [];
      this.addedCandidateIds.clear();

      this.pc = this.createPeerConnection(callId, sortedUids, true);
      this.localStream.getAudioTracks().forEach((track) => {
        this.pc?.addTrack(track, this.localStream!);
      });

      const offer = await this.pc.createOffer({
        offerToReceiveAudio: true,
        offerToReceiveVideo: false
      });
      await this.pc.setLocalDescription(offer);

      const db = requireDb();
      const payload: Record<string, unknown> = {
        conversationId: convId,
        participantUids: sortedUids,
        callerId: me.userId,
        calleeId: peerUid,
        callerDisplayName: me.displayName.slice(0, 50),
        calleeDisplayName: peerDisplayName.slice(0, 50),
        callerUsername: me.username,
        calleeUsername: peerUsername,
        callerInitials: (me.avatarInitials || "WZ").slice(0, 3),
        calleeInitials: (peerInitials || "WZ").slice(0, 3),
        status: "RINGING",
        offerSdp: offer.sdp || "",
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      };
      if (me.photoUrl && me.photoUrl.length <= 80000) payload.callerPhotoUrl = me.photoUrl;
      if (peerPhotoUrl && peerPhotoUrl.length <= 80000) payload.calleePhotoUrl = peerPhotoUrl;

      await setDoc(doc(db, "calls", callId), payload);
      this.callDocCreated = true;

      this.ringtone.start("outgoing");
      this.emit({
        phase: "outgoing",
        callId,
        isCaller: true,
        peerUid,
        peerDisplayName,
        peerUsername,
        peerInitials,
        peerPhotoUrl,
        isMuted: false,
        durationSec: 0
      });

      this.flushPendingLocalCandidates(callId, true);
      this.watchCallDoc(callId, me.userId, true);

      this.timeoutTimer = window.setTimeout(() => {
        if (this.state.callId === callId && this.state.phase === "outgoing") {
          this.updateCallStatus(callId, "MISSED");
          this.teardownMediaAndSubs();
          this.emitEnded("No answer");
        }
      }, OUTGOING_TIMEOUT_MS);
    } catch (err) {
      this.teardownMediaAndSubs();
      const msg =
        err instanceof Error && err.name === "NotAllowedError"
          ? "Allow microphone access to make voice calls."
          : err instanceof Error
            ? err.message
            : "Could not start voice call.";
      this.onError?.(msg);
      this.emit(IDLE_CALL_STATE);
    }
  }

  async acceptIncomingCall(): Promise<void> {
    const call = this.incomingCallDoc;
    if (!call || this.state.phase !== "incoming") return;
    if (!call.offerSdp?.trim()) {
      this.updateCallStatus(call.id, "DECLINED");
      this.teardownMediaAndSubs();
      this.onError?.("Incoming call data is invalid.");
      this.emitEnded("Call failed");
      return;
    }
    this.ringtone.stop();
    // Transition out of "incoming" immediately so local latency-compensated
    // snapshot updates for status="ACCEPTED" never cancel the call.
    this.emit({ ...this.state, phase: "connecting" });
    this.startConnectingTimeout(call.id);

    try {
      this.localStream = await this.acquireAudioStream();
      if (this.state.callId !== call.id) {
        this.localStream.getTracks().forEach((t) => t.stop());
        this.localStream = null;
        return;
      }
      this.remoteDescSet = false;
      this.callDocCreated = true;
      this.pendingRemoteCandidates = [];
      this.pendingLocalCandidates = [];
      this.addedCandidateIds.clear();

      this.pc = this.createPeerConnection(call.id, call.participantUids, false);
      this.localStream.getAudioTracks().forEach((track) => {
        this.pc?.addTrack(track, this.localStream!);
      });

      this.watchRemoteCandidates(call.id, this.myUid, false);

      await this.pc.setRemoteDescription(new RTCSessionDescription({ type: "offer", sdp: call.offerSdp }));
      this.remoteDescSet = true;
      await this.flushPendingCandidates();

      const answer = await this.pc.createAnswer();
      await this.pc.setLocalDescription(answer);

      const db = requireDb();
      await updateDoc(doc(db, "calls", call.id), {
        answerSdp: answer.sdp || "",
        status: "ACCEPTED",
        updatedAt: serverTimestamp()
      });
    } catch (err) {
      this.updateCallStatus(call.id, "DECLINED");
      this.cleanupCallDocs(call.id);
      this.teardownMediaAndSubs();
      const msg =
        err instanceof Error && err.name === "NotAllowedError"
          ? "Allow microphone access to answer voice calls."
          : err instanceof Error
            ? err.message
            : "Could not answer voice call.";
      this.onError?.(msg);
      this.emitEnded("Call failed");
    }
  }

  declineIncomingCall(): void {
    const callId = this.state.callId;
    if (callId) {
      this.updateCallStatus(callId, "DECLINED");
      this.cleanupCallDocs(callId);
    }
    this.teardownMediaAndSubs();
    this.emitEnded("Call declined");
  }

  endCurrentCall(reason = "Call ended"): void {
    const callId = this.state.callId;
    if (callId) {
      this.updateCallStatus(callId, "ENDED");
      this.cleanupCallDocs(callId);
    }
    this.teardownMediaAndSubs();
    this.emitEnded(reason);
  }

  toggleMute(): void {
    const nextMuted = !this.state.isMuted;
    this.localStream?.getAudioTracks().forEach((t) => {
      t.enabled = !nextMuted;
    });
    this.emit({ ...this.state, isMuted: nextMuted });
  }

  private updateCallStatus(callId: string, status: CallStatus): void {
    try {
      const db = requireDb();
      updateDoc(doc(db, "calls", callId), {
        status,
        updatedAt: serverTimestamp()
      }).catch(() => {});
    } catch {
      // Ignore if signed out
    }
  }

  private cleanupCallDocs(callId: string): void {
    window.setTimeout(async () => {
      try {
        const db = requireDb();
        for (const sub of ["callerCandidates", "calleeCandidates"]) {
          const snap = await getDocs(
            query(
              collection(db, "calls", callId, sub),
              where("participantUids", "array-contains", this.myUid)
            )
          );
          await Promise.all(snap.docs.map((d) => deleteDoc(d.ref).catch(() => {})));
        }
        await deleteDoc(doc(db, "calls", callId)).catch(() => {});
      } catch {
        // Ignore cleanup failures
      }
    }, CLEANUP_DELAY_MS);
  }

  private emitEnded(reason: string): void {
    this.emit({
      ...this.state,
      phase: "ended",
      endReason: reason
    });
    if (this.resetTimer !== null) clearTimeout(this.resetTimer);
    this.resetTimer = window.setTimeout(() => {
      this.incomingCallDoc = null;
      this.emit(IDLE_CALL_STATE);
    }, 1400);
  }

  private teardownMediaAndSubs(): void {
    this.ringtone.stop();
    this.clearTimers();
    this.callDocUnsub?.();
    this.callDocUnsub = null;
    this.remoteCandUnsub?.();
    this.remoteCandUnsub = null;
    this.pendingRemoteCandidates = [];
    this.pendingLocalCandidates = [];
    this.remoteDescSet = false;
    this.callDocCreated = false;
    this.addedCandidateIds.clear();
    if (this.localStream) {
      this.localStream.getTracks().forEach((t) => t.stop());
      this.localStream = null;
    }
    if (this.pc) {
      this.pc.ontrack = null;
      this.pc.onicecandidate = null;
      this.pc.onconnectionstatechange = null;
      this.pc.oniceconnectionstatechange = null;
      try {
        this.pc.close();
      } catch {
        // Already closed
      }
      this.pc = null;
    }
    if (this.remoteAudioEl) {
      this.remoteAudioEl.srcObject = null;
    }
    this.remoteStream = null;
  }

  dispose(): void {
    this.teardownMediaAndSubs();
  }
}

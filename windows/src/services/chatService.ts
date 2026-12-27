import {
  addDoc,
  arrayUnion,
  collection,
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  getDocs,
  increment,
  limit,
  onSnapshot,
  orderBy,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  where,
  writeBatch,
  type Unsubscribe
} from "firebase/firestore";
import { auth, db, requireAuth, requireDb } from "../firebase";
import {
  conversationIdFor,
  initialsFor,
  isValidUsername,
  normalizeUsername,
  timestampToMs,
  type CallLogEntry,
  type ChatMessage,
  type Conversation,
  type DirectoryEntry,
  type Friendship,
  type GroupChat,
  type GroupMember,
  type MessageType,
  type ReplyTarget,
  type Story,
  type StoryGroup,
  type StoryMediaType,
  type UserPresence,
  type UserProfile
} from "../types";
import type { WrappedKeyEntry } from "./mediaCrypto";
import type { EncryptedUploadMeta } from "./mediaService";

function requireUid(): string {
  const uid = requireAuth().currentUser?.uid;
  if (!uid) throw new Error("Please sign in with Google before accessing KLYRO.");
  return uid;
}

export function friendlyFirestoreMessage(err: unknown, path?: string): string {
  const message = err instanceof Error ? err.message : String(err ?? "Unexpected error");
  const code = (err as { code?: string })?.code;
  if (code === "permission-denied" || message.toLowerCase().includes("permission")) {
    const target = path ? ` (${path})` : "";
    return `You don't have permission for this action${target}. Please try signing in again.`;
  }
  if (code === "unavailable" || message.toLowerCase().includes("offline")) {
    return "You appear to be offline. Messages will sync automatically once reconnected.";
  }
  return message;
}

function parseReactions(raw: unknown): Record<string, string> | undefined {
  if (!raw || typeof raw !== "object") return undefined;
  const out: Record<string, string> = {};
  for (const [k, v] of Object.entries(raw as Record<string, unknown>)) {
    if (typeof v === "string" && v.trim()) out[k] = v;
  }
  return Object.keys(out).length > 0 ? out : undefined;
}

function parseTypingAt(raw: unknown): Record<string, Timestamp | null> | undefined {
  if (!raw || typeof raw !== "object") return undefined;
  return raw as Record<string, Timestamp | null>;
}

function parseMessageDoc(id: string, d: Record<string, unknown>): ChatMessage {
  return {
    id,
    senderId: String(d.senderId || ""),
    senderUsername: String(d.senderUsername || ""),
    senderDisplayName: typeof d.senderDisplayName === "string" ? d.senderDisplayName : undefined,
    participantUids: Array.isArray(d.participantUids) ? (d.participantUids as string[]) : [],
    type: (d.type || "TEXT") as MessageType,
    text: typeof d.text === "string" ? d.text : undefined,
    imageUrl: typeof d.imageUrl === "string" ? d.imageUrl : undefined,
    imageBase64: typeof d.imageBase64 === "string" ? d.imageBase64 : undefined,
    imageMime: typeof d.imageMime === "string" ? d.imageMime : undefined,
    videoUrl: typeof d.videoUrl === "string" ? d.videoUrl : undefined,
    videoMime: typeof d.videoMime === "string" ? d.videoMime : undefined,
    videoDurationMs: typeof d.videoDurationMs === "number" ? d.videoDurationMs : undefined,
    audioBase64: typeof d.audioBase64 === "string" ? d.audioBase64 : undefined,
    audioDurationMs: typeof d.audioDurationMs === "number" ? d.audioDurationMs : undefined,
    waveform: Array.isArray(d.waveform) ? (d.waveform as number[]) : undefined,
    fileUrl: typeof d.fileUrl === "string" ? d.fileUrl : undefined,
    fileName: typeof d.fileName === "string" ? d.fileName : undefined,
    fileMime: typeof d.fileMime === "string" ? d.fileMime : undefined,
    fileSize: typeof d.fileSize === "number" ? d.fileSize : undefined,
    isEncrypted: Boolean(d.isEncrypted),
    encVersion: typeof d.encVersion === "number" ? d.encVersion : undefined,
    encMime: typeof d.encMime === "string" ? d.encMime : undefined,
    encFileName: typeof d.encFileName === "string" ? d.encFileName : undefined,
    encSize: typeof d.encSize === "number" ? d.encSize : undefined,
    encKeys:
      d.encKeys && typeof d.encKeys === "object"
        ? (d.encKeys as Record<string, WrappedKeyEntry>)
        : undefined,
    isDeleted: Boolean(d.isDeleted),
    editedAt: (d.editedAt as Timestamp | null) ?? null,
    reactions: parseReactions(d.reactions),
    replyToId: typeof d.replyToId === "string" ? d.replyToId : undefined,
    replyToSenderName: typeof d.replyToSenderName === "string" ? d.replyToSenderName : undefined,
    replyToPreview: typeof d.replyToPreview === "string" ? d.replyToPreview : undefined,
    replyToType: typeof d.replyToType === "string" ? (d.replyToType as MessageType) : undefined,
    readBy: Array.isArray(d.readBy) ? (d.readBy as string[]) : [],
    createdAt: (d.createdAt as Timestamp | null) ?? null
  };
}

function applyEncryptionFields(target: Record<string, unknown>, enc?: Partial<EncryptedUploadMeta>) {
  if (!enc || !enc.isEncrypted || !enc.encKeys) return;
  target.isEncrypted = true;
  target.encVersion = enc.encVersion ?? 1;
  if (enc.encMime) target.encMime = enc.encMime.slice(0, 80);
  if (enc.encFileName) target.encFileName = enc.encFileName.slice(0, 120);
  if (typeof enc.encSize === "number") target.encSize = Math.max(0, Math.round(enc.encSize));
  target.encKeys = enc.encKeys;
}

function applyReplyFields(target: Record<string, unknown>, replyTo?: ReplyTarget | null) {
  if (!replyTo || !replyTo.messageId) return;
  target.replyToId = replyTo.messageId.slice(0, 160);
  target.replyToSenderName = (replyTo.senderName || "User").slice(0, 50);
  target.replyToPreview = (replyTo.preview || "Message").slice(0, 160);
  target.replyToType = replyTo.type === "NONE" ? "TEXT" : replyTo.type;
}

export function observeMyProfile(
  uid: string,
  onData: (profile: UserProfile | null) => void,
  onError: (message: string) => void
): Unsubscribe {
  const ref = doc(requireDb(), "users", uid);
  return onSnapshot(
    ref,
    (snap) => {
      if (!snap.exists()) {
        onData(null);
        return;
      }
      const d = snap.data();
      onData({
        docId: snap.id,
        userId: String(d.userId || uid),
        username: String(d.username || ""),
        displayName: String(d.displayName || ""),
        email: typeof d.email === "string" ? d.email : undefined,
        photoUrl: typeof d.photoUrl === "string" ? d.photoUrl : undefined,
        avatarInitials: String(d.avatarInitials || "KL"),
        createdAt: d.createdAt ?? null,
        lastSeen: d.lastSeen ?? null
      });
    },
    (err) => onError(friendlyFirestoreMessage(err, `users/${uid}`))
  );
}

export async function createOrCompleteProfile(
  rawUsername: string,
  rawDisplayName: string,
  email?: string | null
): Promise<UserProfile> {
  const uid = requireUid();
  const username = normalizeUsername(rawUsername);
  const displayName = rawDisplayName.trim().slice(0, 50);
  if (!isValidUsername(username)) {
    throw new Error("Username must be 3–24 lowercase letters, numbers, or underscores.");
  }
  if (!displayName) throw new Error("Display name cannot be empty.");

  const firestore = requireDb();
  const initials = initialsFor(displayName);
  const userRef = doc(firestore, "users", uid);
  const dirRef = doc(firestore, "directory", username);

  const existingDir = await getDoc(dirRef);
  if (existingDir.exists() && existingDir.data().userId !== uid) {
    throw new Error(`@${username} is already taken. Choose another handle.`);
  }

  const userPayload: Record<string, unknown> = {
    userId: uid,
    username,
    displayName,
    avatarInitials: initials,
    createdAt: serverTimestamp(),
    lastSeen: serverTimestamp()
  };
  if (email && email.trim().length > 0 && email.length <= 120) {
    userPayload.email = email.trim();
  }

  await runTransaction(firestore, async (tx) => {
    const existingDir = await tx.get(dirRef);
    if (existingDir.exists() && existingDir.data().userId !== uid) {
      throw new Error(`@${username} is already taken. Choose another handle.`);
    }
    tx.set(userRef, userPayload);
    if (!existingDir.exists()) {
      tx.set(dirRef, {
        userId: uid,
        username,
        displayName,
        avatarInitials: initials,
        createdAt: serverTimestamp(),
        lastSeen: serverTimestamp()
      });
    }
  });

  return {
    docId: uid,
    userId: uid,
    username,
    displayName,
    email: email || undefined,
    avatarInitials: initials
  };
}

export async function updateProfile(
  current: UserProfile,
  rawDisplayName: string,
  rawUsername: string
): Promise<void> {
  const uid = requireUid();
  const newDisplayName = rawDisplayName.trim().slice(0, 50);
  const newUsername = normalizeUsername(rawUsername);
  if (!newDisplayName) throw new Error("Display name cannot be empty.");
  if (!isValidUsername(newUsername)) {
    throw new Error("Username must be 3–24 lowercase letters, numbers, or underscores.");
  }

  const firestore = requireDb();
  const newInitials = initialsFor(newDisplayName);
  const userRef = doc(firestore, "users", uid);
  const oldDirRef = doc(firestore, "directory", current.username);
  const newDirRef = doc(firestore, "directory", newUsername);
  const renamed = newUsername !== current.username;

  await runTransaction(firestore, async (tx) => {
    if (renamed) {
      const target = await tx.get(newDirRef);
      if (target.exists() && target.data().userId !== uid) {
        throw new Error(`@${newUsername} is already taken. Choose another handle.`);
      }
    }
    const oldDirSnap = await tx.get(oldDirRef);
    const oldDevices =
      oldDirSnap.exists() && oldDirSnap.data().e2eeDevices
        ? (oldDirSnap.data().e2eeDevices as Record<string, string>)
        : undefined;
    const oldPubKey =
      oldDirSnap.exists() && typeof oldDirSnap.data().e2eePublicKey === "string"
        ? (oldDirSnap.data().e2eePublicKey as string)
        : undefined;

    tx.update(userRef, {
      username: newUsername,
      displayName: newDisplayName,
      avatarInitials: newInitials,
      lastSeen: serverTimestamp()
    });

    if (renamed) {
      tx.delete(oldDirRef);
      tx.set(newDirRef, {
        userId: uid,
        username: newUsername,
        displayName: newDisplayName,
        avatarInitials: newInitials,
        ...(current.photoUrl ? { photoUrl: current.photoUrl } : {}),
        ...(oldPubKey ? { e2eePublicKey: oldPubKey } : {}),
        ...(oldDevices ? { e2eeDevices: oldDevices } : {}),
        createdAt: serverTimestamp(),
        lastSeen: serverTimestamp()
      });
    } else {
      tx.update(oldDirRef, {
        displayName: newDisplayName,
        avatarInitials: newInitials,
        lastSeen: serverTimestamp()
      });
    }
  });
}

export async function updateProfilePhoto(current: UserProfile, dataUrl: string | null): Promise<void> {
  const uid = requireUid();
  if (dataUrl && dataUrl.length > 80_000) {
    throw new Error("Profile photo exceeds free-tier limit (80 KB).");
  }
  const firestore = requireDb();
  const value = dataUrl ?? deleteField();
  const userRef = doc(firestore, "users", uid);
  const dirRef = doc(firestore, "directory", current.username);

  const [convSnap, frSnap, grpSnap] = await Promise.all([
    getDocs(query(collection(firestore, "conversations"), where("participantUids", "array-contains", uid))),
    getDocs(query(collection(firestore, "friendships"), where("uids", "array-contains", uid))).catch(() => null),
    getDocs(query(collection(firestore, "groups"), where("memberUids", "array-contains", uid))).catch(() => null)
  ]);

  const batch = writeBatch(firestore);
  batch.update(userRef, { photoUrl: value, lastSeen: serverTimestamp() });
  batch.update(dirRef, { photoUrl: value, lastSeen: serverTimestamp() });
  convSnap.docs.forEach((convDoc) => {
    const field = convDoc.data().userA === uid ? "photoUrlA" : "photoUrlB";
    batch.update(convDoc.ref, { [field]: value, updatedAt: serverTimestamp() });
  });
  frSnap?.docs.forEach((frDoc) => {
    const field = frDoc.data().userA === uid ? "photoUrlA" : "photoUrlB";
    batch.update(frDoc.ref, { [field]: value, updatedAt: serverTimestamp() });
  });
  await batch.commit();

  // Best-effort sync of member photoUrl inside group chats
  if (grpSnap) {
    await Promise.all(
      grpSnap.docs.map((grpDoc) =>
        updateDoc(grpDoc.ref, {
          [`members.${uid}.photoUrl`]: value,
          updatedAt: serverTimestamp()
        }).catch(() => {})
      )
    );
  }
}

export async function registerE2eeDeviceKey(
  username: string,
  deviceId: string,
  publicKeySpkiB64: string
): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db || !username || !deviceId || !publicKeySpkiB64) return;
  try {
    await Promise.all([
      updateDoc(doc(db, "users", uid), {
        e2eePublicKey: publicKeySpkiB64,
        [`e2eeDevices.${deviceId}`]: publicKeySpkiB64
      }).catch(() => {}),
      updateDoc(doc(db, "directory", username), {
        e2eePublicKey: publicKeySpkiB64,
        [`e2eeDevices.${deviceId}`]: publicKeySpkiB64
      }).catch(() => {})
    ]);
  } catch {
    // Non-fatal if offline
  }
}

export async function getE2eeDevicesForUsernames(
  usernames: string[]
): Promise<Record<string, Record<string, string>>> {
  const firestore = requireDb();
  const out: Record<string, Record<string, string>> = {};
  const unique = Array.from(
    new Set(usernames.map((u) => normalizeUsername(u)).filter((u) => isValidUsername(u)))
  ).slice(0, 50);
  await Promise.all(
    unique.map(async (username) => {
      try {
        const snap = await getDoc(doc(firestore, "directory", username));
        if (!snap.exists()) return;
        const d = snap.data();
        const targetUid = typeof d.userId === "string" ? d.userId : "";
        if (!targetUid) return;
        const devices: Record<string, string> = {};
        if (d.e2eeDevices && typeof d.e2eeDevices === "object") {
          for (const [k, v] of Object.entries(d.e2eeDevices as Record<string, unknown>)) {
            if (typeof v === "string" && v.length > 0) devices[k] = v;
          }
        }
        if (Object.keys(devices).length === 0 && typeof d.e2eePublicKey === "string" && d.e2eePublicKey) {
          devices.primary = d.e2eePublicKey;
        }
        if (Object.keys(devices).length > 0) out[targetUid] = devices;
      } catch {
        // Skip unreadable directory doc
      }
    })
  );
  return out;
}

export async function touchLastSeen(): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db) return;
  try {
    await updateDoc(doc(db, "users", uid), { lastSeen: serverTimestamp() });
  } catch {
    // Ignore when profile not created yet
  }
}

export async function setPresence(isOnline: boolean): Promise<boolean> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db) return false;
  try {
    await setDoc(doc(db, "presence", uid), {
      userId: uid,
      isOnline,
      lastSeen: serverTimestamp()
    });
    return true;
  } catch (err) {
    console.warn("Presence update failed:", err);
    return false;
  }
}

export function observePresence(
  peerUid: string,
  onData: (presence: UserPresence | null) => void
): Unsubscribe {
  if (!auth?.currentUser?.uid || !db || !peerUid) return () => {};
  return onSnapshot(
    doc(db, "presence", peerUid),
    (snap) => {
      if (!snap.exists()) {
        onData(null);
        return;
      }
      const d = snap.data();
      const onlineFlag = Boolean(d.isOnline ?? d.online ?? false);
      const seenTs =
        (snap.get("lastSeen", { serverTimestamps: "estimate" }) as Timestamp | null) ??
        d.lastSeen ??
        null;
      onData({
        docId: snap.id,
        userId: String(d.userId || peerUid),
        isOnline: onlineFlag,
        lastSeen: seenTs
      });
    },
    () => onData(null)
  );
}

export async function lookupByUsername(rawUsername: string): Promise<DirectoryEntry | null> {
  requireUid();
  const normalized = normalizeUsername(rawUsername);
  if (!isValidUsername(normalized)) {
    throw new Error("Enter a valid @username (3–24 lowercase letters, digits, or _).");
  }
  const snap = await getDoc(doc(requireDb(), "directory", normalized));
  if (!snap.exists()) return null;
  const d = snap.data();
  return {
    docId: snap.id,
    userId: String(d.userId || ""),
    username: String(d.username || normalized),
    displayName: String(d.displayName || normalized),
    photoUrl: typeof d.photoUrl === "string" ? d.photoUrl : undefined,
    avatarInitials: String(d.avatarInitials || "KL"),
    createdAt: d.createdAt ?? null,
    lastSeen: d.lastSeen ?? null
  };
}

// ======================= 1-on-1 Conversations =======================

export function observeConversations(
  uid: string,
  onData: (conversations: Conversation[]) => void,
  onError: (message: string) => void
): Unsubscribe {
  const q = query(collection(requireDb(), "conversations"), where("participantUids", "array-contains", uid));
  return onSnapshot(
    q,
    { includeMetadataChanges: false },
    (snap) => {
      const list: Conversation[] = snap.docs
        .map((docSnap) => {
          const d = docSnap.data();
          return {
            id: docSnap.id,
            participantUids: Array.isArray(d.participantUids) ? d.participantUids : [],
            userA: String(d.userA || ""),
            userB: String(d.userB || ""),
            displayNameA: String(d.displayNameA || ""),
            displayNameB: String(d.displayNameB || ""),
            usernameA: String(d.usernameA || ""),
            usernameB: String(d.usernameB || ""),
            initialsA: String(d.initialsA || "KL"),
            initialsB: String(d.initialsB || "KL"),
            photoUrlA: typeof d.photoUrlA === "string" ? d.photoUrlA : undefined,
            photoUrlB: typeof d.photoUrlB === "string" ? d.photoUrlB : undefined,
            lastMessagePreview: String(d.lastMessagePreview || ""),
            lastMessageType: (d.lastMessageType || "NONE") as MessageType,
            lastMessageSenderId: String(d.lastMessageSenderId || ""),
            lastMessageAt: d.lastMessageAt ?? null,
            unreadCounts:
              d.unreadCounts && typeof d.unreadCounts === "object"
                ? (d.unreadCounts as Record<string, number>)
                : undefined,
            typingAt: parseTypingAt(d.typingAt),
            createdAt: d.createdAt ?? null,
            updatedAt: d.updatedAt ?? null
          };
        })
        .sort((a, b) => timestampToMs(b.lastMessageAt) - timestampToMs(a.lastMessageAt));
      onData(list);
    },
    (err) => onError(friendlyFirestoreMessage(err, "conversations"))
  );
}

export async function startOrOpenConversation(me: UserProfile, peer: DirectoryEntry): Promise<string> {
  const uid = requireUid();
  if (peer.userId === uid) throw new Error("You can't start a chat with yourself.");

  const convId = conversationIdFor(uid, peer.userId);
  const convRef = doc(requireDb(), "conversations", convId);
  const snap = await getDoc(convRef);
  if (!snap.exists()) {
    const meIsA = uid < peer.userId;
    const userA = meIsA ? uid : peer.userId;
    const userB = meIsA ? peer.userId : uid;
    const pA = meIsA ? me.photoUrl : peer.photoUrl;
    const pB = meIsA ? peer.photoUrl : me.photoUrl;

    const payload: Record<string, unknown> = {
      participantUids: [userA, userB],
      userA,
      userB,
      displayNameA: (meIsA ? me.displayName : peer.displayName).slice(0, 60),
      displayNameB: (meIsA ? peer.displayName : me.displayName).slice(0, 60),
      usernameA: meIsA ? me.username : peer.username,
      usernameB: meIsA ? peer.username : me.username,
      initialsA: (meIsA ? me.avatarInitials : peer.avatarInitials).slice(0, 4),
      initialsB: (meIsA ? peer.avatarInitials : me.avatarInitials).slice(0, 4),
      lastMessagePreview: `Say hello to @${peer.username}`.slice(0, 160),
      lastMessageType: "NONE",
      lastMessageSenderId: uid,
      lastMessageAt: serverTimestamp(),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    };
    if (pA && pA.length <= 200_000) payload.photoUrlA = pA;
    if (pB && pB.length <= 200_000) payload.photoUrlB = pB;
    await setDoc(convRef, payload);
  }
  return convId;
}

export function observeMessages(
  conversationId: string,
  _uid: string,
  onData: (messages: ChatMessage[]) => void,
  onError: (message: string) => void
): Unsubscribe {
  const q = query(
    collection(requireDb(), "conversations", conversationId, "messages"),
    orderBy("createdAt", "desc"),
    limit(120)
  );
  return onSnapshot(
    q,
    (snap) => {
      const list: ChatMessage[] = snap.docs
        .map((docSnap) => parseMessageDoc(docSnap.id, docSnap.data({ serverTimestamps: "estimate" })))
        .sort(
          (a, b) =>
            (timestampToMs(a.createdAt) || Number.MAX_SAFE_INTEGER) -
            (timestampToMs(b.createdAt) || Number.MAX_SAFE_INTEGER)
        );
      onData(list);
    },
    (err) => onError(friendlyFirestoreMessage(err, `conversations/${conversationId}/messages`))
  );
}

export async function setConversationTyping(conversationId: string, isTyping: boolean): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db || !conversationId) return;
  try {
    await updateDoc(doc(db, "conversations", conversationId), {
      [`typingAt.${uid}`]: isTyping ? serverTimestamp() : deleteField()
    });
  } catch {
    // Non-critical ephemeral typing update
  }
}

async function sendMessageInternal(
  conversation: Conversation,
  me: UserProfile,
  type: MessageType,
  preview: string,
  extraFields: Record<string, unknown>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const uid = requireUid();
  const firestore = requireDb();
  const convRef = doc(firestore, "conversations", conversation.id);
  const msgRef = doc(collection(convRef, "messages"));

  const msgPayload: Record<string, unknown> = {
    senderId: uid,
    senderUsername: me.username,
    senderDisplayName: me.displayName.slice(0, 50),
    participantUids: conversation.participantUids,
    type,
    ...extraFields,
    readBy: [uid],
    createdAt: serverTimestamp()
  };
  applyReplyFields(msgPayload, replyTo);

  const meIsA = conversation.userA === uid;
  const peerUid = meIsA ? conversation.userB : conversation.userA;
  const convUpdate: Record<string, unknown> = {
    lastMessagePreview: preview.slice(0, 160),
    lastMessageType: type,
    lastMessageSenderId: uid,
    lastMessageAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    [meIsA ? "displayNameA" : "displayNameB"]: me.displayName.slice(0, 60),
    [meIsA ? "usernameA" : "usernameB"]: me.username,
    [meIsA ? "initialsA" : "initialsB"]: me.avatarInitials.slice(0, 4),
    [`unreadCounts.${peerUid}`]: increment(1),
    [`unreadCounts.${uid}`]: 0,
    [`typingAt.${uid}`]: deleteField()
  };
  if (me.photoUrl && me.photoUrl.length <= 200_000) {
    convUpdate[meIsA ? "photoUrlA" : "photoUrlB"] = me.photoUrl;
  }

  const batch = writeBatch(firestore);
  batch.set(msgRef, msgPayload);
  batch.update(convRef, convUpdate);
  await batch.commit();
}

export async function sendTextMessage(
  conversation: Conversation,
  me: UserProfile,
  rawText: string,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const text = rawText.trim();
  if (!text || text.length > 2000) {
    throw new Error("Message must be between 1 and 2000 characters.");
  }
  await sendMessageInternal(conversation, me, "TEXT", text.slice(0, 160), { text }, replyTo);
}

export async function sendImageMessage(
  conversation: Conversation,
  me: UserProfile,
  payload: { imageUrl?: string; imageBase64?: string; mime: string; caption?: string } & Partial<EncryptedUploadMeta>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const cleanUrl =
    payload.imageUrl?.startsWith("https://") && payload.imageUrl.length <= 500
      ? payload.imageUrl
      : undefined;
  const cleanBase64 =
    payload.imageBase64 && payload.imageBase64.length <= 600_000 ? payload.imageBase64 : undefined;
  if (!cleanUrl && !cleanBase64) {
    throw new Error("Image upload failed or exceeds free-tier size limit.");
  }
  const cleanCaption = payload.caption?.trim().slice(0, 2000) || undefined;
  const extra: Record<string, unknown> = { imageMime: payload.mime.slice(0, 40) };
  if (cleanUrl) extra.imageUrl = cleanUrl;
  if (cleanBase64) extra.imageBase64 = cleanBase64;
  if (cleanCaption) extra.text = cleanCaption;
  applyEncryptionFields(extra, payload);
  await sendMessageInternal(
    conversation,
    me,
    "IMAGE",
    cleanCaption ? `Photo: ${cleanCaption}`.slice(0, 160) : "Photo",
    extra,
    replyTo
  );
}

export async function sendVoiceMessage(
  conversation: Conversation,
  me: UserProfile,
  audioBase64: string,
  durationMs: number,
  waveform: number[],
  replyTo?: ReplyTarget | null,
  encryption?: Partial<EncryptedUploadMeta>
): Promise<void> {
  if (!audioBase64 || audioBase64.length > 600_000) {
    throw new Error("Voice note exceeds free-tier size limit.");
  }
  const safeDuration = Math.min(180_000, Math.max(0, Math.round(durationMs)));
  const mins = Math.floor(safeDuration / 60000);
  const secs = Math.floor((safeDuration % 60000) / 1000);
  const label = `Voice note (${mins}:${String(secs).padStart(2, "0")})`;
  const extra: Record<string, unknown> = {
    audioBase64,
    audioDurationMs: safeDuration,
    waveform: waveform.slice(0, 64).map((v) => Math.min(1, Math.max(0.05, Number(v) || 0.2)))
  };
  applyEncryptionFields(extra, encryption);

  await sendMessageInternal(conversation, me, "VOICE", label, extra, replyTo);
}

export async function sendVideoMessage(
  conversation: Conversation,
  me: UserProfile,
  payload: { videoUrl: string; videoMime: string; videoDurationMs: number; caption?: string } & Partial<EncryptedUploadMeta>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const cleanUrl = payload.videoUrl.trim();
  if (!cleanUrl.startsWith("https://") || cleanUrl.length > 500) {
    throw new Error("Invalid video link.");
  }
  const cleanCaption = payload.caption?.trim().slice(0, 2000) || undefined;
  const safeDuration = Math.min(600_000, Math.max(0, Math.round(payload.videoDurationMs)));
  const extra: Record<string, unknown> = {
    videoUrl: cleanUrl,
    videoMime: (payload.videoMime || "video/mp4").slice(0, 40),
    videoDurationMs: safeDuration
  };
  if (cleanCaption) extra.text = cleanCaption;
  applyEncryptionFields(extra, payload);
  await sendMessageInternal(
    conversation,
    me,
    "VIDEO",
    cleanCaption ? `Video: ${cleanCaption}`.slice(0, 160) : "Video",
    extra,
    replyTo
  );
}

export async function sendFileMessage(
  conversation: Conversation,
  me: UserProfile,
  payload: { fileUrl: string; fileName: string; fileMime: string; fileSize: number; caption?: string } & Partial<EncryptedUploadMeta>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const cleanUrl = payload.fileUrl.trim();
  if (!cleanUrl.startsWith("https://") || cleanUrl.length > 500) {
    throw new Error("Invalid file link.");
  }
  const safeName = (payload.fileName || "attachment").slice(0, 120);
  const cleanCaption = payload.caption?.trim().slice(0, 2000) || undefined;
  const extra: Record<string, unknown> = {
    fileUrl: cleanUrl,
    fileName: safeName,
    fileMime: (payload.fileMime || "application/octet-stream").slice(0, 80),
    fileSize: Math.max(0, Math.round(payload.fileSize))
  };
  if (cleanCaption) extra.text = cleanCaption;
  applyEncryptionFields(extra, payload);
  await sendMessageInternal(
    conversation,
    me,
    "FILE",
    `File: ${safeName}`.slice(0, 160),
    extra,
    replyTo
  );
}

export async function clearConversationUnread(conversationId: string): Promise<void> {
  const uid = auth?.currentUser?.uid;
  const firestore = db;
  if (!uid || !firestore || !conversationId) return;
  try {
    await updateDoc(doc(firestore, "conversations", conversationId), {
      [`unreadCounts.${uid}`]: 0
    });
  } catch {
    // Safe fallback if conversation doesn't exist yet or offline
  }
}

export async function markMessagesRead(conversationId: string, messages: ChatMessage[]): Promise<void> {
  const uid = auth?.currentUser?.uid;
  const firestore = db;
  if (!uid || !firestore) return;
  const unread = messages.filter((m) => m.senderId !== uid && !m.readBy.includes(uid));
  if (unread.length === 0) return;

  const batch = writeBatch(firestore);
  unread.slice(0, 20).forEach((msg) => {
    const ref = doc(firestore, "conversations", conversationId, "messages", msg.id);
    const updated = Array.from(new Set([...msg.readBy, uid])).slice(0, 2);
    batch.update(ref, { readBy: updated });
  });
  batch.update(doc(firestore, "conversations", conversationId), {
    [`unreadCounts.${uid}`]: 0
  });
  await batch.commit();
}

export async function toggleMessageReaction(
  conversationId: string,
  message: ChatMessage,
  emoji: string
): Promise<void> {
  const uid = requireUid();
  const current = message.reactions?.[uid];
  await updateDoc(doc(requireDb(), "conversations", conversationId, "messages", message.id), {
    [`reactions.${uid}`]: current === emoji ? deleteField() : emoji
  });
}

export async function editMessage(
  conversationId: string,
  messageId: string,
  rawText: string
): Promise<void> {
  requireUid();
  const text = rawText.trim();
  if (!text || text.length > 2000) {
    throw new Error("Message must be between 1 and 2000 characters.");
  }
  await updateDoc(doc(requireDb(), "conversations", conversationId, "messages", messageId), {
    text,
    editedAt: serverTimestamp()
  });
}

export async function softDeleteMessage(conversationId: string, messageId: string): Promise<void> {
  requireUid();
  await updateDoc(doc(requireDb(), "conversations", conversationId, "messages", messageId), {
    isDeleted: true,
    text: "This message was deleted",
    imageUrl: deleteField(),
    imageBase64: deleteField(),
    videoUrl: deleteField(),
    fileUrl: deleteField(),
    isEncrypted: deleteField(),
    encKeys: deleteField(),
    audioBase64: deleteField(),
    waveform: deleteField()
  });
}

export const deleteMessage = softDeleteMessage;

// ======================= Group Chats =======================

function memberMapOf(
  uid: string,
  displayName: string,
  username: string,
  initials: string,
  photoUrl?: string
): Record<string, string> {
  const map: Record<string, string> = {
    userId: uid,
    displayName: displayName.slice(0, 50),
    username,
    initials: (initials || "KL").slice(0, 3)
  };
  if (photoUrl && photoUrl.length > 0 && photoUrl.length <= 80_000) {
    map.photoUrl = photoUrl;
  }
  return map;
}

function parseGroupDoc(id: string, d: Record<string, unknown>): GroupChat {
  const membersRaw = (d.members && typeof d.members === "object" ? d.members : {}) as Record<
    string,
    Record<string, unknown>
  >;
  const members: Record<string, GroupMember> = {};
  for (const [k, v] of Object.entries(membersRaw)) {
    if (!v || typeof v !== "object") continue;
    members[k] = {
      userId: String(v.userId || k),
      displayName: String(v.displayName || "User"),
      username: String(v.username || "user"),
      initials: String(v.initials || "KL"),
      photoUrl: typeof v.photoUrl === "string" ? v.photoUrl : undefined
    };
  }
  return {
    id,
    name: String(d.name || "Group"),
    photoUrl: typeof d.photoUrl === "string" ? d.photoUrl : undefined,
    initials: String(d.initials || "GR"),
    adminId: String(d.adminId || ""),
    memberUids: Array.isArray(d.memberUids) ? (d.memberUids as string[]) : [],
    members,
    lastMessagePreview: String(d.lastMessagePreview || ""),
    lastMessageType: (d.lastMessageType || "NONE") as MessageType,
    lastMessageSenderId: String(d.lastMessageSenderId || ""),
    lastMessageSenderName: String(d.lastMessageSenderName || ""),
    lastMessageAt: (d.lastMessageAt as Timestamp | null) ?? null,
    unreadCounts:
      d.unreadCounts && typeof d.unreadCounts === "object"
        ? (d.unreadCounts as Record<string, number>)
        : undefined,
    typingAt: parseTypingAt(d.typingAt),
    createdAt: (d.createdAt as Timestamp | null) ?? null,
    updatedAt: (d.updatedAt as Timestamp | null) ?? null
  };
}

export function observeGroups(
  uid: string,
  onData: (groups: GroupChat[]) => void,
  onError: (message: string) => void
): Unsubscribe {
  const q = query(collection(requireDb(), "groups"), where("memberUids", "array-contains", uid));
  return onSnapshot(
    q,
    { includeMetadataChanges: false },
    (snap) => {
      const list = snap.docs
        .map((docSnap) => parseGroupDoc(docSnap.id, docSnap.data()))
        .sort((a, b) => timestampToMs(b.lastMessageAt) - timestampToMs(a.lastMessageAt));
      onData(list);
    },
    (err) => onError(friendlyFirestoreMessage(err, "groups"))
  );
}

export async function createGroup(
  me: UserProfile,
  rawName: string,
  initialMembers: DirectoryEntry[],
  photoUrl?: string | null
): Promise<string> {
  const uid = requireUid();
  const name = rawName.trim().slice(0, 60);
  if (!name) throw new Error("Group name cannot be empty.");

  const members: Record<string, Record<string, string>> = {
    [uid]: memberMapOf(uid, me.displayName, me.username, me.avatarInitials, me.photoUrl)
  };
  for (const entry of initialMembers) {
    if (!entry.userId || entry.userId === uid) continue;
    if (Object.keys(members).length >= 50) break;
    members[entry.userId] = memberMapOf(
      entry.userId,
      entry.displayName,
      entry.username,
      entry.avatarInitials,
      entry.photoUrl
    );
  }
  const memberUids = Object.keys(members);
  const rand = Math.random().toString(36).slice(2, 10);
  const groupId = `grp_${Date.now()}_${rand}`;
  const unreadCounts: Record<string, number> = {};
  memberUids.forEach((m) => (unreadCounts[m] = 0));

  const payload: Record<string, unknown> = {
    name,
    initials: initialsFor(name).slice(0, 3),
    adminId: uid,
    memberUids,
    members,
    lastMessagePreview: `${me.displayName} created "${name}"`.slice(0, 160),
    lastMessageType: "NONE",
    lastMessageSenderId: uid,
    lastMessageSenderName: me.displayName.slice(0, 50),
    lastMessageAt: serverTimestamp(),
    unreadCounts,
    typingAt: {},
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  };
  if (photoUrl && photoUrl.length > 0 && photoUrl.length <= 80_000) {
    payload.photoUrl = photoUrl;
  }

  await setDoc(doc(requireDb(), "groups", groupId), payload);
  return groupId;
}

export async function updateGroupInfo(
  groupId: string,
  rawName: string,
  photoUrl?: string | null
): Promise<void> {
  requireUid();
  const name = rawName.trim().slice(0, 60);
  if (!name) throw new Error("Group name cannot be empty.");
  const patch: Record<string, unknown> = {
    name,
    initials: initialsFor(name).slice(0, 3),
    updatedAt: serverTimestamp()
  };
  if (photoUrl === null) {
    patch.photoUrl = deleteField();
  } else if (typeof photoUrl === "string" && photoUrl.length > 0 && photoUrl.length <= 80_000) {
    patch.photoUrl = photoUrl;
  }
  await updateDoc(doc(requireDb(), "groups", groupId), patch);
}

export async function addGroupMember(group: GroupChat, entry: DirectoryEntry): Promise<void> {
  requireUid();
  if (group.memberUids.includes(entry.userId)) throw new Error(`@${entry.username} is already in the group.`);
  if (group.memberUids.length >= 50) throw new Error("Group already has the maximum of 50 members.");
  const updatedUids = Array.from(new Set([...group.memberUids, entry.userId]));
  await updateDoc(doc(requireDb(), "groups", group.id), {
    memberUids: updatedUids,
    [`members.${entry.userId}`]: memberMapOf(
      entry.userId,
      entry.displayName,
      entry.username,
      entry.avatarInitials,
      entry.photoUrl
    ),
    [`unreadCounts.${entry.userId}`]: 0,
    updatedAt: serverTimestamp()
  });
}

export async function removeGroupMember(group: GroupChat, targetUid: string): Promise<void> {
  requireUid();
  if (targetUid === group.adminId) throw new Error("Cannot remove the group admin.");
  const updatedUids = group.memberUids.filter((u) => u !== targetUid);
  await updateDoc(doc(requireDb(), "groups", group.id), {
    memberUids: updatedUids,
    [`members.${targetUid}`]: deleteField(),
    [`unreadCounts.${targetUid}`]: deleteField(),
    [`typingAt.${targetUid}`]: deleteField(),
    updatedAt: serverTimestamp()
  });
}

export async function leaveGroup(group: GroupChat): Promise<void> {
  const uid = requireUid();
  const updatedUids = group.memberUids.filter((u) => u !== uid);
  await updateDoc(doc(requireDb(), "groups", group.id), {
    memberUids: updatedUids,
    [`members.${uid}`]: deleteField(),
    updatedAt: serverTimestamp()
  });
}

export async function deleteGroup(groupId: string): Promise<void> {
  requireUid();
  await deleteDoc(doc(requireDb(), "groups", groupId));
}

export function observeGroupMessages(
  groupId: string,
  onData: (messages: ChatMessage[]) => void,
  onError: (message: string) => void
): Unsubscribe {
  const q = query(
    collection(requireDb(), "groups", groupId, "messages"),
    orderBy("createdAt", "desc"),
    limit(120)
  );
  return onSnapshot(
    q,
    (snap) => {
      const list = snap.docs
        .map((docSnap) => parseMessageDoc(docSnap.id, docSnap.data({ serverTimestamps: "estimate" })))
        .sort(
          (a, b) =>
            (timestampToMs(a.createdAt) || Number.MAX_SAFE_INTEGER) -
            (timestampToMs(b.createdAt) || Number.MAX_SAFE_INTEGER)
        );
      onData(list);
    },
    (err) => onError(friendlyFirestoreMessage(err, `groups/${groupId}/messages`))
  );
}

export async function setGroupTyping(groupId: string, isTyping: boolean): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db || !groupId) return;
  try {
    await updateDoc(doc(db, "groups", groupId), {
      [`typingAt.${uid}`]: isTyping ? serverTimestamp() : deleteField()
    });
  } catch {
    // Non-critical ephemeral typing update
  }
}

export async function clearGroupUnread(groupId: string): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db || !groupId) return;
  try {
    await updateDoc(doc(db, "groups", groupId), {
      [`unreadCounts.${uid}`]: 0
    });
  } catch {
    // Ignore offline
  }
}

export async function markGroupMessagesRead(groupId: string, messages: ChatMessage[]): Promise<void> {
  const uid = auth?.currentUser?.uid;
  const firestore = db;
  if (!uid || !firestore) return;
  const unread = messages.filter((m) => m.senderId !== uid && !m.readBy.includes(uid));
  if (unread.length === 0) return;

  const batch = writeBatch(firestore);
  unread.slice(0, 20).forEach((msg) => {
    const ref = doc(firestore, "groups", groupId, "messages", msg.id);
    const updated = Array.from(new Set([...msg.readBy, uid])).slice(0, 50);
    batch.update(ref, { readBy: updated });
  });
  batch.update(doc(firestore, "groups", groupId), {
    [`unreadCounts.${uid}`]: 0
  });
  await batch.commit();
}

async function sendGroupMessageInternal(
  group: GroupChat,
  me: UserProfile,
  type: MessageType,
  preview: string,
  extraFields: Record<string, unknown>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const uid = requireUid();
  const firestore = requireDb();
  const groupRef = doc(firestore, "groups", group.id);
  const msgRef = doc(collection(groupRef, "messages"));

  const msgPayload: Record<string, unknown> = {
    senderId: uid,
    senderUsername: me.username,
    senderDisplayName: me.displayName.slice(0, 50),
    participantUids: group.memberUids.slice(0, 50),
    type,
    ...extraFields,
    readBy: [uid],
    createdAt: serverTimestamp()
  };
  applyReplyFields(msgPayload, replyTo);

  const groupUpdate: Record<string, unknown> = {
    lastMessagePreview: preview.slice(0, 160),
    lastMessageType: type,
    lastMessageSenderId: uid,
    lastMessageSenderName: me.displayName.slice(0, 50),
    lastMessageAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    [`unreadCounts.${uid}`]: 0,
    [`typingAt.${uid}`]: deleteField()
  };
  group.memberUids.forEach((memberUid) => {
    if (memberUid !== uid) {
      groupUpdate[`unreadCounts.${memberUid}`] = increment(1);
    }
  });

  const batch = writeBatch(firestore);
  batch.set(msgRef, msgPayload);
  batch.update(groupRef, groupUpdate);
  await batch.commit();
}

export async function sendGroupTextMessage(
  group: GroupChat,
  me: UserProfile,
  rawText: string,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const text = rawText.trim();
  if (!text || text.length > 2000) {
    throw new Error("Message must be between 1 and 2000 characters.");
  }
  await sendGroupMessageInternal(group, me, "TEXT", text.slice(0, 160), { text }, replyTo);
}

export async function sendGroupImageMessage(
  group: GroupChat,
  me: UserProfile,
  payload: { imageUrl?: string; imageBase64?: string; mime: string; caption?: string } & Partial<EncryptedUploadMeta>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const cleanUrl =
    payload.imageUrl?.startsWith("https://") && payload.imageUrl.length <= 500
      ? payload.imageUrl
      : undefined;
  const cleanBase64 =
    payload.imageBase64 && payload.imageBase64.length <= 600_000 ? payload.imageBase64 : undefined;
  if (!cleanUrl && !cleanBase64) {
    throw new Error("Image upload failed or exceeds free-tier size limit.");
  }
  const cleanCaption = payload.caption?.trim().slice(0, 2000) || undefined;
  const extra: Record<string, unknown> = { imageMime: payload.mime.slice(0, 40) };
  if (cleanUrl) extra.imageUrl = cleanUrl;
  if (cleanBase64) extra.imageBase64 = cleanBase64;
  if (cleanCaption) extra.text = cleanCaption;
  applyEncryptionFields(extra, payload);
  await sendGroupMessageInternal(
    group,
    me,
    "IMAGE",
    cleanCaption ? `Photo: ${cleanCaption}`.slice(0, 160) : "Photo",
    extra,
    replyTo
  );
}

export async function sendGroupVideoMessage(
  group: GroupChat,
  me: UserProfile,
  payload: { videoUrl: string; videoMime: string; videoDurationMs: number; caption?: string } & Partial<EncryptedUploadMeta>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const cleanUrl = payload.videoUrl.trim();
  if (!cleanUrl.startsWith("https://") || cleanUrl.length > 500) {
    throw new Error("Invalid video link.");
  }
  const cleanCaption = payload.caption?.trim().slice(0, 2000) || undefined;
  const safeDuration = Math.min(600_000, Math.max(0, Math.round(payload.videoDurationMs)));
  const extra: Record<string, unknown> = {
    videoUrl: cleanUrl,
    videoMime: (payload.videoMime || "video/mp4").slice(0, 40),
    videoDurationMs: safeDuration
  };
  if (cleanCaption) extra.text = cleanCaption;
  applyEncryptionFields(extra, payload);
  await sendGroupMessageInternal(
    group,
    me,
    "VIDEO",
    cleanCaption ? `Video: ${cleanCaption}`.slice(0, 160) : "Video",
    extra,
    replyTo
  );
}

export async function sendGroupVoiceMessage(
  group: GroupChat,
  me: UserProfile,
  audioBase64: string,
  durationMs: number,
  waveform: number[],
  replyTo?: ReplyTarget | null,
  encryption?: Partial<EncryptedUploadMeta>
): Promise<void> {
  if (!audioBase64 || audioBase64.length > 600_000) {
    throw new Error("Voice note exceeds free-tier size limit.");
  }
  const safeDuration = Math.min(180_000, Math.max(0, Math.round(durationMs)));
  const mins = Math.floor(safeDuration / 60000);
  const secs = Math.floor((safeDuration % 60000) / 1000);
  const label = `Voice note (${mins}:${String(secs).padStart(2, "0")})`;
  const extra: Record<string, unknown> = {
    audioBase64,
    audioDurationMs: safeDuration,
    waveform: waveform.slice(0, 64).map((v) => Math.min(1, Math.max(0.05, Number(v) || 0.2)))
  };
  applyEncryptionFields(extra, encryption);

  await sendGroupMessageInternal(group, me, "VOICE", label, extra, replyTo);
}

export async function sendGroupFileMessage(
  group: GroupChat,
  me: UserProfile,
  payload: { fileUrl: string; fileName: string; fileMime: string; fileSize: number; caption?: string } & Partial<EncryptedUploadMeta>,
  replyTo?: ReplyTarget | null
): Promise<void> {
  const cleanUrl = payload.fileUrl.trim();
  if (!cleanUrl.startsWith("https://") || cleanUrl.length > 500) {
    throw new Error("Invalid file link.");
  }
  const safeName = (payload.fileName || "attachment").slice(0, 120);
  const cleanCaption = payload.caption?.trim().slice(0, 2000) || undefined;
  const extra: Record<string, unknown> = {
    fileUrl: cleanUrl,
    fileName: safeName,
    fileMime: (payload.fileMime || "application/octet-stream").slice(0, 80),
    fileSize: Math.max(0, Math.round(payload.fileSize))
  };
  if (cleanCaption) extra.text = cleanCaption;
  applyEncryptionFields(extra, payload);
  await sendGroupMessageInternal(
    group,
    me,
    "FILE",
    `File: ${safeName}`.slice(0, 160),
    extra,
    replyTo
  );
}

export async function toggleGroupReaction(
  groupId: string,
  message: ChatMessage,
  emoji: string
): Promise<void> {
  const uid = requireUid();
  const current = message.reactions?.[uid];
  await updateDoc(doc(requireDb(), "groups", groupId, "messages", message.id), {
    [`reactions.${uid}`]: current === emoji ? deleteField() : emoji
  });
}

export async function editGroupMessage(
  groupId: string,
  messageId: string,
  rawText: string
): Promise<void> {
  requireUid();
  const text = rawText.trim();
  if (!text || text.length > 2000) {
    throw new Error("Message must be between 1 and 2000 characters.");
  }
  await updateDoc(doc(requireDb(), "groups", groupId, "messages", messageId), {
    text,
    editedAt: serverTimestamp()
  });
}

export async function softDeleteGroupMessage(groupId: string, messageId: string): Promise<void> {
  requireUid();
  await updateDoc(doc(requireDb(), "groups", groupId, "messages", messageId), {
    isDeleted: true,
    text: "This message was deleted",
    imageUrl: deleteField(),
    imageBase64: deleteField(),
    videoUrl: deleteField(),
    fileUrl: deleteField(),
    isEncrypted: deleteField(),
    encKeys: deleteField(),
    audioBase64: deleteField(),
    waveform: deleteField()
  });
}

// ======================= Friendships (matched to firestore.rules uids + requestedBy) =======================

export function observeFriendships(
  uid: string,
  onData: (friendships: Friendship[]) => void
): Unsubscribe {
  const q = query(collection(requireDb(), "friendships"), where("uids", "array-contains", uid));
  return onSnapshot(
    q,
    (snap) => {
      const list: Friendship[] = snap.docs
        .map((docSnap) => {
          const d = docSnap.data();
          const uids = Array.isArray(d.uids) ? (d.uids as string[]) : [];
          const userA = String(d.userA || uids[0] || "");
          const userB = String(d.userB || uids[1] || "");
          const requestedBy = String(d.requestedBy || "");
          const recipient = requestedBy === userA ? userB : userA;
          return {
            id: docSnap.id,
            participantUids: uids,
            uids,
            requestedBy,
            requesterId: requestedBy,
            recipientId: recipient,
            status: d.status === "ACCEPTED" ? "ACCEPTED" : "PENDING",
            userA,
            userB,
            displayNameA: String(d.displayNameA || ""),
            displayNameB: String(d.displayNameB || ""),
            usernameA: String(d.usernameA || ""),
            usernameB: String(d.usernameB || ""),
            initialsA: String(d.initialsA || "KL"),
            initialsB: String(d.initialsB || "KL"),
            photoUrlA: typeof d.photoUrlA === "string" ? d.photoUrlA : undefined,
            photoUrlB: typeof d.photoUrlB === "string" ? d.photoUrlB : undefined,
            createdAt: d.createdAt ?? null,
            updatedAt: d.updatedAt ?? null
          };
        })
        .sort((a, b) => timestampToMs(b.updatedAt) - timestampToMs(a.updatedAt));
      onData(list);
    },
    () => onData([])
  );
}

export async function sendFriendRequest(me: UserProfile, peer: DirectoryEntry): Promise<void> {
  const uid = requireUid();
  if (peer.userId === uid) throw new Error("You can't add yourself as a friend.");
  const pairId = conversationIdFor(uid, peer.userId);
  const ref = doc(requireDb(), "friendships", pairId);
  const existing = await getDoc(ref);
  if (existing.exists()) {
    const status = existing.data().status;
    if (status === "ACCEPTED") {
      throw new Error(`You are already friends with @${peer.username}.`);
    }
    if (existing.data().requestedBy !== uid) {
      await acceptFriendRequest(pairId, me);
      return;
    }
    throw new Error(`Friend request already sent to @${peer.username}.`);
  }

  const meIsA = uid < peer.userId;
  const userA = meIsA ? uid : peer.userId;
  const userB = meIsA ? peer.userId : uid;
  const pA = meIsA ? me.photoUrl : peer.photoUrl;
  const pB = meIsA ? peer.photoUrl : me.photoUrl;
  const payload: Record<string, unknown> = {
    uids: [userA, userB],
    userA,
    userB,
    requestedBy: uid,
    status: "PENDING",
    displayNameA: meIsA ? me.displayName : peer.displayName,
    displayNameB: meIsA ? peer.displayName : me.displayName,
    usernameA: meIsA ? me.username : peer.username,
    usernameB: meIsA ? peer.username : me.username,
    initialsA: meIsA ? me.avatarInitials : peer.avatarInitials,
    initialsB: meIsA ? peer.avatarInitials : me.avatarInitials,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  };
  if (pA && pA.length <= 80_000) payload.photoUrlA = pA;
  if (pB && pB.length <= 80_000) payload.photoUrlB = pB;
  await setDoc(ref, payload);
}

export async function acceptFriendRequest(pairId: string, me: UserProfile): Promise<void> {
  const uid = requireUid();
  const ref = doc(requireDb(), "friendships", pairId);
  const snap = await getDoc(ref);
  if (!snap.exists()) throw new Error("Friend request no longer exists.");
  const meIsA = snap.data().userA === uid;
  const patch: Record<string, unknown> = {
    status: "ACCEPTED",
    updatedAt: serverTimestamp(),
    [meIsA ? "displayNameA" : "displayNameB"]: me.displayName,
    [meIsA ? "usernameA" : "usernameB"]: me.username,
    [meIsA ? "initialsA" : "initialsB"]: me.avatarInitials
  };
  if (me.photoUrl && me.photoUrl.length <= 80_000) {
    patch[meIsA ? "photoUrlA" : "photoUrlB"] = me.photoUrl;
  }
  await updateDoc(ref, patch);
}

export async function removeFriendship(pairId: string): Promise<void> {
  requireUid();
  await deleteDoc(doc(requireDb(), "friendships", pairId));
}

// ======================= 24h Mutual-Friends Stories =======================

export function observeActiveStories(
  myUid: string,
  connectedPeerUids: string[],
  onData: (groups: StoryGroup[]) => void,
  onError: (message: string) => void
): Unsubscribe {
  const allowedAuthors = Array.from(new Set([myUid, ...connectedPeerUids.filter(Boolean)])).slice(0, 25);
  if (allowedAuthors.length === 0) {
    onData([]);
    return () => {};
  }
  const firestore = requireDb();
  const byAuthor = new Map<string, Story[]>();

  const emitCombined = () => {
    const nowMs = Date.now();
    const groups: StoryGroup[] = [];
    for (const [authorId, rawItems] of byAuthor.entries()) {
      const items = rawItems
        .filter((s) => s.authorId && (!s.expiresAt || timestampToMs(s.expiresAt) > nowMs))
        .sort((a, b) => timestampToMs(a.createdAt) - timestampToMs(b.createdAt));
      if (items.length === 0) continue;
      const latest = items[items.length - 1];
      groups.push({
        authorId,
        authorUsername: latest.authorUsername,
        authorDisplayName: latest.authorDisplayName,
        authorInitials: latest.authorInitials,
        authorPhotoUrl: latest.authorPhotoUrl,
        stories: items,
        hasUnviewed: authorId !== myUid && items.some((s) => !s.viewerUids.includes(myUid))
      });
    }
    groups.sort((a, b) => {
      if (a.authorId === myUid && b.authorId !== myUid) return -1;
      if (b.authorId === myUid && a.authorId !== myUid) return 1;
      if (a.hasUnviewed !== b.hasUnviewed) return a.hasUnviewed ? -1 : 1;
      const aLast = timestampToMs(a.stories[a.stories.length - 1]?.createdAt);
      const bLast = timestampToMs(b.stories[b.stories.length - 1]?.createdAt);
      return bLast - aLast;
    });
    onData(groups);
  };

  const unsubs = allowedAuthors.map((authorId) => {
    const q = query(collection(firestore, "stories"), where("authorId", "==", authorId));
    return onSnapshot(
      q,
      (snap) => {
        const list: Story[] = snap.docs.map((docSnap) => {
          const d = docSnap.data();
          return {
            id: docSnap.id,
            authorId: String(d.authorId || ""),
            authorUsername: String(d.authorUsername || ""),
            authorDisplayName: String(d.authorDisplayName || ""),
            authorInitials: String(d.authorInitials || "KL"),
            authorPhotoUrl: typeof d.authorPhotoUrl === "string" ? d.authorPhotoUrl : undefined,
            mediaType: (d.mediaType || "TEXT") as StoryMediaType,
            text: typeof d.text === "string" ? d.text : undefined,
            bgColorHex: typeof d.bgColorHex === "string" ? d.bgColorHex : undefined,
            imageUrl: typeof d.imageUrl === "string" ? d.imageUrl : undefined,
            imageBase64: typeof d.imageBase64 === "string" ? d.imageBase64 : undefined,
            imageMime: typeof d.imageMime === "string" ? d.imageMime : undefined,
            videoUrl: typeof d.videoUrl === "string" ? d.videoUrl : undefined,
            videoMime: typeof d.videoMime === "string" ? d.videoMime : undefined,
            videoDurationMs: typeof d.videoDurationMs === "number" ? d.videoDurationMs : undefined,
            viewerUids: Array.isArray(d.viewerUids) ? d.viewerUids : [],
            createdAt: d.createdAt ?? null,
            expiresAt: d.expiresAt ?? null
          };
        });
        byAuthor.set(authorId, list);
        emitCombined();
      },
      (err) => {
        byAuthor.delete(authorId);
        emitCombined();
        if (authorId === myUid) {
          onError(friendlyFirestoreMessage(err, "stories"));
        }
      }
    );
  });

  return () => unsubs.forEach((u) => u());
}

export async function createStory(
  me: UserProfile,
  payload: {
    mediaType: StoryMediaType;
    text?: string;
    bgColorHex?: string;
    imageUrl?: string;
    imageBase64?: string;
    imageMime?: string;
    videoUrl?: string;
    videoMime?: string;
    videoDurationMs?: number;
  }
): Promise<void> {
  const uid = requireUid();
  const expiresAt = Timestamp.fromMillis(Date.now() + 24 * 60 * 60 * 1000);
  const docPayload: Record<string, unknown> = {
    authorId: uid,
    authorUsername: me.username,
    authorDisplayName: me.displayName,
    authorInitials: me.avatarInitials,
    mediaType: payload.mediaType,
    viewerUids: [],
    createdAt: serverTimestamp(),
    expiresAt
  };
  if (me.photoUrl) docPayload.authorPhotoUrl = me.photoUrl;
  const cleanText = payload.text?.trim().slice(0, 500);
  if (cleanText) docPayload.text = cleanText;
  if (payload.bgColorHex) docPayload.bgColorHex = payload.bgColorHex.slice(0, 12);
  if (payload.imageUrl?.startsWith("https://")) docPayload.imageUrl = payload.imageUrl.slice(0, 500);
  if (payload.imageBase64 && payload.imageBase64.length <= 450_000) docPayload.imageBase64 = payload.imageBase64;
  if (payload.imageMime) docPayload.imageMime = payload.imageMime.slice(0, 40);
  if (payload.videoUrl?.startsWith("https://")) docPayload.videoUrl = payload.videoUrl.slice(0, 500);
  if (payload.videoMime) docPayload.videoMime = payload.videoMime.slice(0, 40);
  if (typeof payload.videoDurationMs === "number") {
    docPayload.videoDurationMs = Math.min(600_000, Math.max(0, Math.round(payload.videoDurationMs)));
  }

  await addDoc(collection(requireDb(), "stories"), docPayload);
}

export async function markStoryViewed(story: Story): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db || story.authorId === uid || story.viewerUids.includes(uid)) return;
  try {
    await updateDoc(doc(db, "stories", story.id), {
      viewerUids: arrayUnion(uid)
    });
  } catch {
    // Non-critical if story expired concurrently
  }
}

export async function deleteStory(storyId: string): Promise<void> {
  requireUid();
  await deleteDoc(doc(requireDb(), "stories", storyId));
}

export async function purgeMyExpiredStories(): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db) return;
  try {
    const nowMs = Date.now();
    const snap = await getDocs(query(collection(db, "stories"), where("authorId", "==", uid)));
    const expired = snap.docs.filter((docSnap) => {
      const exp = docSnap.data().expiresAt;
      const expMs = exp && typeof exp.toDate === "function" ? exp.toDate().getTime() : Number.MAX_SAFE_INTEGER;
      return expMs <= nowMs;
    });
    if (expired.length === 0) return;
    const batch = writeBatch(db);
    expired.slice(0, 50).forEach((docSnap) => batch.delete(docSnap.ref));
    await batch.commit();
  } catch {
    // Best-effort cleanup; ignore when offline
  }
}

// ======================= Call Logs (per-user history synced with Android) =======================

export function observeCallLogs(
  uid: string,
  onData: (logs: CallLogEntry[]) => void
): Unsubscribe {
  const q = query(collection(requireDb(), "callLogs"), where("participantUids", "array-contains", uid));
  return onSnapshot(
    q,
    (snap) => {
      const list: CallLogEntry[] = snap.docs
        .filter((docSnap) => {
          const d = docSnap.data();
          const deletedBy = Array.isArray(d.deletedBy) ? (d.deletedBy as string[]) : [];
          return !deletedBy.includes(uid);
        })
        .map((docSnap) => {
          const d = docSnap.data();
          const callerId = String(d.callerId || "");
          const isOutgoing = callerId === uid;
          const peerUid = isOutgoing ? String(d.calleeId || "") : callerId;
          const participantUids = Array.isArray(d.participantUids) ? (d.participantUids as string[]) : [];
          const convId =
            participantUids.length === 2
              ? [...participantUids].sort().join("_")
              : conversationIdFor(uid, peerUid);
          const rawStatus = String(d.status || "ENDED").toUpperCase();
          const outcome: CallLogEntry["outcome"] =
            rawStatus === "COMPLETED"
              ? "CONNECTED"
              : rawStatus === "MISSED" || rawStatus === "DECLINED" || rawStatus === "CANCELLED"
                ? rawStatus
                : "ENDED";
          const durationSec = typeof d.durationSec === "number" ? d.durationSec : 0;
          return {
            id: docSnap.id,
            conversationId: convId,
            peerUid,
            peerName: String(
              (isOutgoing ? d.calleeDisplayName : d.callerDisplayName) || "KLYRO User"
            ),
            peerUsername: String((isOutgoing ? d.calleeUsername : d.callerUsername) || ""),
            peerInitials: String((isOutgoing ? d.calleeInitials : d.callerInitials) || "KL"),
            peerPhotoUrl:
              typeof (isOutgoing ? d.calleePhotoUrl : d.callerPhotoUrl) === "string"
                ? String(isOutgoing ? d.calleePhotoUrl : d.callerPhotoUrl)
                : undefined,
            direction: isOutgoing ? "OUTGOING" : "INCOMING",
            outcome,
            durationMs: Math.max(0, durationSec * 1000),
            createdAt: (d.createdAt as Timestamp | null) ?? null
          };
        })
        .sort((a, b) => timestampToMs(b.createdAt) - timestampToMs(a.createdAt));
      onData(list);
    },
    () => onData([])
  );
}

export async function deleteCallLog(logId: string): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db || !logId) return;
  try {
    await updateDoc(doc(db, "callLogs", logId), {
      deletedBy: arrayUnion(uid)
    });
  } catch {
    // Ignore offline
  }
}

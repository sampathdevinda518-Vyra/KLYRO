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
  onSnapshot,
  query,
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
  type ChatMessage,
  type Conversation,
  type DirectoryEntry,
  type Friendship,
  type MessageType,
  type Story,
  type StoryGroup,
  type StoryMediaType,
  type UserPresence,
  type UserProfile
} from "../types";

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
    return `Permission denied${target}. Check your Firestore Security Rules match the KLYRO rules.`;
  }
  if (code === "unavailable" || message.toLowerCase().includes("offline")) {
    return "You appear to be offline. Messages will sync automatically once reconnected.";
  }
  return message;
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
        avatarInitials: String(d.avatarInitials || "WZ"),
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

  const batch = writeBatch(firestore);
  batch.set(userRef, userPayload);
  if (!existingDir.exists()) {
    batch.set(dirRef, {
      userId: uid,
      username,
      displayName,
      avatarInitials: initials,
      createdAt: serverTimestamp(),
      lastSeen: serverTimestamp()
    });
  }
  await batch.commit();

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

  if (renamed) {
    const target = await getDoc(newDirRef);
    if (target.exists() && target.data().userId !== uid) {
      throw new Error(`@${newUsername} is already taken.`);
    }
  }

  const batch = writeBatch(firestore);
  batch.update(userRef, {
    username: newUsername,
    displayName: newDisplayName,
    avatarInitials: newInitials,
    lastSeen: serverTimestamp()
  });

  if (renamed) {
    batch.delete(oldDirRef);
    batch.set(newDirRef, {
      userId: uid,
      username: newUsername,
      displayName: newDisplayName,
      avatarInitials: newInitials,
      ...(current.photoUrl ? { photoUrl: current.photoUrl } : {}),
      createdAt: serverTimestamp(),
      lastSeen: serverTimestamp()
    });
  } else {
    batch.update(oldDirRef, {
      displayName: newDisplayName,
      avatarInitials: newInitials,
      lastSeen: serverTimestamp()
    });
  }

  await batch.commit();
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

  const q = query(collection(firestore, "conversations"), where("participantUids", "array-contains", uid));
  const convSnap = await getDocs(q);

  const batch = writeBatch(firestore);
  batch.update(userRef, { photoUrl: value, lastSeen: serverTimestamp() });
  batch.update(dirRef, { photoUrl: value, lastSeen: serverTimestamp() });
  convSnap.docs.forEach((convDoc) => {
    const field = convDoc.data().userA === uid ? "photoUrlA" : "photoUrlB";
    batch.update(convDoc.ref, { [field]: value, updatedAt: serverTimestamp() });
  });
  await batch.commit();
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

export async function setPresence(isOnline: boolean): Promise<void> {
  const uid = auth?.currentUser?.uid;
  if (!uid || !db) return;
  try {
    await setDoc(doc(db, "presence", uid), {
      userId: uid,
      isOnline,
      lastSeen: serverTimestamp()
    });
  } catch {
    // Safe fallback if temporarily offline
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
      onData({
        docId: snap.id,
        userId: String(d.userId || peerUid),
        isOnline: Boolean(d.isOnline),
        lastSeen: d.lastSeen ?? null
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
    avatarInitials: String(d.avatarInitials || "WZ"),
    createdAt: d.createdAt ?? null,
    lastSeen: d.lastSeen ?? null
  };
}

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
      displayNameA: meIsA ? me.displayName : peer.displayName,
      displayNameB: meIsA ? peer.displayName : me.displayName,
      usernameA: meIsA ? me.username : peer.username,
      usernameB: meIsA ? peer.username : me.username,
      initialsA: meIsA ? me.avatarInitials : peer.avatarInitials,
      initialsB: meIsA ? peer.avatarInitials : me.avatarInitials,
      lastMessagePreview: `Say hello to @${peer.username}`,
      lastMessageType: "NONE",
      lastMessageSenderId: uid,
      lastMessageAt: serverTimestamp(),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    };
    if (pA) payload.photoUrlA = pA;
    if (pB) payload.photoUrlB = pB;
    await setDoc(convRef, payload);
  }
  return convId;
}

export function observeMessages(
  conversationId: string,
  uid: string,
  onData: (messages: ChatMessage[]) => void,
  onError: (message: string) => void
): Unsubscribe {
  const q = query(
    collection(requireDb(), "conversations", conversationId, "messages"),
    where("participantUids", "array-contains", uid)
  );
  return onSnapshot(
    q,
    (snap) => {
      const list: ChatMessage[] = snap.docs
        .map((docSnap) => {
          const d = docSnap.data();
          return {
            id: docSnap.id,
            senderId: String(d.senderId || ""),
            senderUsername: String(d.senderUsername || ""),
            participantUids: Array.isArray(d.participantUids) ? d.participantUids : [],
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
            waveform: Array.isArray(d.waveform) ? d.waveform : undefined,
            readBy: Array.isArray(d.readBy) ? d.readBy : [],
            createdAt: d.createdAt ?? null
          };
        })
        .sort((a, b) => (timestampToMs(a.createdAt) || Number.MAX_SAFE_INTEGER) - (timestampToMs(b.createdAt) || Number.MAX_SAFE_INTEGER));
      onData(list);
    },
    (err) => onError(friendlyFirestoreMessage(err, `conversations/${conversationId}/messages`))
  );
}

async function sendMessageInternal(
  conversation: Conversation,
  me: UserProfile,
  type: MessageType,
  preview: string,
  extraFields: Record<string, unknown>
): Promise<void> {
  const uid = requireUid();
  const firestore = requireDb();
  const convRef = doc(firestore, "conversations", conversation.id);
  const msgRef = doc(collection(convRef, "messages"));

  const msgPayload: Record<string, unknown> = {
    senderId: uid,
    senderUsername: me.username,
    participantUids: conversation.participantUids,
    type,
    ...extraFields,
    readBy: [uid],
    createdAt: serverTimestamp()
  };

  const meIsA = conversation.userA === uid;
  const peerUid = meIsA ? conversation.userB : conversation.userA;
  const convUpdate: Record<string, unknown> = {
    lastMessagePreview: preview.slice(0, 160),
    lastMessageType: type,
    lastMessageSenderId: uid,
    lastMessageAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    [meIsA ? "displayNameA" : "displayNameB"]: me.displayName,
    [meIsA ? "usernameA" : "usernameB"]: me.username,
    [meIsA ? "initialsA" : "initialsB"]: me.avatarInitials,
    [`unreadCounts.${peerUid}`]: increment(1),
    [`unreadCounts.${uid}`]: 0
  };
  if (me.photoUrl) {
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
  rawText: string
): Promise<void> {
  const text = rawText.trim();
  if (!text || text.length > 2000) {
    throw new Error("Message must be between 1 and 2000 characters.");
  }
  await sendMessageInternal(conversation, me, "TEXT", text.slice(0, 160), { text });
}

export async function sendImageMessage(
  conversation: Conversation,
  me: UserProfile,
  payload: { imageUrl?: string; imageBase64?: string; mime: string; caption?: string }
): Promise<void> {
  const cleanUrl =
    payload.imageUrl?.startsWith("https://") && payload.imageUrl.length <= 500
      ? payload.imageUrl
      : undefined;
  const cleanBase64 =
    payload.imageBase64 && payload.imageBase64.length <= 450_000 ? payload.imageBase64 : undefined;
  if (!cleanUrl && !cleanBase64) {
    throw new Error("Image upload failed or exceeds free-tier size limit.");
  }
  const cleanCaption = payload.caption?.trim().slice(0, 2000) || undefined;
  const extra: Record<string, unknown> = { imageMime: payload.mime.slice(0, 40) };
  if (cleanUrl) extra.imageUrl = cleanUrl;
  if (cleanBase64) extra.imageBase64 = cleanBase64;
  if (cleanCaption) extra.text = cleanCaption;
  await sendMessageInternal(
    conversation,
    me,
    "IMAGE",
    cleanCaption ? `Photo: ${cleanCaption}`.slice(0, 160) : "Photo",
    extra
  );
}

export async function sendVoiceMessage(
  conversation: Conversation,
  me: UserProfile,
  audioBase64: string,
  durationMs: number,
  waveform: number[]
): Promise<void> {
  if (!audioBase64 || audioBase64.length > 450_000) {
    throw new Error("Voice note exceeds free-tier size limit.");
  }
  const safeDuration = Math.min(180_000, Math.max(0, Math.round(durationMs)));
  const mins = Math.floor(safeDuration / 60000);
  const secs = Math.floor((safeDuration % 60000) / 1000);
  const label = `Voice note (${mins}:${String(secs).padStart(2, "0")})`;

  await sendMessageInternal(conversation, me, "VOICE", label, {
    audioBase64,
    audioDurationMs: safeDuration,
    waveform: waveform.slice(0, 64).map((v) => Math.min(1, Math.max(0.05, Number(v) || 0.2)))
  });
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

export async function deleteMessage(conversationId: string, messageId: string): Promise<void> {
  requireUid();
  const firestore = requireDb();
  await writeBatch(firestore)
    .delete(doc(firestore, "conversations", conversationId, "messages", messageId))
    .commit();
}

export async function sendVideoMessage(
  conversation: Conversation,
  me: UserProfile,
  payload: { videoUrl: string; videoMime: string; videoDurationMs: number; caption?: string }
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
  await sendMessageInternal(
    conversation,
    me,
    "VIDEO",
    cleanCaption ? `Video: ${cleanCaption}`.slice(0, 160) : "Video",
    extra
  );
}

export function observeFriendships(
  uid: string,
  onData: (friendships: Friendship[]) => void
): Unsubscribe {
  const q = query(collection(requireDb(), "friendships"), where("participantUids", "array-contains", uid));
  return onSnapshot(
    q,
    (snap) => {
      const list: Friendship[] = snap.docs.map((docSnap) => {
        const d = docSnap.data();
        return {
          id: docSnap.id,
          participantUids: Array.isArray(d.participantUids) ? d.participantUids : [],
          requesterId: String(d.requesterId || ""),
          recipientId: String(d.recipientId || ""),
          status: d.status === "ACCEPTED" ? "ACCEPTED" : "PENDING",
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
          createdAt: d.createdAt ?? null,
          updatedAt: d.updatedAt ?? null
        };
      });
      onData(list);
    },
    () => onData([])
  );
}

export async function sendFriendRequest(me: UserProfile, peer: DirectoryEntry): Promise<void> {
  const uid = requireUid();
  if (peer.userId === uid) throw new Error("You can't add yourself as a friend.");
  const pairId = conversationIdFor(uid, peer.userId);
  const meIsA = uid < peer.userId;
  const payload: Record<string, unknown> = {
    participantUids: [meIsA ? uid : peer.userId, meIsA ? peer.userId : uid],
    requesterId: uid,
    recipientId: peer.userId,
    status: "PENDING",
    userA: meIsA ? uid : peer.userId,
    userB: meIsA ? peer.userId : uid,
    displayNameA: meIsA ? me.displayName : peer.displayName,
    displayNameB: meIsA ? peer.displayName : me.displayName,
    usernameA: meIsA ? me.username : peer.username,
    usernameB: meIsA ? peer.username : me.username,
    initialsA: meIsA ? me.avatarInitials : peer.avatarInitials,
    initialsB: meIsA ? peer.avatarInitials : me.avatarInitials,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  };
  if (meIsA ? me.photoUrl : peer.photoUrl) payload.photoUrlA = meIsA ? me.photoUrl : peer.photoUrl;
  if (meIsA ? peer.photoUrl : me.photoUrl) payload.photoUrlB = meIsA ? peer.photoUrl : me.photoUrl;
  await setDoc(doc(requireDb(), "friendships", pairId), payload);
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
  if (me.photoUrl) patch[meIsA ? "photoUrlA" : "photoUrlB"] = me.photoUrl;
  await updateDoc(ref, patch);
}

export async function removeFriendship(pairId: string): Promise<void> {
  requireUid();
  await deleteDoc(doc(requireDb(), "friendships", pairId));
}

export function observeActiveStories(
  myUid: string,
  mutualFriendUids: string[],
  onData: (groups: StoryGroup[]) => void,
  onError: (message: string) => void
): Unsubscribe {
  const allowedAuthors = Array.from(new Set([myUid, ...mutualFriendUids.filter(Boolean)])).slice(0, 30);
  if (allowedAuthors.length === 0) {
    onData([]);
    return () => {};
  }
  const q = query(collection(requireDb(), "stories"), where("authorId", "in", allowedAuthors));
  return onSnapshot(
    q,
    (snap) => {
      const nowMs = Date.now();
      const stories: Story[] = snap.docs
        .map((docSnap) => {
          const d = docSnap.data();
          return {
            id: docSnap.id,
            authorId: String(d.authorId || ""),
            authorUsername: String(d.authorUsername || ""),
            authorDisplayName: String(d.authorDisplayName || ""),
            authorInitials: String(d.authorInitials || "WZ"),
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
        })
        .filter((s) => s.authorId && (!s.expiresAt || timestampToMs(s.expiresAt) > nowMs));

      const grouped = new Map<string, Story[]>();
      for (const s of stories) {
        const list = grouped.get(s.authorId) ?? [];
        list.push(s);
        grouped.set(s.authorId, list);
      }

      const groups: StoryGroup[] = Array.from(grouped.entries()).map(([authorId, items]) => {
        items.sort((a, b) => timestampToMs(a.createdAt) - timestampToMs(b.createdAt));
        const latest = items[items.length - 1];
        return {
          authorId,
          authorUsername: latest.authorUsername,
          authorDisplayName: latest.authorDisplayName,
          authorInitials: latest.authorInitials,
          authorPhotoUrl: latest.authorPhotoUrl,
          stories: items,
          hasUnviewed: authorId !== myUid && items.some((s) => !s.viewerUids.includes(myUid))
        };
      });

      groups.sort((a, b) => {
        if (a.authorId === myUid && b.authorId !== myUid) return -1;
        if (b.authorId === myUid && a.authorId !== myUid) return 1;
        if (a.hasUnviewed !== b.hasUnviewed) return a.hasUnviewed ? -1 : 1;
        const aLast = timestampToMs(a.stories[a.stories.length - 1]?.createdAt);
        const bLast = timestampToMs(b.stories[b.stories.length - 1]?.createdAt);
        return bLast - aLast;
      });
      onData(groups);
    },
    (err) => onError(friendlyFirestoreMessage(err, "stories"))
  );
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

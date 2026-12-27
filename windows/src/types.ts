import type { Timestamp } from "firebase/firestore";

export type VisualMode = "PERFORMANCE" | "BALANCED" | "APPEARANCE";
export type MessageType = "NONE" | "TEXT" | "VOICE" | "IMAGE" | "VIDEO" | "FILE";
export type StoryMediaType = "TEXT" | "IMAGE" | "VIDEO";

export interface UserProfile {
  docId: string;
  userId: string;
  username: string;
  displayName: string;
  email?: string;
  photoUrl?: string;
  avatarInitials: string;
  e2eePublicKey?: string;
  e2eeDevices?: Record<string, string>;
  createdAt?: Timestamp | null;
  lastSeen?: Timestamp | null;
}

export interface DirectoryEntry {
  docId: string;
  userId: string;
  username: string;
  displayName: string;
  photoUrl?: string;
  avatarInitials: string;
  e2eePublicKey?: string;
  e2eeDevices?: Record<string, string>;
  createdAt?: Timestamp | null;
  lastSeen?: Timestamp | null;
}

export interface UserPresence {
  docId: string;
  userId: string;
  isOnline: boolean;
  lastSeen?: Timestamp | null;
}

export interface Conversation {
  id: string;
  participantUids: string[];
  userA: string;
  userB: string;
  displayNameA: string;
  displayNameB: string;
  usernameA: string;
  usernameB: string;
  initialsA: string;
  initialsB: string;
  photoUrlA?: string;
  photoUrlB?: string;
  lastMessagePreview: string;
  lastMessageType: MessageType;
  lastMessageSenderId: string;
  lastMessageAt?: Timestamp | null;
  unreadCounts?: Record<string, number>;
  typingAt?: Record<string, Timestamp | null>;
  createdAt?: Timestamp | null;
  updatedAt?: Timestamp | null;
}

export interface GroupMember {
  userId: string;
  displayName: string;
  username: string;
  initials: string;
  photoUrl?: string;
}

export interface GroupChat {
  id: string;
  name: string;
  photoUrl?: string;
  initials: string;
  adminId: string;
  memberUids: string[];
  members: Record<string, GroupMember>;
  lastMessagePreview: string;
  lastMessageType: MessageType;
  lastMessageSenderId: string;
  lastMessageSenderName: string;
  lastMessageAt?: Timestamp | null;
  unreadCounts?: Record<string, number>;
  typingAt?: Record<string, Timestamp | null>;
  createdAt?: Timestamp | null;
  updatedAt?: Timestamp | null;
}

export interface ReplyTarget {
  messageId: string;
  senderName: string;
  preview: string;
  type: MessageType;
}

export interface Friendship {
  id: string;
  participantUids: string[];
  uids?: string[];
  requestedBy?: string;
  requesterId: string;
  recipientId: string;
  status: "PENDING" | "ACCEPTED";
  userA: string;
  userB: string;
  displayNameA: string;
  displayNameB: string;
  usernameA: string;
  usernameB: string;
  initialsA: string;
  initialsB: string;
  photoUrlA?: string;
  photoUrlB?: string;
  createdAt?: Timestamp | null;
  updatedAt?: Timestamp | null;
}

export interface ChatMessage {
  id: string;
  senderId: string;
  senderUsername: string;
  senderDisplayName?: string;
  participantUids: string[];
  type: MessageType;
  text?: string;
  imageUrl?: string;
  imageBase64?: string;
  imageMime?: string;
  videoUrl?: string;
  videoMime?: string;
  videoDurationMs?: number;
  audioBase64?: string;
  audioDurationMs?: number;
  waveform?: number[];
  fileUrl?: string;
  fileName?: string;
  fileMime?: string;
  fileSize?: number;
  isEncrypted?: boolean;
  encVersion?: number;
  encMime?: string;
  encFileName?: string;
  encSize?: number;
  encKeys?: Record<string, { epk: string; iv: string; wk: string }>;
  isDeleted?: boolean;
  editedAt?: Timestamp | null;
  reactions?: Record<string, string>;
  replyToId?: string;
  replyToSenderName?: string;
  replyToPreview?: string;
  replyToType?: MessageType;
  readBy: string[];
  createdAt?: Timestamp | null;
}

export interface CallLogEntry {
  id: string;
  conversationId: string;
  peerUid: string;
  peerName: string;
  peerUsername: string;
  peerInitials: string;
  peerPhotoUrl?: string;
  direction: "INCOMING" | "OUTGOING";
  outcome: "CONNECTED" | "MISSED" | "DECLINED" | "ENDED" | "CANCELLED";
  durationMs: number;
  createdAt?: Timestamp | null;
}

export interface Story {
  id: string;
  authorId: string;
  authorUsername: string;
  authorDisplayName: string;
  authorInitials: string;
  authorPhotoUrl?: string;
  mediaType: StoryMediaType;
  text?: string;
  bgColorHex?: string;
  imageUrl?: string;
  imageBase64?: string;
  imageMime?: string;
  videoUrl?: string;
  videoMime?: string;
  videoDurationMs?: number;
  viewerUids: string[];
  createdAt?: Timestamp | null;
  expiresAt?: Timestamp | null;
}

export interface StoryGroup {
  authorId: string;
  authorUsername: string;
  authorDisplayName: string;
  authorInitials: string;
  authorPhotoUrl?: string;
  stories: Story[];
  hasUnviewed: boolean;
}

export interface ViewedUserProfile {
  userId: string;
  username: string;
  displayName: string;
  avatarInitials: string;
  photoUrl?: string;
  email?: string;
  createdAt?: Timestamp | null;
  isMe: boolean;
  canStartChat: boolean;
}

export interface PublicDesktopSettings {
  visualMode: VisualMode;
  notificationsEnabled: boolean;
  minimizeToTray: boolean;
  startWithWindows: boolean;
  appLockEnabled: boolean;
  hasPin: boolean;
  encryptionAvailable: boolean;
}

export interface UpdateStatusPayload {
  status:
    | "idle"
    | "checking"
    | "available"
    | "up-to-date"
    | "downloading"
    | "downloaded"
    | "dev-mode"
    | "browser"
    | "error";
  currentVersion: string;
  latestVersion?: string;
  percent?: number;
  message?: string;
}

export interface WyzeDesktopBridge {
  isDesktop: true;
  platform: string;
  getSettings: () => Promise<PublicDesktopSettings>;
  updateSettings: (
    patch: Partial<
      Pick<
        PublicDesktopSettings,
        "visualMode" | "notificationsEnabled" | "minimizeToTray" | "startWithWindows" | "appLockEnabled"
      >
    >
  ) => Promise<PublicDesktopSettings>;
  setPin: (pin: string) => Promise<PublicDesktopSettings>;
  verifyPin: (pin: string) => Promise<boolean>;
  removePin: (currentPin: string) => Promise<{ ok: boolean; settings: PublicDesktopSettings }>;
  uploadToCatbox: (bytes: Uint8Array, filename: string, mime: string) => Promise<string | null>;
  showNotification: (payload: { conversationId: string; title: string; body: string }) => Promise<void>;
  dismissNotification: (conversationId: string) => Promise<void>;
  googleLoopbackSignIn: (clientId: string) => Promise<{ idToken?: string; accessToken?: string }>;
  firebaseBrowserSignIn: () => Promise<{ idToken?: string; accessToken?: string }>;
  getAppVersion: () => Promise<string>;
  checkForUpdates: () => Promise<UpdateStatusPayload>;
  installUpdate: () => Promise<boolean>;
  onUpdateStatus: (cb: (payload: UpdateStatusPayload) => void) => () => void;
  onOpenConversation: (cb: (conversationId: string) => void) => () => void;
  onBeforeShutdown: (cb: () => void) => () => void;
  onFocusSearch: (cb: () => void) => () => void;
  onWindowVisibility: (cb: (visible: boolean) => void) => () => void;
  showIncomingCallPopup: (payload: {
    callId: string;
    callerName: string;
    callerUsername: string;
    subtitle?: string;
    initials?: string;
    photoUrl?: string;
  }) => void;
  closeIncomingCallPopup: () => void;
  onCallPopupAction: (cb: (payload: { action: "answer" | "decline"; callId: string }) => void) => () => void;
  setContentProtection: (enabled: boolean) => void;
  notifyShutdownReady: () => void;
  minimizeWindow: () => void;
  toggleMaximizeWindow: () => void;
  hideOrCloseWindow: () => void;
}

declare global {
  interface Window {
    wyzeDesktop?: WyzeDesktopBridge;
  }
}

export const ONLINE_TTL_MS = 180_000;
export const TYPING_TTL_MS = 6_500;
export const QUICK_REACTIONS = ["👍", "❤️", "😂", "😮", "😢", "🔥"];
const USERNAME_REGEX = /^[a-z0-9_]{3,24}$/;

export function normalizeUsername(raw: string): string {
  return raw.trim().replace(/^@+/, "").toLowerCase();
}

export function isValidUsername(raw: string): boolean {
  return USERNAME_REGEX.test(normalizeUsername(raw));
}

export function suggestUsername(displayName?: string | null, email?: string | null, uid = "01"): string {
  const seed = (displayName?.trim() || email?.split("@")[0] || "user")
    .toLowerCase()
    .replace(/[^a-z0-9_]/g, "_")
    .replace(/_+/g, "_")
    .replace(/^_|_$/g, "")
    .slice(0, 18);
  const suffix = uid.toLowerCase().replace(/[^a-z0-9]/g, "").slice(0, 4) || "01";
  const combined = seed.length >= 3 ? seed : `${seed}_${suffix}`;
  return combined.slice(0, 24).padEnd(3, "0");
}

export function initialsFor(displayName: string): string {
  const parts = displayName.trim().split(/\s+/).filter(Boolean);
  if (parts.length >= 2) return `${parts[0][0]}${parts[1][0]}`.toUpperCase();
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return "KL";
}

export function conversationIdFor(uid1: string, uid2: string): string {
  return [uid1, uid2].sort().join("_");
}

export function unreadCountFor(conv: Conversation, myUid: string): number {
  const v = conv.unreadCounts?.[myUid];
  return typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.floor(v) : 0;
}

export function groupUnreadCountFor(group: GroupChat, myUid: string): number {
  const v = group.unreadCounts?.[myUid];
  return typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.floor(v) : 0;
}

export function isPeerTyping(conv: Conversation, myUid: string, nowMs = Date.now()): boolean {
  const map = conv.typingAt;
  if (!map) return false;
  for (const [uid, ts] of Object.entries(map)) {
    if (uid === myUid) continue;
    const ms = timestampToMs(ts);
    if (ms > 0 && nowMs - ms <= TYPING_TTL_MS) return true;
  }
  return false;
}

export function groupTypingLabel(group: GroupChat, myUid: string, nowMs = Date.now()): string | null {
  const map = group.typingAt;
  if (!map) return null;
  const typers: string[] = [];
  for (const [uid, ts] of Object.entries(map)) {
    if (uid === myUid) continue;
    const ms = timestampToMs(ts);
    if (ms > 0 && nowMs - ms <= TYPING_TTL_MS) {
      const m = group.members[uid];
      typers.push(m?.displayName?.split(/\s+/)[0] || m?.username || "Someone");
    }
  }
  if (typers.length === 0) return null;
  if (typers.length === 1) return `${typers[0]} is typing…`;
  return `${typers.slice(0, 2).join(", ")} are typing…`;
}

export function formatMessagePreview(msg: ChatMessage): string {
  if (msg.isDeleted) return "This message was deleted";
  if (msg.type === "IMAGE") return msg.text ? `Photo: ${msg.text}` : "Photo";
  if (msg.type === "VIDEO") return msg.text ? `Video: ${msg.text}` : "Video";
  if (msg.type === "VOICE") {
    return `Voice note (${formatDuration(msg.audioDurationMs ?? 0)})`;
  }
  if (msg.type === "FILE") {
    const name = msg.encFileName || msg.fileName || "File";
    return msg.text ? `File: ${name}` : name;
  }
  return (msg.text || "Message").slice(0, 160);
}

export function makeReplyTarget(msg: ChatMessage, fallbackSenderName: string): ReplyTarget {
  return {
    messageId: msg.id,
    senderName: (msg.senderDisplayName || fallbackSenderName || `@${msg.senderUsername}`).slice(0, 50),
    preview: formatMessagePreview(msg).slice(0, 160),
    type: msg.type === "NONE" ? "TEXT" : msg.type
  };
}

export function friendshipPeer(fr: Friendship, myUid: string) {
  const meIsA = fr.userA === myUid;
  return {
    uid: meIsA ? fr.userB : fr.userA,
    displayName: meIsA ? fr.displayNameB : fr.displayNameA,
    username: meIsA ? fr.usernameB : fr.usernameA,
    initials: meIsA ? fr.initialsB : fr.initialsA,
    photoUrl: meIsA ? fr.photoUrlB : fr.photoUrlA
  };
}

export function peerOf(conv: Conversation, myUid: string) {
  const meIsA = conv.userA === myUid;
  return {
    uid: meIsA ? conv.userB : conv.userA,
    displayName: meIsA ? conv.displayNameB : conv.displayNameA,
    username: meIsA ? conv.usernameB : conv.usernameA,
    initials: meIsA ? conv.initialsB : conv.initialsA,
    photoUrl: meIsA ? conv.photoUrlB : conv.photoUrlA
  };
}

export function timestampToMs(ts?: Timestamp | null): number {
  if (!ts) return 0;
  try {
    return ts.toDate().getTime();
  } catch {
    return 0;
  }
}

export function isEffectivelyOnline(presence?: UserPresence | null, nowMs = Date.now()): boolean {
  if (!presence || !presence.isOnline) return false;
  const seenMs = timestampToMs(presence.lastSeen);
  if (!seenMs) return false;
  return nowMs - seenMs <= ONLINE_TTL_MS;
}

export function formatLastSeen(ts?: Timestamp | null, nowMs = Date.now()): string {
  const ms = timestampToMs(ts);
  if (!ms) return "Offline";
  const diffMs = Math.max(0, nowMs - ms);
  const mins = Math.floor(diffMs / 60_000);
  if (mins < 1) return "Last seen just now";
  if (mins < 60) return `Last seen ${mins}m ago`;

  const date = new Date(ms);
  const now = new Date(nowMs);
  const timeStr = date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });

  if (
    date.getFullYear() === now.getFullYear() &&
    date.getMonth() === now.getMonth() &&
    date.getDate() === now.getDate()
  ) {
    return `Last seen today at ${timeStr}`;
  }

  const yesterday = new Date(nowMs);
  yesterday.setDate(now.getDate() - 1);
  if (
    date.getFullYear() === yesterday.getFullYear() &&
    date.getMonth() === yesterday.getMonth() &&
    date.getDate() === yesterday.getDate()
  ) {
    return `Last seen yesterday at ${timeStr}`;
  }

  const dayStr = date.toLocaleDateString([], { month: "short", day: "numeric" });
  return `Last seen ${dayStr} at ${timeStr}`;
}

export function formatPresenceLabel(presence?: UserPresence | null, nowMs = Date.now()): string {
  if (isEffectivelyOnline(presence, nowMs)) return "Online";
  return formatLastSeen(presence?.lastSeen, nowMs);
}

export function formatTime(ts?: Timestamp | null): string {
  const ms = timestampToMs(ts);
  if (!ms) return "";
  const date = new Date(ms);
  const now = new Date();
  const sameDay =
    date.getFullYear() === now.getFullYear() &&
    date.getMonth() === now.getMonth() &&
    date.getDate() === now.getDate();
  if (sameDay) {
    return date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
  }
  return date.toLocaleDateString([], { month: "short", day: "numeric" });
}

export function formatDuration(ms: number): string {
  const totalSeconds = Math.max(0, Math.floor(ms / 1000));
  const mins = Math.floor(totalSeconds / 60);
  const secs = totalSeconds % 60;
  return `${mins}:${String(secs).padStart(2, "0")}`;
}

const EMOJI_TOKEN_REGEX = /\p{Extended_Pictographic}(?:\uFE0F|\u200D\p{Extended_Pictographic}\uFE0F?)*/u;

export function extractEmojiOnlyList(raw?: string | null): string[] | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed || trimmed.length > 32) return null;

  const compact = trimmed.replace(/\s+/g, "");
  if (!compact) return null;

  const SegmenterCtor = (Intl as unknown as { Segmenter?: new (loc?: string, opts?: { granularity: string }) => { segment(s: string): Iterable<{ segment: string }> } }).Segmenter;
  const graphemes: string[] = [];
  if (SegmenterCtor) {
    const seg = new SegmenterCtor(undefined, { granularity: "grapheme" });
    for (const part of seg.segment(compact)) {
      graphemes.push(part.segment);
    }
  } else {
    graphemes.push(...Array.from(compact));
  }

  if (graphemes.length === 0 || graphemes.length > 3) return null;
  for (const g of graphemes) {
    if (!EMOJI_TOKEN_REGEX.test(g)) return null;
  }
  return graphemes;
}

export function formatMemberSince(ts?: Timestamp | null): string {
  const ms = timestampToMs(ts);
  if (!ms) return "KLYRO Member";
  return `Joined ${new Date(ms).toLocaleDateString([], { month: "short", year: "numeric" })}`;
}

export function formatCallDateHeader(ts?: Timestamp | null, nowMs = Date.now()): string {
  const ms = timestampToMs(ts);
  if (!ms) return "Recent";
  const date = new Date(ms);
  const now = new Date(nowMs);
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const startOfDate = new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime();
  const diffDays = Math.round((startOfToday - startOfDate) / 86_400_000);
  if (diffDays <= 0) return "Today";
  if (diffDays === 1) return "Yesterday";
  return date.toLocaleDateString([], { month: "short", day: "numeric", year: "numeric" });
}

export function formatFileSize(bytes?: number): string {
  if (!bytes || bytes <= 0) return "";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

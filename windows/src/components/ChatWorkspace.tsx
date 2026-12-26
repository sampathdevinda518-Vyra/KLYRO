import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  BookOpen,
  Check,
  CheckCheck,
  ChevronDown,
  ChevronUp,
  Copy,
  Image as ImageIcon,
  Info,
  LogOut,
  MessageCircle,
  Mic,
  Paperclip,
  Pencil,
  Phone,
  Plus,
  Reply,
  Search,
  Send,
  Settings,
  Smile,
  Sparkles,
  Square,
  Trash2,
  Upload,
  Users,
  Video,
  X
} from "lucide-react";
import { Avatar } from "./Avatar";
import { AnimatedEmojiRow } from "./AnimatedEmoji";
import { StoriesStrip } from "./StoriesUI";
import { VoicePlayer } from "./VoicePlayer";
import { uploadChatPhoto, uploadChatVideo } from "../services/mediaService";
import { DesktopVoiceRecorder, type RecordedVoiceNote } from "../services/voiceService";
import {
  extractEmojiOnlyList,
  formatDuration,
  formatPresenceLabel,
  formatTime,
  groupTypingLabel,
  groupUnreadCountFor,
  isEffectivelyOnline,
  isPeerTyping,
  makeReplyTarget,
  peerOf,
  QUICK_REACTIONS,
  timestampToMs,
  unreadCountFor,
  type ChatMessage,
  type Conversation,
  type DirectoryEntry,
  type GroupChat,
  type ReplyTarget,
  type StoryGroup,
  type UserPresence,
  type UserProfile,
  type ViewedUserProfile,
  type VisualMode
} from "../types";

const QUICK_EMOJIS = [
  "😀", "😂", "❤️", "🔥", "👍", "🙏", "😍", "🎉",
  "😎", "😭", "😮", "👏", "💯", "✨", "🤝", "🎵",
  "🥳", "😴", "🤔", "😉", "😊", "💖", "🫶", "🚀"
];

interface ChatWorkspaceProps {
  profile: UserProfile;
  visualMode: VisualMode;
  conversations: Conversation[];
  groups: GroupChat[];
  storyGroups: StoryGroup[];
  activeThreadKind: "DM" | "GROUP" | null;
  activeThreadId: string | null;
  messages: ChatMessage[];
  presenceMap: Record<string, UserPresence>;
  nowMs: number;
  lookupResult: DirectoryEntry | null;
  lookupError: string | null;
  lookupBusy: boolean;
  searchInputRef: React.RefObject<HTMLInputElement | null>;
  onLookup: (query: string) => void;
  onClearLookup: () => void;
  onStartChat: (peer: DirectoryEntry) => void;
  onSelectConversation: (conversationId: string) => void;
  onSelectGroup: (groupId: string) => void;
  onOpenCreateGroup: () => void;
  onOpenGroupInfo: () => void;
  onOpenSettings: () => void;
  onViewProfile: (target: ViewedUserProfile) => void;
  onAddStory: () => void;
  onOpenStoryGroup: (group: StoryGroup) => void;
  onSendText: (text: string, replyTo?: ReplyTarget | null) => Promise<void>;
  onSendImage: (
    payload: { imageUrl?: string; imageBase64?: string; mime: string; caption?: string },
    replyTo?: ReplyTarget | null
  ) => Promise<void>;
  onSendVideo: (
    payload: { videoUrl: string; videoMime: string; videoDurationMs: number; caption?: string },
    replyTo?: ReplyTarget | null
  ) => Promise<void>;
  onSendVoice: (
    audioBase64: string,
    durationMs: number,
    waveform: number[],
    replyTo?: ReplyTarget | null
  ) => Promise<void>;
  onToggleReaction: (msg: ChatMessage, emoji: string) => Promise<void>;
  onEditMessage: (msgId: string, newText: string) => Promise<void>;
  onDeleteMessage: (messageId: string) => Promise<void>;
  onSetTyping: (isTyping: boolean) => void;
  onStartVoiceCall: (conv: Conversation) => void;
  callActive: boolean;
  onNotify: (msg: string) => void;
  onSignOut: () => void;
}

type ThreadListItem =
  | { kind: "DM"; id: string; sortMs: number; conv: Conversation }
  | { kind: "GROUP"; id: string; sortMs: number; group: GroupChat };

function groupReactions(reactions?: Record<string, string>) {
  if (!reactions) return [];
  const counts = new Map<string, string[]>();
  for (const [uid, emoji] of Object.entries(reactions)) {
    if (!emoji) continue;
    const list = counts.get(emoji) ?? [];
    list.push(uid);
    counts.set(emoji, list);
  }
  return Array.from(counts.entries()).map(([emoji, uids]) => ({ emoji, uids }));
}

export const ChatWorkspace: React.FC<ChatWorkspaceProps> = ({
  profile,
  visualMode,
  conversations,
  groups,
  storyGroups,
  activeThreadKind,
  activeThreadId,
  messages,
  presenceMap,
  nowMs,
  lookupResult,
  lookupError,
  lookupBusy,
  searchInputRef,
  onLookup,
  onClearLookup,
  onStartChat,
  onSelectConversation,
  onSelectGroup,
  onOpenCreateGroup,
  onOpenGroupInfo,
  onOpenSettings,
  onViewProfile,
  onAddStory,
  onOpenStoryGroup,
  onSendText,
  onSendImage,
  onSendVideo,
  onSendVoice,
  onToggleReaction,
  onEditMessage,
  onDeleteMessage,
  onSetTyping,
  onStartVoiceCall,
  callActive,
  onNotify,
  onSignOut
}) => {
  const [searchText, setSearchText] = useState("");
  const [showSearchBar, setShowSearchBar] = useState(false);
  const [sidebarTab, setSidebarTab] = useState<"CHATS" | "STORY">("CHATS");
  const [chatFilter, setChatFilter] = useState<"ALL" | "ONLINE" | "GROUPS">("ALL");
  const [draft, setDraft] = useState("");
  const [showEmoji, setShowEmoji] = useState(false);
  const [showAttachMenu, setShowAttachMenu] = useState(false);
  const [sendingMedia, setSendingMedia] = useState(false);
  const [dragging, setDragging] = useState(false);
  const [lightboxSrc, setLightboxSrc] = useState<string | null>(null);

  // Reply, Edit, React, Delete, In-Chat Search
  const [replyTarget, setReplyTarget] = useState<ReplyTarget | null>(null);
  const [editingMsg, setEditingMsg] = useState<ChatMessage | null>(null);
  const [deleteConfirmMsg, setDeleteConfirmMsg] = useState<ChatMessage | null>(null);
  const [reactPickerMsgId, setReactPickerMsgId] = useState<string | null>(null);
  const [flashMsgId, setFlashMsgId] = useState<string | null>(null);
  const [inChatSearchOpen, setInChatSearchOpen] = useState(false);
  const [inChatQuery, setInChatQuery] = useState("");
  const [searchMatchIdx, setSearchMatchIdx] = useState(0);

  const [contextMenu, setContextMenu] = useState<{
    x: number;
    y: number;
    msg: ChatMessage;
    isMine: boolean;
  } | null>(null);

  const [recording, setRecording] = useState(false);
  const [recordElapsedMs, setRecordElapsedMs] = useState(0);
  const [liveBars, setLiveBars] = useState<number[]>([]);
  const [voicePreview, setVoicePreview] = useState<RecordedVoiceNote | null>(null);

  const recorderRef = useRef(new DesktopVoiceRecorder());
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const videoInputRef = useRef<HTMLInputElement | null>(null);
  const scrollContainerRef = useRef<HTMLDivElement | null>(null);
  const msgDomRefs = useRef<Record<string, HTMLDivElement | null>>({});
  const composerInputRef = useRef<HTMLTextAreaElement | null>(null);
  const inChatSearchInputRef = useRef<HTMLInputElement | null>(null);
  const lastTypingSentRef = useRef(0);
  const typingIdleTimerRef = useRef<number | null>(null);

  const activeConv =
    activeThreadKind === "DM" && activeThreadId
      ? conversations.find((c) => c.id === activeThreadId) || null
      : null;
  const activeGroup =
    activeThreadKind === "GROUP" && activeThreadId
      ? groups.find((g) => g.id === activeThreadId) || null
      : null;
  const hasActiveThread = Boolean(activeConv || activeGroup);
  const activePeer = activeConv ? peerOf(activeConv, profile.userId) : null;
  const activePresence = activePeer ? presenceMap[activePeer.uid] : undefined;
  const activeOnline = isEffectivelyOnline(activePresence, nowMs);
  const activeTypingText = activeConv
    ? isPeerTyping(activeConv, profile.userId, nowMs)
      ? "typing…"
      : null
    : activeGroup
      ? groupTypingLabel(activeGroup, profile.userId, nowMs)
      : null;

  const totalUnread =
    conversations.reduce((acc, c) => acc + unreadCountFor(c, profile.userId), 0) +
    groups.reduce((acc, g) => acc + groupUnreadCountFor(g, profile.userId), 0);

  // In-chat search matches
  const searchMatches = useMemo(() => {
    const q = inChatQuery.trim().toLowerCase();
    if (!q) return [];
    return messages
      .filter((m) => !m.isDeleted && m.text && m.text.toLowerCase().includes(q))
      .map((m) => m.id);
  }, [inChatQuery, messages]);

  const searchMatchSet = useMemo(() => new Set(searchMatches), [searchMatches]);

  useEffect(() => {
    if (searchMatches.length === 0) {
      setSearchMatchIdx(0);
      return;
    }
    const clamped = Math.min(searchMatchIdx, searchMatches.length - 1);
    setSearchMatchIdx(clamped);
    const id = searchMatches[clamped];
    const node = msgDomRefs.current[id];
    if (node) node.scrollIntoView({ behavior: "smooth", block: "center" });
  }, [searchMatches, searchMatchIdx]);

  // Reset per-thread transient UI on thread switch
  useEffect(() => {
    setReplyTarget(null);
    setEditingMsg(null);
    setReactPickerMsgId(null);
    setInChatSearchOpen(false);
    setInChatQuery("");
    setSearchMatchIdx(0);
    setDraft("");
    lastTypingSentRef.current = 0;
    if (typingIdleTimerRef.current) {
      clearTimeout(typingIdleTimerRef.current);
      typingIdleTimerRef.current = null;
    }
  }, [activeThreadKind, activeThreadId]);

  // Auto-scroll on new messages when search isn't active
  useEffect(() => {
    if (inChatSearchOpen && inChatQuery.trim()) return;
    const el = scrollContainerRef.current;
    if (!el) return;
    el.scrollTo({
      top: el.scrollHeight,
      behavior: messages.length <= 1 ? "auto" : "smooth"
    });
  }, [messages.length, activeThreadId]);

  useEffect(() => {
    const closeMenu = () => {
      setContextMenu(null);
      setShowAttachMenu(false);
      setReactPickerMsgId(null);
    };
    window.addEventListener("click", closeMenu);
    return () => window.removeEventListener("click", closeMenu);
  }, []);

  useEffect(() => {
    return () => {
      recorderRef.current.cancel();
      if (typingIdleTimerRef.current) clearTimeout(typingIdleTimerRef.current);
    };
  }, []);

  const clearTypingNow = () => {
    if (typingIdleTimerRef.current) {
      clearTimeout(typingIdleTimerRef.current);
      typingIdleTimerRef.current = null;
    }
    if (lastTypingSentRef.current > 0) {
      lastTypingSentRef.current = 0;
      onSetTyping(false);
    }
  };

  const notifyTyping = (nextText: string) => {
    if (!hasActiveThread || editingMsg) return;
    if (!nextText.trim()) {
      clearTypingNow();
      return;
    }
    const now = Date.now();
    if (now - lastTypingSentRef.current > 2_500) {
      lastTypingSentRef.current = now;
      onSetTyping(true);
    }
    if (typingIdleTimerRef.current) clearTimeout(typingIdleTimerRef.current);
    typingIdleTimerRef.current = window.setTimeout(() => {
      lastTypingSentRef.current = 0;
      onSetTyping(false);
    }, 4_000);
  };

  const jumpToMessage = (messageId: string) => {
    const node = msgDomRefs.current[messageId];
    if (!node) {
      onNotify("Original message is not loaded in this view.");
      return;
    }
    node.scrollIntoView({ behavior: "smooth", block: "center" });
    setFlashMsgId(messageId);
    window.setTimeout(() => {
      setFlashMsgId((curr) => (curr === messageId ? null : curr));
    }, 1500);
  };

  const startReply = (msg: ChatMessage) => {
    if (msg.isDeleted) return;
    const fallbackName =
      msg.senderId === profile.userId
        ? profile.displayName
        : activeGroup?.members[msg.senderId]?.displayName ||
          activePeer?.displayName ||
          `@${msg.senderUsername}`;
    setEditingMsg(null);
    setReplyTarget(makeReplyTarget(msg, fallbackName));
    setReactPickerMsgId(null);
    setContextMenu(null);
    composerInputRef.current?.focus();
  };

  const startEdit = (msg: ChatMessage) => {
    if (msg.isDeleted || msg.senderId !== profile.userId || msg.type !== "TEXT") return;
    setReplyTarget(null);
    setEditingMsg(msg);
    setDraft(msg.text || "");
    setReactPickerMsgId(null);
    setContextMenu(null);
    clearTypingNow();
    window.setTimeout(() => composerInputRef.current?.focus(), 20);
  };

  const cancelReplyOrEdit = () => {
    if (editingMsg) setDraft("");
    setEditingMsg(null);
    setReplyTarget(null);
  };

  const handlePhotoFile = async (file: File) => {
    if (!hasActiveThread) return;
    setSendingMedia(true);
    try {
      const uploaded = await uploadChatPhoto(file);
      const caption = draft.trim() || undefined;
      const rep = replyTarget;
      await onSendImage({ ...uploaded, caption }, rep);
      if (caption) setDraft("");
      setReplyTarget(null);
      clearTypingNow();
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not upload photo.");
    } finally {
      setSendingMedia(false);
    }
  };

  const handleVideoFile = async (file: File) => {
    if (!hasActiveThread) return;
    setSendingMedia(true);
    onNotify("Uploading video (free HTTPS cloud)…");
    try {
      const uploaded = await uploadChatVideo(file);
      const caption = draft.trim() || undefined;
      const rep = replyTarget;
      await onSendVideo({ ...uploaded, caption }, rep);
      if (caption) setDraft("");
      setReplyTarget(null);
      clearTypingNow();
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not upload video.");
    } finally {
      setSendingMedia(false);
    }
  };

  const handleSendText = async () => {
    const text = draft.trim();
    if (!text || !hasActiveThread) return;
    setShowEmoji(false);

    if (editingMsg) {
      const targetId = editingMsg.id;
      const prevDraft = draft;
      setEditingMsg(null);
      setDraft("");
      try {
        await onEditMessage(targetId, text);
      } catch (err) {
        setDraft(prevDraft);
        onNotify(err instanceof Error ? err.message : "Failed to edit message.");
      }
      return;
    }

    const rep = replyTarget;
    setDraft("");
    setReplyTarget(null);
    clearTypingNow();
    try {
      await onSendText(text, rep);
    } catch (err) {
      setDraft(text);
      setReplyTarget(rep);
      onNotify(err instanceof Error ? err.message : "Failed to send message.");
    }
  };

  const startRecording = async () => {
    try {
      setVoicePreview(null);
      await recorderRef.current.start((elapsed, bars) => {
        setRecordElapsedMs(elapsed);
        setLiveBars(bars);
        if (elapsed >= 88_000) stopRecording();
      });
      setRecording(true);
      setShowEmoji(false);
      clearTypingNow();
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Microphone access denied.");
    }
  };

  const stopRecording = async () => {
    try {
      const note = await recorderRef.current.stop();
      setRecording(false);
      setVoicePreview(note);
    } catch (err) {
      setRecording(false);
      onNotify(err instanceof Error ? err.message : "Recording stopped.");
    }
  };

  const cancelVoice = () => {
    recorderRef.current.cancel();
    setRecording(false);
    setRecordElapsedMs(0);
    setLiveBars([]);
    setVoicePreview(null);
  };

  const sendVoice = async () => {
    if (!voicePreview || !hasActiveThread) return;
    setSendingMedia(true);
    try {
      const rep = replyTarget;
      await onSendVoice(voicePreview.base64, voicePreview.durationMs, voicePreview.waveform, rep);
      setVoicePreview(null);
      setReplyTarget(null);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not send voice note.");
    } finally {
      setSendingMedia(false);
    }
  };

  const safeImgSrc = (msg: ChatMessage): string | null => {
    if (msg.imageUrl && msg.imageUrl.startsWith("https://")) return msg.imageUrl;
    if (msg.imageBase64) {
      const mime = msg.imageMime || "image/jpeg";
      return msg.imageBase64.startsWith("data:")
        ? msg.imageBase64
        : `data:${mime};base64,${msg.imageBase64}`;
    }
    return null;
  };

  const senderAvatarFor = (msg: ChatMessage) => {
    if (activeGroup) {
      const m = activeGroup.members[msg.senderId];
      return {
        initials: m?.initials || msg.senderUsername.slice(0, 2).toUpperCase() || "KL",
        photoUrl: m?.photoUrl,
        name: msg.senderDisplayName || m?.displayName || `@${msg.senderUsername}`
      };
    }
    return {
      initials: activePeer?.initials || "KL",
      photoUrl: activePeer?.photoUrl,
      name: activePeer?.displayName || `@${msg.senderUsername}`
    };
  };

  // Build sorted sidebar thread items
  const visibleItems: ThreadListItem[] = useMemo(() => {
    const items: ThreadListItem[] = [];
    if (chatFilter === "ALL" || chatFilter === "ONLINE") {
      conversations.forEach((conv) => {
        const peer = peerOf(conv, profile.userId);
        if (chatFilter === "ONLINE" && !isEffectivelyOnline(presenceMap[peer.uid], nowMs)) return;
        items.push({ kind: "DM", id: conv.id, sortMs: timestampToMs(conv.lastMessageAt), conv });
      });
    }
    if (chatFilter === "ALL" || chatFilter === "GROUPS") {
      groups.forEach((group) => {
        items.push({ kind: "GROUP", id: group.id, sortMs: timestampToMs(group.lastMessageAt), group });
      });
    }
    items.sort((a, b) => b.sortMs - a.sortMs);
    return items;
  }, [chatFilter, conversations, groups, presenceMap, nowMs, profile.userId]);

  return (
    <div className="wyze-app-shell">
      {/* Left Vertical Icon Rail */}
      <nav className="nav-rail" aria-label="Primary navigation">
        <button
          type="button"
          className="nav-rail-avatar-btn"
          onClick={() =>
            onViewProfile({
              userId: profile.userId,
              username: profile.username,
              displayName: profile.displayName,
              avatarInitials: profile.avatarInitials,
              photoUrl: profile.photoUrl,
              email: profile.email,
              createdAt: profile.createdAt,
              isMe: true,
              canStartChat: false
            })
          }
          title={`${profile.displayName} (@${profile.username})`}
          aria-label="View my profile"
        >
          <Avatar
            initials={profile.avatarInitials}
            photoUrl={profile.photoUrl}
            size={42}
            showOnlineDot
            isOnline
          />
        </button>

        <div className="nav-rail-tabs">
          <button
            type="button"
            className={`nav-rail-btn ${sidebarTab === "CHATS" ? "active" : ""}`}
            onClick={() => setSidebarTab("CHATS")}
            title="Chats"
            aria-label="Chats"
          >
            <MessageCircle size={22} />
            {totalUnread > 0 && (
              <span
                style={{
                  position: "absolute",
                  top: 6,
                  right: 6,
                  minWidth: 18,
                  height: 18,
                  padding: "0 5px",
                  borderRadius: 999,
                  background: "#EF4444",
                  color: "#fff",
                  fontSize: 10.5,
                  fontWeight: 700,
                  display: "inline-flex",
                  alignItems: "center",
                  justifyContent: "center"
                }}
              >
                {totalUnread > 99 ? "99+" : totalUnread}
              </span>
            )}
          </button>
          <button
            type="button"
            className={`nav-rail-btn ${sidebarTab === "STORY" ? "active" : ""}`}
            onClick={() => setSidebarTab("STORY")}
            title="Story"
            aria-label="Story"
          >
            <BookOpen size={22} />
          </button>
          <button
            type="button"
            className="nav-rail-btn"
            onClick={onOpenSettings}
            title="Settings"
            aria-label="Settings"
          >
            <Settings size={22} />
          </button>
        </div>

        <button
          type="button"
          className="nav-rail-btn logout"
          onClick={onSignOut}
          title="Log Out"
          aria-label="Log Out"
        >
          <LogOut size={20} />
        </button>
      </nav>

      {/* Sidebar */}
      <aside className="sidebar">
        <div
          className="sidebar-header"
          style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 6 }}
        >
          <button
            type="button"
            onClick={() =>
              onViewProfile({
                userId: profile.userId,
                username: profile.username,
                displayName: profile.displayName,
                avatarInitials: profile.avatarInitials,
                photoUrl: profile.photoUrl,
                email: profile.email,
                createdAt: profile.createdAt,
                isMe: true,
                canStartChat: false
              })
            }
            title="Open my profile & friends"
            style={{
              display: "flex",
              alignItems: "center",
              gap: 10,
              flex: 1,
              minWidth: 0,
              background: "transparent",
              border: "none",
              padding: 0,
              cursor: "pointer",
              textAlign: "left",
              color: "inherit"
            }}
          >
            <Avatar
              initials={profile.avatarInitials}
              photoUrl={profile.photoUrl}
              size={38}
              showOnlineDot
              isOnline
            />
            <div style={{ minWidth: 0, flex: 1 }}>
              <h1 className="brand-title">{profile.displayName || `@${profile.username}`}</h1>
              <div className="brand-handle">@{profile.username}</div>
            </div>
          </button>
          <button
            type="button"
            className="icon-btn"
            onClick={onOpenCreateGroup}
            title="New Group"
            aria-label="New Group"
            style={{ width: 34, height: 34 }}
          >
            <Users size={17} />
          </button>
          <button
            type="button"
            className="icon-btn"
            onClick={() => {
              const next = !showSearchBar;
              setShowSearchBar(next);
              if (next) window.setTimeout(() => searchInputRef.current?.focus(), 40);
            }}
            title={showSearchBar ? "Close search" : "Search @username (Ctrl+K)"}
            aria-label={showSearchBar ? "Close search" : "Search @username"}
            style={{ width: 34, height: 34 }}
          >
            {showSearchBar ? <X size={18} color="#EF4444" /> : <Search size={18} />}
          </button>
        </div>

        {(showSearchBar || searchText || lookupBusy || lookupResult || lookupError) && (
          <form
            className="search-box"
            onSubmit={(e) => {
              e.preventDefault();
              onLookup(searchText);
            }}
          >
            <Search size={16} color="#A1A1AA" />
            <input
              ref={searchInputRef}
              value={searchText}
              onChange={(e) => {
                const v = e.target.value.replace(/\s+/g, "").slice(0, 25);
                setSearchText(v);
                if (!v) onClearLookup();
              }}
              placeholder="Search @username (Ctrl+K)"
            />
            {searchText && (
              <button
                type="button"
                className="icon-btn"
                style={{ width: 28, height: 28 }}
                onClick={() => {
                  setSearchText("");
                  onClearLookup();
                }}
                aria-label="Clear search"
              >
                <X size={15} />
              </button>
            )}
          </form>
        )}

        {(lookupBusy || lookupResult || lookupError) && (
          <div
            className="glass-panel"
            style={{ marginTop: 10, padding: 12, borderRadius: 14, fontSize: 13 }}
          >
            {lookupBusy && <div style={{ color: "#A1A1AA" }}>Looking up @username…</div>}
            {lookupError && <div style={{ color: "#FCA5A5" }}>{lookupError}</div>}
            {lookupResult && (
              <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
                <button
                  type="button"
                  style={{
                    display: "flex",
                    alignItems: "center",
                    gap: 10,
                    flex: 1,
                    minWidth: 0,
                    background: "transparent",
                    border: "none",
                    color: "inherit",
                    textAlign: "left",
                    cursor: "pointer",
                    padding: 0
                  }}
                  onClick={() =>
                    onViewProfile({
                      userId: lookupResult.userId,
                      username: lookupResult.username,
                      displayName: lookupResult.displayName,
                      avatarInitials: lookupResult.avatarInitials,
                      photoUrl: lookupResult.photoUrl,
                      createdAt: lookupResult.createdAt,
                      isMe: lookupResult.userId === profile.userId,
                      canStartChat: lookupResult.userId !== profile.userId
                    })
                  }
                  title="View profile"
                >
                  <Avatar
                    initials={lookupResult.avatarInitials}
                    photoUrl={lookupResult.photoUrl}
                    size={40}
                  />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div
                      style={{
                        fontWeight: 600,
                        whiteSpace: "nowrap",
                        overflow: "hidden",
                        textOverflow: "ellipsis"
                      }}
                    >
                      {lookupResult.displayName}
                    </div>
                    <div style={{ fontSize: 12, color: "#FCA5A5" }}>@{lookupResult.username}</div>
                  </div>
                </button>
                {lookupResult.userId === profile.userId ? (
                  <span style={{ fontSize: 12, color: "#A1A1AA" }}>You</span>
                ) : (
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{ height: 34, padding: "0 12px" }}
                    onClick={() => {
                      onStartChat(lookupResult);
                      setSearchText("");
                      onClearLookup();
                    }}
                  >
                    Chat
                  </button>
                )}
              </div>
            )}
          </div>
        )}

        {sidebarTab === "STORY" ? (
          <div className="conv-list" style={{ marginTop: 12 }}>
            <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", padding: "0 4px 6px" }}>
              <div>
                <div style={{ fontSize: 16, fontWeight: 700, color: "#F4F4F5" }}>Story</div>
                <div style={{ fontSize: 11.5, color: "#A1A1AA" }}>24-hour mutual friends</div>
              </div>
              <button
                type="button"
                className="btn btn-primary"
                style={{ height: 36, padding: "0 14px", borderRadius: 999 }}
                onClick={onAddStory}
              >
                <Plus size={16} />
                Add
              </button>
            </div>
            <StoriesStrip
              me={profile}
              storyGroups={storyGroups}
              onAddStory={onAddStory}
              onOpenGroup={onOpenStoryGroup}
            />
            {storyGroups.length === 0 ? (
              <div style={{ padding: "36px 16px", textAlign: "center", color: "#A1A1AA", fontSize: 13 }}>
                <Sparkles size={30} color="#FCA5A5" style={{ opacity: 0.75, marginBottom: 8 }} />
                <div style={{ fontWeight: 600, color: "#F4F4F5" }}>No active stories</div>
                <div style={{ marginTop: 4 }}>Click Add to share a text, photo, or video for 24 hours.</div>
              </div>
            ) : (
              storyGroups.map((group) => (
                <button
                  key={group.authorId}
                  type="button"
                  className="conv-item"
                  onClick={() => onOpenStoryGroup(group)}
                >
                  <div className={`story-ring-outer ${group.hasUnviewed ? "unviewed" : "viewed"}`}>
                    <Avatar
                      initials={group.authorInitials}
                      photoUrl={group.authorPhotoUrl}
                      size={40}
                      accent={group.hasUnviewed}
                    />
                  </div>
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div
                      style={{
                        fontWeight: 600,
                        fontSize: 14,
                        color: "#F4F4F5",
                        overflow: "hidden",
                        textOverflow: "ellipsis",
                        whiteSpace: "nowrap"
                      }}
                    >
                      {group.authorId === profile.userId ? "My Story" : group.authorDisplayName}
                    </div>
                    <div style={{ fontSize: 12, color: group.hasUnviewed ? "#FCA5A5" : "#A1A1AA" }}>
                      {group.stories.length} active ·{" "}
                      {formatTime(group.stories[group.stories.length - 1]?.createdAt)}
                    </div>
                  </div>
                </button>
              ))
            )}
          </div>
        ) : (
          <>
            <div className="filter-pill-row">
              <button
                type="button"
                className={`filter-pill-btn ${chatFilter === "ALL" ? "active" : ""}`}
                onClick={() => setChatFilter("ALL")}
              >
                All
              </button>
              <button
                type="button"
                className={`filter-pill-btn ${chatFilter === "ONLINE" ? "active" : ""}`}
                onClick={() => setChatFilter("ONLINE")}
              >
                <span className="online-pill-dot" />
                Online
              </button>
              <button
                type="button"
                className={`filter-pill-btn ${chatFilter === "GROUPS" ? "active" : ""}`}
                onClick={() => setChatFilter("GROUPS")}
              >
                <Users size={13} />
                Groups
              </button>
            </div>

            <div className="conv-list">
              {visibleItems.length === 0 ? (
                <div style={{ padding: "36px 16px", textAlign: "center", color: "#A1A1AA", fontSize: 13 }}>
                  {chatFilter === "GROUPS" ? (
                    <>
                      <Users size={32} color="#FCA5A5" style={{ opacity: 0.7, marginBottom: 8 }} />
                      <div style={{ fontWeight: 600, color: "#F4F4F5" }}>No groups yet</div>
                      <button
                        type="button"
                        className="btn btn-primary"
                        style={{ marginTop: 12, height: 34 }}
                        onClick={onOpenCreateGroup}
                      >
                        <Plus size={14} /> New Group
                      </button>
                    </>
                  ) : (
                    <>
                      <MessageCircle size={32} color="#FCA5A5" style={{ opacity: 0.7, marginBottom: 8 }} />
                      <div style={{ fontWeight: 600, color: "#F4F4F5" }}>
                        {chatFilter === "ONLINE" ? "No one online right now" : "No chats yet"}
                      </div>
                      <div style={{ marginTop: 4 }}>
                        {chatFilter === "ONLINE"
                          ? "Switch to All to see all conversations."
                          : "Search a friend's exact @username above to begin."}
                      </div>
                    </>
                  )}
                </div>
              ) : (
                visibleItems.map((item) => {
                  if (item.kind === "GROUP") {
                    const g = item.group;
                    const isActive = activeThreadKind === "GROUP" && activeThreadId === g.id;
                    const unread = groupUnreadCountFor(g, profile.userId);
                    const typing = groupTypingLabel(g, profile.userId, nowMs);
                    const prefix =
                      g.lastMessageType !== "NONE" && g.lastMessageSenderId
                        ? g.lastMessageSenderId === profile.userId
                          ? "You: "
                          : `${(g.lastMessageSenderName || "").split(/\s+/)[0] || "Member"}: `
                        : "";
                    return (
                      <button
                        key={`grp_${g.id}`}
                        type="button"
                        className={`conv-item ${isActive ? "active" : ""}`}
                        onClick={() => onSelectGroup(g.id)}
                      >
                        <Avatar
                          initials={g.initials}
                          photoUrl={g.photoUrl}
                          size={44}
                          accent={isActive || unread > 0}
                        />
                        <div style={{ flex: 1, minWidth: 0 }}>
                          <div style={{ display: "flex", justifyContent: "space-between", gap: 8 }}>
                            <span
                              style={{
                                fontWeight: 600,
                                fontSize: 14,
                                color: "#F4F4F5",
                                display: "inline-flex",
                                alignItems: "center",
                                gap: 5,
                                overflow: "hidden",
                                textOverflow: "ellipsis",
                                whiteSpace: "nowrap"
                              }}
                            >
                              <Users size={12} color="#FCA5A5" style={{ flexShrink: 0 }} />
                              {g.name}
                            </span>
                            <span
                              style={{
                                fontSize: 11,
                                color: unread > 0 ? "#FCA5A5" : "#71717A",
                                flexShrink: 0
                              }}
                            >
                              {formatTime(g.lastMessageAt)}
                            </span>
                          </div>
                          <div
                            style={{
                              display: "flex",
                              alignItems: "center",
                              justifyContent: "space-between",
                              gap: 6,
                              marginTop: 2
                            }}
                          >
                            <div
                              className={typing ? "typing-label" : ""}
                              style={{
                                display: "flex",
                                alignItems: "center",
                                gap: 4,
                                fontSize: 12.5,
                                color: unread > 0 ? "#F4F4F5" : "#A1A1AA",
                                fontWeight: unread > 0 ? 500 : 400,
                                overflow: "hidden",
                                textOverflow: "ellipsis",
                                whiteSpace: "nowrap",
                                flex: 1,
                                minWidth: 0
                              }}
                            >
                              {!typing && g.lastMessageType === "VOICE" && <Mic size={12} color="#FCA5A5" />}
                              {!typing && g.lastMessageType === "IMAGE" && <ImageIcon size={12} color="#FCA5A5" />}
                              {!typing && g.lastMessageType === "VIDEO" && <Video size={12} color="#FCA5A5" />}
                              <span style={{ overflow: "hidden", textOverflow: "ellipsis" }}>
                                {typing || `${prefix}${g.lastMessagePreview}`}
                              </span>
                            </div>
                            {unread > 0 && (
                              <span
                                style={{
                                  minWidth: 20,
                                  height: 20,
                                  padding: "0 6px",
                                  borderRadius: 999,
                                  background: "#EF4444",
                                  color: "#fff",
                                  fontSize: 11,
                                  fontWeight: 700,
                                  flexShrink: 0,
                                  display: "inline-flex",
                                  alignItems: "center",
                                  justifyContent: "center"
                                }}
                              >
                                {unread > 99 ? "99+" : unread}
                              </span>
                            )}
                          </div>
                          <div style={{ fontSize: 11, marginTop: 2, color: "#71717A" }}>
                            {g.memberUids.length} members
                          </div>
                        </div>
                      </button>
                    );
                  }

                  const conv = item.conv;
                  const peer = peerOf(conv, profile.userId);
                  const presence = presenceMap[peer.uid];
                  const online = isEffectivelyOnline(presence, nowMs);
                  const typing = isPeerTyping(conv, profile.userId, nowMs);
                  const status = presence ? formatPresenceLabel(presence, nowMs) : `@${peer.username}`;
                  const isActive = activeThreadKind === "DM" && activeThreadId === conv.id;
                  const unread = unreadCountFor(conv, profile.userId);
                  const prefix =
                    conv.lastMessageSenderId === profile.userId && conv.lastMessageType !== "NONE"
                      ? "You: "
                      : "";

                  return (
                    <button
                      key={`dm_${conv.id}`}
                      type="button"
                      className={`conv-item ${isActive ? "active" : ""}`}
                      onClick={() => onSelectConversation(conv.id)}
                    >
                      <Avatar
                        initials={peer.initials}
                        photoUrl={peer.photoUrl}
                        size={44}
                        accent={isActive || unread > 0}
                        showOnlineDot
                        isOnline={online}
                      />
                      <div style={{ flex: 1, minWidth: 0 }}>
                        <div style={{ display: "flex", justifyContent: "space-between", gap: 8 }}>
                          <span
                            style={{
                              fontWeight: 600,
                              fontSize: 14,
                              color: "#F4F4F5",
                              overflow: "hidden",
                              textOverflow: "ellipsis",
                              whiteSpace: "nowrap"
                            }}
                          >
                            {peer.displayName}
                          </span>
                          <span
                            style={{
                              fontSize: 11,
                              color: unread > 0 ? "#FCA5A5" : "#71717A",
                              flexShrink: 0
                            }}
                          >
                            {formatTime(conv.lastMessageAt)}
                          </span>
                        </div>
                        <div
                          style={{
                            display: "flex",
                            alignItems: "center",
                            justifyContent: "space-between",
                            gap: 6,
                            marginTop: 2
                          }}
                        >
                          <div
                            className={typing ? "typing-label" : ""}
                            style={{
                              display: "flex",
                              alignItems: "center",
                              gap: 4,
                              fontSize: 12.5,
                              color: unread > 0 ? "#F4F4F5" : "#A1A1AA",
                              fontWeight: unread > 0 ? 500 : 400,
                              overflow: "hidden",
                              textOverflow: "ellipsis",
                              whiteSpace: "nowrap",
                              flex: 1,
                              minWidth: 0
                            }}
                          >
                            {!typing && conv.lastMessageType === "VOICE" && <Mic size={12} color="#FCA5A5" />}
                            {!typing && conv.lastMessageType === "IMAGE" && <ImageIcon size={12} color="#FCA5A5" />}
                            {!typing && conv.lastMessageType === "VIDEO" && <Video size={12} color="#FCA5A5" />}
                            <span style={{ overflow: "hidden", textOverflow: "ellipsis" }}>
                              {typing ? "typing…" : `${prefix}${conv.lastMessagePreview}`}
                            </span>
                          </div>
                          {unread > 0 && (
                            <span
                              style={{
                                minWidth: 20,
                                height: 20,
                                padding: "0 6px",
                                borderRadius: 999,
                                background: "#EF4444",
                                color: "#fff",
                                fontSize: 11,
                                fontWeight: 700,
                                flexShrink: 0,
                                display: "inline-flex",
                                alignItems: "center",
                                justifyContent: "center"
                              }}
                            >
                              {unread > 99 ? "99+" : unread}
                            </span>
                          )}
                        </div>
                        <div
                          style={{
                            fontSize: 11,
                            marginTop: 2,
                            color: online ? "#22C55E" : "#71717A",
                            overflow: "hidden",
                            textOverflow: "ellipsis",
                            whiteSpace: "nowrap"
                          }}
                        >
                          {status}
                        </div>
                      </div>
                    </button>
                  );
                })
              )}
            </div>
          </>
        )}
      </aside>

      {/* Right Pane: Active DM or Group Conversation */}
      <main
        className="chat-pane"
        onDragOver={(e) => {
          if (!hasActiveThread) return;
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={(e) => {
          if (e.currentTarget === e.target) setDragging(false);
        }}
        onDrop={(e) => {
          e.preventDefault();
          setDragging(false);
          const file = e.dataTransfer.files?.[0];
          if (file && file.type.startsWith("image/")) handlePhotoFile(file);
          else if (file && file.type.startsWith("video/")) handleVideoFile(file);
        }}
      >
        {!hasActiveThread ? (
          <div
            style={{
              flex: 1,
              display: "flex",
              flexDirection: "column",
              alignItems: "center",
              justifyContent: "center",
              padding: 32,
              textAlign: "center",
              gap: 10
            }}
          >
            <img
              src="./assets/klyro_icon.png"
              alt="KLYRO"
              style={{
                width: 72,
                height: 72,
                borderRadius: 20,
                padding: 8,
                background: "#FFFFFF",
                objectFit: "contain",
                boxShadow: "0 8px 28px rgba(56,189,248,0.22)"
              }}
            />
            <h2 style={{ margin: "6px 0 0", fontSize: 21 }}>Select a conversation</h2>
            <p style={{ margin: 0, fontSize: 13.5, color: "#A1A1AA" }}>
              Pick a chat or group, or press <strong>Ctrl+K</strong> to find an @username.
            </p>
          </div>
        ) : (
          <>
            <header className="chat-header">
              {activeConv && activePeer ? (
                <button
                  type="button"
                  className="header-profile-btn"
                  onClick={() =>
                    onViewProfile({
                      userId: activePeer.uid,
                      username: activePeer.username,
                      displayName: activePeer.displayName,
                      avatarInitials: activePeer.initials,
                      photoUrl: activePeer.photoUrl,
                      isMe: false,
                      canStartChat: false
                    })
                  }
                  title="View profile"
                >
                  <Avatar
                    initials={activePeer.initials}
                    photoUrl={activePeer.photoUrl}
                    size={42}
                    showOnlineDot
                    isOnline={activeOnline}
                  />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ fontWeight: 700, fontSize: 15.5 }}>{activePeer.displayName}</div>
                    <div
                      className={activeTypingText ? "typing-label" : ""}
                      style={{
                        fontSize: 12.5,
                        color: activeOnline ? "#22C55E" : "#FCA5A5"
                      }}
                    >
                      {activeTypingText ||
                        (activePresence ? formatPresenceLabel(activePresence, nowMs) : `@${activePeer.username}`)}
                    </div>
                  </div>
                </button>
              ) : activeGroup ? (
                <button
                  type="button"
                  className="header-profile-btn"
                  onClick={onOpenGroupInfo}
                  title="Group info & members"
                >
                  <Avatar initials={activeGroup.initials} photoUrl={activeGroup.photoUrl} size={42} />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ fontWeight: 700, fontSize: 15.5 }}>{activeGroup.name}</div>
                    <div
                      className={activeTypingText ? "typing-label" : ""}
                      style={{ fontSize: 12.5, color: "#A1A1AA" }}
                    >
                      {activeTypingText || `${activeGroup.memberUids.length} members`}
                    </div>
                  </div>
                </button>
              ) : null}

              {activeConv && (
                <button
                  type="button"
                  className="icon-btn call-btn"
                  disabled={callActive}
                  onClick={() => onStartVoiceCall(activeConv)}
                  title="Start voice call (audio only)"
                  aria-label="Start voice call"
                >
                  <Phone size={18} />
                </button>
              )}
              {activeGroup && (
                <button
                  type="button"
                  className="icon-btn"
                  onClick={onOpenGroupInfo}
                  title="Group Info"
                  aria-label="Group Info"
                >
                  <Info size={19} />
                </button>
              )}
              <button
                type="button"
                className="icon-btn"
                onClick={() => {
                  const next = !inChatSearchOpen;
                  setInChatSearchOpen(next);
                  if (next) window.setTimeout(() => inChatSearchInputRef.current?.focus(), 40);
                  else {
                    setInChatQuery("");
                    setSearchMatchIdx(0);
                  }
                }}
                title="Search messages in this chat"
                aria-label="Search messages in this chat"
              >
                <Search size={19} color={inChatSearchOpen ? "#EF4444" : undefined} />
              </button>
              {sendingMedia && (
                <span style={{ fontSize: 12, color: "#FCA5A5" }}>Uploading media…</span>
              )}
            </header>

            {inChatSearchOpen && (
              <div className="in-chat-search-bar">
                <Search size={15} color="#A1A1AA" />
                <input
                  ref={inChatSearchInputRef}
                  value={inChatQuery}
                  onChange={(e) => {
                    setInChatQuery(e.target.value);
                    setSearchMatchIdx(0);
                  }}
                  placeholder="Search messages in this chat…"
                  onKeyDown={(e) => {
                    if (e.key === "Escape") {
                      setInChatSearchOpen(false);
                      setInChatQuery("");
                    } else if (e.key === "Enter" && searchMatches.length > 0) {
                      setSearchMatchIdx((i) => (i + 1) % searchMatches.length);
                    }
                  }}
                />
                {inChatQuery.trim() && (
                  <span className="search-match-count">
                    {searchMatches.length === 0
                      ? "0 matches"
                      : `${searchMatchIdx + 1} / ${searchMatches.length}`}
                  </span>
                )}
                <button
                  type="button"
                  className="icon-btn"
                  disabled={searchMatches.length === 0}
                  style={{ width: 30, height: 30 }}
                  onClick={() =>
                    setSearchMatchIdx((i) => (i - 1 + searchMatches.length) % searchMatches.length)
                  }
                  aria-label="Previous match"
                >
                  <ChevronUp size={16} />
                </button>
                <button
                  type="button"
                  className="icon-btn"
                  disabled={searchMatches.length === 0}
                  style={{ width: 30, height: 30 }}
                  onClick={() => setSearchMatchIdx((i) => (i + 1) % searchMatches.length)}
                  aria-label="Next match"
                >
                  <ChevronDown size={16} />
                </button>
                <button
                  type="button"
                  className="icon-btn"
                  style={{ width: 30, height: 30 }}
                  onClick={() => {
                    setInChatSearchOpen(false);
                    setInChatQuery("");
                  }}
                  aria-label="Close message search"
                >
                  <X size={16} />
                </button>
              </div>
            )}

            <div ref={scrollContainerRef} className="messages-scroll">
              {messages.length === 0 ? (
                <div
                  style={{
                    margin: "auto",
                    textAlign: "center",
                    color: "#A1A1AA",
                    fontSize: 13.5
                  }}
                >
                  <Avatar
                    initials={activeGroup?.initials || activePeer?.initials || "KL"}
                    photoUrl={activeGroup?.photoUrl || activePeer?.photoUrl}
                    size={62}
                  />
                  <div style={{ marginTop: 10, fontWeight: 600, color: "#F4F4F5", fontSize: 16 }}>
                    {activeGroup
                      ? `Welcome to ${activeGroup.name}`
                      : `Say hello to ${activePeer?.displayName}`}
                  </div>
                  <div style={{ marginTop: 4 }}>
                    Send a message, drag &amp; drop a photo, or record a voice note.
                  </div>
                </div>
              ) : (
                messages.map((msg) => {
                  const isMine = msg.senderId === profile.userId;
                  const readByPeer = msg.readBy.some((id) => id !== profile.userId);
                  const isDeleted = Boolean(msg.isDeleted);
                  const photoSrc = !isDeleted && msg.type === "IMAGE" ? safeImgSrc(msg) : null;
                  const videoSrc =
                    !isDeleted && msg.type === "VIDEO" && msg.videoUrl?.startsWith("https://")
                      ? msg.videoUrl
                      : null;
                  const emojiOnlyList =
                    !isDeleted && msg.type === "TEXT" && !msg.replyToId
                      ? extractEmojiOnlyList(msg.text)
                      : null;
                  const senderMeta = senderAvatarFor(msg);
                  const reactionGroups = groupReactions(msg.reactions);
                  const myReaction = msg.reactions?.[profile.userId];
                  const isSearchHit = searchMatchSet.has(msg.id);
                  const isFlashing = flashMsgId === msg.id;

                  const hoverBar = !isDeleted ? (
                    <div
                      className="msg-hover-actions"
                      onClick={(e) => e.stopPropagation()}
                    >
                      <button
                        type="button"
                        title="React"
                        onClick={() =>
                          setReactPickerMsgId((curr) => (curr === msg.id ? null : msg.id))
                        }
                      >
                        <Smile size={15} />
                      </button>
                      <button
                        type="button"
                        title="Reply"
                        onClick={() => startReply(msg)}
                      >
                        <Reply size={15} />
                      </button>
                      {isMine && msg.type === "TEXT" && (
                        <button
                          type="button"
                          title="Edit"
                          onClick={() => startEdit(msg)}
                        >
                          <Pencil size={14} />
                        </button>
                      )}
                      {isMine && (
                        <button
                          type="button"
                          className="danger"
                          title="Delete"
                          onClick={() => setDeleteConfirmMsg(msg)}
                        >
                          <Trash2 size={14} />
                        </button>
                      )}
                    </div>
                  ) : null;

                  return (
                    <div
                      key={msg.id}
                      ref={(el) => {
                        msgDomRefs.current[msg.id] = el;
                      }}
                      className={`msg-row ${isMine ? "mine" : "peer"}`}
                    >
                      {!isMine && (
                        <Avatar
                          initials={senderMeta.initials}
                          photoUrl={senderMeta.photoUrl}
                          size={26}
                          accent={false}
                        />
                      )}
                      {isMine && hoverBar}

                      <div className={`msg-block ${isMine ? "mine" : "peer"}`}>
                        {reactPickerMsgId === msg.id && (
                          <div
                            className="reaction-picker-popover"
                            style={{ marginBottom: 4 }}
                            onClick={(e) => e.stopPropagation()}
                          >
                            {QUICK_REACTIONS.map((emoji) => (
                              <button
                                key={emoji}
                                type="button"
                                className={myReaction === emoji ? "selected" : ""}
                                onClick={() => {
                                  setReactPickerMsgId(null);
                                  onToggleReaction(msg, emoji);
                                }}
                              >
                                {emoji}
                              </button>
                            ))}
                          </div>
                        )}

                        {emojiOnlyList ? (
                          <div
                            onContextMenu={(e) => {
                              e.preventDefault();
                              setContextMenu({ x: e.clientX, y: e.clientY, msg, isMine });
                            }}
                          >
                            {activeGroup && !isMine && (
                              <span className="msg-sender-label">{senderMeta.name}</span>
                            )}
                            <AnimatedEmojiRow
                              emojis={emojiOnlyList}
                              performanceMode={visualMode === "PERFORMANCE"}
                            />
                            <div className="emoji-only-meta">
                              {msg.editedAt && <span className="msg-edited-label">edited</span>}
                              <span>{formatTime(msg.createdAt)}</span>
                              {isMine &&
                                (readByPeer ? (
                                  <CheckCheck size={14} color="#38BDF8" strokeWidth={2.5} />
                                ) : (
                                  <Check size={14} color="rgba(255,255,255,0.65)" />
                                ))}
                            </div>
                          </div>
                        ) : (
                          <div
                            className={`msg-bubble ${isMine ? "mine" : "peer"} ${
                              isDeleted ? "deleted" : ""
                            } ${
                              !isDeleted &&
                              !msg.replyToId &&
                              !(activeGroup && !isMine) &&
                              msg.type === "TEXT" &&
                              msg.text &&
                              msg.text.length < 180
                                ? "inline-text"
                                : ""
                            } ${isSearchHit ? "search-hit" : ""} ${isFlashing ? "flash-target" : ""}`}
                            onContextMenu={(e) => {
                              if (isDeleted) return;
                              e.preventDefault();
                              setContextMenu({ x: e.clientX, y: e.clientY, msg, isMine });
                            }}
                          >
                            {activeGroup && !isMine && !isDeleted && (
                              <span className="msg-sender-label">{senderMeta.name}</span>
                            )}

                            {!isDeleted && msg.replyToId && (
                              <button
                                type="button"
                                className="msg-reply-quote"
                                onClick={() => jumpToMessage(msg.replyToId!)}
                              >
                                <span className="msg-reply-quote-author">
                                  {msg.replyToSenderName || "Reply"}
                                </span>
                                <span className="msg-reply-quote-text">
                                  {msg.replyToPreview || "Message"}
                                </span>
                              </button>
                            )}

                            {!isDeleted && msg.type === "IMAGE" && photoSrc && (
                              <img
                                src={photoSrc}
                                alt="Shared photo"
                                className="msg-photo"
                                onClick={() => setLightboxSrc(photoSrc)}
                              />
                            )}
                            {!isDeleted && msg.type === "VIDEO" && videoSrc && (
                              <video
                                src={videoSrc}
                                controls
                                preload="metadata"
                                playsInline
                                className="msg-video"
                              />
                            )}
                            {!isDeleted && msg.type === "VOICE" && msg.audioBase64 && (
                              <VoicePlayer
                                audioBase64={msg.audioBase64}
                                durationMs={msg.audioDurationMs || 0}
                                waveform={msg.waveform || []}
                                isMine={isMine}
                              />
                            )}
                            {isDeleted ? (
                              <span>This message was deleted</span>
                            ) : (
                              msg.text && <span>{msg.text}</span>
                            )}

                            <span className="msg-meta">
                              {!isDeleted && msg.editedAt && (
                                <span className="msg-edited-label">edited</span>
                              )}
                              <span>{formatTime(msg.createdAt)}</span>
                              {!isDeleted &&
                                isMine &&
                                (readByPeer ? (
                                  <CheckCheck size={14} color="#38BDF8" strokeWidth={2.5} />
                                ) : (
                                  <Check size={14} color="rgba(255,255,255,0.72)" />
                                ))}
                            </span>
                          </div>
                        )}

                        {!isDeleted && reactionGroups.length > 0 && (
                          <div className="msg-reactions-row">
                            {reactionGroups.map((r) => {
                              const iReacted = r.uids.includes(profile.userId);
                              return (
                                <button
                                  key={r.emoji}
                                  type="button"
                                  className={`msg-reaction-pill ${iReacted ? "mine" : ""}`}
                                  onClick={() => onToggleReaction(msg, r.emoji)}
                                  title={iReacted ? "Click to remove your reaction" : "React"}
                                >
                                  <span>{r.emoji}</span>
                                  {r.uids.length > 1 && (
                                    <span className="msg-reaction-count">{r.uids.length}</span>
                                  )}
                                </button>
                              );
                            })}
                          </div>
                        )}
                      </div>

                      {!isMine && hoverBar}
                    </div>
                  );
                })
              )}
            </div>

            {showEmoji && !recording && !voicePreview && (
              <div className="emoji-drawer">
                {QUICK_EMOJIS.map((emoji) => (
                  <button
                    key={emoji}
                    type="button"
                    className="emoji-btn"
                    onClick={() => {
                      const next = draft.length + emoji.length <= 2000 ? draft + emoji : draft;
                      setDraft(next);
                      notifyTyping(next);
                    }}
                  >
                    {emoji}
                  </button>
                ))}
              </div>
            )}

            {(replyTarget || editingMsg) && (
              <div className="composer-context-banner">
                <div className={`composer-context-accent ${editingMsg ? "edit" : ""}`} />
                <div className="composer-context-body">
                  <div className={`composer-context-title ${editingMsg ? "edit" : ""}`}>
                    {editingMsg
                      ? "Editing message"
                      : `Replying to ${replyTarget?.senderName || "message"}`}
                  </div>
                  <div className="composer-context-preview">
                    {editingMsg ? editingMsg.text : replyTarget?.preview}
                  </div>
                </div>
                <button
                  type="button"
                  className="icon-btn"
                  style={{ width: 32, height: 32 }}
                  onClick={cancelReplyOrEdit}
                  aria-label="Cancel"
                >
                  <X size={16} />
                </button>
              </div>
            )}

            <input
              ref={fileInputRef}
              type="file"
              accept="image/*"
              hidden
              onChange={(e) => {
                const f = e.target.files?.[0];
                e.target.value = "";
                if (f) handlePhotoFile(f);
              }}
            />
            <input
              ref={videoInputRef}
              type="file"
              accept="video/mp4,video/webm,video/quicktime,video/*"
              hidden
              onChange={(e) => {
                const f = e.target.files?.[0];
                e.target.value = "";
                if (f) handleVideoFile(f);
              }}
            />

            <footer className="composer">
              {recording ? (
                <div
                  className="glass-panel"
                  style={{
                    flex: 1,
                    display: "flex",
                    alignItems: "center",
                    gap: 10,
                    padding: "6px 12px",
                    borderRadius: 20
                  }}
                >
                  <button type="button" className="icon-btn" onClick={cancelVoice} aria-label="Cancel">
                    <Trash2 size={18} color="#FCA5A5" />
                  </button>
                  <span
                    style={{
                      width: 10,
                      height: 10,
                      borderRadius: "50%",
                      background: "#EF4444"
                    }}
                  />
                  <span style={{ fontSize: 13, fontWeight: 600 }}>
                    {formatDuration(recordElapsedMs)}
                  </span>
                  <div style={{ flex: 1, display: "flex", alignItems: "center", gap: 2, height: 24 }}>
                    {(liveBars.length > 0 ? liveBars : Array.from({ length: 24 }, () => 0.16)).map(
                      (amp, i) => (
                        <span
                          key={i}
                          style={{
                            flex: 1,
                            height: `${Math.round(Math.max(15, amp * 100))}%`,
                            background: "#EF4444",
                            borderRadius: 99
                          }}
                        />
                      )
                    )}
                  </div>
                  <button
                    type="button"
                    className="icon-btn primary"
                    onClick={stopRecording}
                    aria-label="Stop recording"
                  >
                    <Square size={16} />
                  </button>
                </div>
              ) : voicePreview ? (
                <div
                  className="glass-panel"
                  style={{
                    flex: 1,
                    display: "flex",
                    alignItems: "center",
                    gap: 10,
                    padding: "6px 12px",
                    borderRadius: 20
                  }}
                >
                  <button type="button" className="icon-btn" onClick={cancelVoice} aria-label="Discard">
                    <Trash2 size={18} color="#FCA5A5" />
                  </button>
                  <div style={{ flex: 1 }}>
                    <VoicePlayer
                      audioBase64={voicePreview.base64}
                      durationMs={voicePreview.durationMs}
                      waveform={voicePreview.waveform}
                      isMine={false}
                    />
                  </div>
                  <button
                    type="button"
                    className="icon-btn primary"
                    disabled={sendingMedia}
                    onClick={sendVoice}
                    aria-label="Send voice note"
                  >
                    <Send size={17} />
                  </button>
                </div>
              ) : (
                <>
                  <div className="composer-pill">
                    <button
                      type="button"
                      className="icon-btn"
                      onClick={() => setShowEmoji((v) => !v)}
                      aria-label="Emoji picker"
                      style={{ width: 38, height: 38, borderRadius: "50%" }}
                    >
                      <Smile size={20} color={showEmoji ? "#EF4444" : undefined} />
                    </button>
                    <textarea
                      ref={composerInputRef}
                      className="composer-input"
                      rows={1}
                      value={draft}
                      maxLength={2000}
                      placeholder={editingMsg ? "Edit your message…" : "Type a message…"}
                      onChange={(e) => {
                        setDraft(e.target.value);
                        notifyTyping(e.target.value);
                      }}
                      onBlur={clearTypingNow}
                      onKeyDown={(e) => {
                        if (e.key === "Escape") {
                          cancelReplyOrEdit();
                        } else if (e.key === "Enter" && !e.shiftKey) {
                          e.preventDefault();
                          handleSendText();
                        }
                      }}
                    />
                    {!editingMsg && (
                      <div style={{ position: "relative" }} onClick={(e) => e.stopPropagation()}>
                        <button
                          type="button"
                          className="icon-btn"
                          disabled={sendingMedia}
                          onClick={() => {
                            setShowEmoji(false);
                            setShowAttachMenu((v) => !v);
                          }}
                          title="Attach photo or video"
                          aria-label="Attach photo or video"
                          style={{ width: 38, height: 38, borderRadius: "50%" }}
                        >
                          <Paperclip size={19} color={showAttachMenu ? "#EF4444" : undefined} />
                        </button>
                        {showAttachMenu && (
                          <div
                            className="context-menu"
                            style={{
                              position: "absolute",
                              bottom: 48,
                              right: 0,
                              minWidth: 185,
                              zIndex: 45
                            }}
                          >
                            <button
                              type="button"
                              onClick={() => {
                                setShowAttachMenu(false);
                                fileInputRef.current?.click();
                              }}
                            >
                              <ImageIcon size={15} color="#FCA5A5" /> Photo
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                setShowAttachMenu(false);
                                videoInputRef.current?.click();
                              }}
                            >
                              <Video size={15} color="#FCA5A5" /> Video (up to 30 MB)
                            </button>
                          </div>
                        )}
                      </div>
                    )}
                  </div>
                  {draft.trim() || editingMsg ? (
                    <button
                      type="button"
                      className="composer-circle-btn"
                      disabled={!draft.trim()}
                      onClick={handleSendText}
                      aria-label={editingMsg ? "Save edit" : "Send message"}
                    >
                      {editingMsg ? <Check size={20} /> : <Send size={19} />}
                    </button>
                  ) : (
                    <button
                      type="button"
                      className="composer-circle-btn"
                      onClick={startRecording}
                      title="Record voice note"
                      aria-label="Record voice note"
                    >
                      <Mic size={20} />
                    </button>
                  )}
                </>
              )}
            </footer>
          </>
        )}

        {dragging && (
          <div className="drop-overlay">
            <Upload size={38} color="#EF4444" />
            <div style={{ fontSize: 16, fontWeight: 700 }}>Drop photo or video to send</div>
            <div style={{ fontSize: 13, color: "#A1A1AA" }}>
              Uploads free via Catbox HTTPS (photos up to 10 MB, videos up to 30 MB)
            </div>
          </div>
        )}
      </main>

      {/* Right-click context menu with quick reactions, Reply, Edit, Copy, Delete */}
      {contextMenu && (
        <div
          className="context-menu"
          style={{
            left: Math.min(contextMenu.x, window.innerWidth - 220),
            top: Math.min(contextMenu.y, window.innerHeight - 230)
          }}
          onClick={(e) => e.stopPropagation()}
        >
          <div className="context-react-row">
            {QUICK_REACTIONS.map((emoji) => {
              const selected = contextMenu.msg.reactions?.[profile.userId] === emoji;
              return (
                <button
                  key={emoji}
                  type="button"
                  className={selected ? "selected" : ""}
                  onClick={() => {
                    onToggleReaction(contextMenu.msg, emoji);
                    setContextMenu(null);
                  }}
                >
                  {emoji}
                </button>
              );
            })}
          </div>
          <button type="button" onClick={() => startReply(contextMenu.msg)}>
            <Reply size={15} /> Reply
          </button>
          {contextMenu.isMine && contextMenu.msg.type === "TEXT" && (
            <button type="button" onClick={() => startEdit(contextMenu.msg)}>
              <Pencil size={15} /> Edit
            </button>
          )}
          {contextMenu.msg.text && (
            <button
              type="button"
              onClick={() => {
                navigator.clipboard.writeText(contextMenu.msg.text || "");
                onNotify("Copied message.");
                setContextMenu(null);
              }}
            >
              <Copy size={15} /> Copy
            </button>
          )}
          {contextMenu.isMine && (
            <button
              type="button"
              className="danger"
              onClick={() => {
                setDeleteConfirmMsg(contextMenu.msg);
                setContextMenu(null);
              }}
            >
              <Trash2 size={15} /> Delete
            </button>
          )}
        </div>
      )}

      {/* Soft delete confirmation modal */}
      {deleteConfirmMsg && (
        <div className="modal-backdrop" onClick={() => setDeleteConfirmMsg(null)}>
          <div
            className="modal-card"
            style={{ maxWidth: 360 }}
            onClick={(e) => e.stopPropagation()}
          >
            <h3 style={{ margin: 0, fontSize: 17 }}>Delete message?</h3>
            <div style={{ fontSize: 13.5, color: "#A1A1AA", lineHeight: 1.45 }}>
              This message will be replaced with <em>&ldquo;This message was deleted&rdquo;</em> for
              everyone in this chat.
            </div>
            <div style={{ display: "flex", gap: 8, marginTop: 4 }}>
              <button
                type="button"
                className="btn btn-outline"
                style={{ flex: 1 }}
                onClick={() => setDeleteConfirmMsg(null)}
              >
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-primary"
                style={{ flex: 1 }}
                onClick={async () => {
                  const id = deleteConfirmMsg.id;
                  setDeleteConfirmMsg(null);
                  await onDeleteMessage(id);
                }}
              >
                <Trash2 size={15} /> Delete
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Lightbox for full-screen image */}
      {lightboxSrc && (
        <div
          className="modal-backdrop"
          style={{ zIndex: 95, cursor: "zoom-out" }}
          onClick={() => setLightboxSrc(null)}
        >
          <img
            src={lightboxSrc}
            alt="Full view"
            style={{ maxWidth: "90vw", maxHeight: "90vh", borderRadius: 14, objectFit: "contain" }}
          />
        </div>
      )}
    </div>
  );
};

import React, { useEffect, useRef, useState } from "react";
import {
  BookOpen,
  Check,
  CheckCheck,
  Copy,
  Image as ImageIcon,
  LogOut,
  MessageCircle,
  Mic,
  Paperclip,
  Phone,
  Plus,
  Search,
  Send,
  Settings,
  Smile,
  Sparkles,
  Square,
  Trash2,
  Upload,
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
  isEffectivelyOnline,
  peerOf,
  unreadCountFor,
  type ChatMessage,
  type Conversation,
  type DirectoryEntry,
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
  storyGroups: StoryGroup[];
  activeConversationId: string | null;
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
  onOpenSettings: () => void;
  onViewProfile: (target: ViewedUserProfile) => void;
  onAddStory: () => void;
  onOpenStoryGroup: (group: StoryGroup) => void;
  onSendText: (text: string) => Promise<void>;
  onSendImage: (payload: { imageUrl?: string; imageBase64?: string; mime: string; caption?: string }) => Promise<void>;
  onSendVideo: (payload: { videoUrl: string; videoMime: string; videoDurationMs: number; caption?: string }) => Promise<void>;
  onSendVoice: (audioBase64: string, durationMs: number, waveform: number[]) => Promise<void>;
  onDeleteMessage: (messageId: string) => Promise<void>;
  onStartVoiceCall: (conv: Conversation) => void;
  callActive: boolean;
  onNotify: (msg: string) => void;
  onSignOut: () => void;
}

export const ChatWorkspace: React.FC<ChatWorkspaceProps> = ({
  profile,
  visualMode,
  conversations,
  storyGroups,
  activeConversationId,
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
  onOpenSettings,
  onViewProfile,
  onAddStory,
  onOpenStoryGroup,
  onSendText,
  onSendImage,
  onSendVideo,
  onSendVoice,
  onDeleteMessage,
  onStartVoiceCall,
  callActive,
  onNotify,
  onSignOut
}) => {
  const [searchText, setSearchText] = useState("");
  const [showSearchBar, setShowSearchBar] = useState(false);
  const [sidebarTab, setSidebarTab] = useState<"CHATS" | "STORY">("CHATS");
  const [chatFilter, setChatFilter] = useState<"ALL" | "ONLINE">("ALL");
  const [draft, setDraft] = useState("");
  const [showEmoji, setShowEmoji] = useState(false);
  const [showAttachMenu, setShowAttachMenu] = useState(false);
  const [sendingMedia, setSendingMedia] = useState(false);
  const [dragging, setDragging] = useState(false);
  const [lightboxSrc, setLightboxSrc] = useState<string | null>(null);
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

  const activeConv = conversations.find((c) => c.id === activeConversationId) || null;
  const activePeer = activeConv ? peerOf(activeConv, profile.userId) : null;
  const activePresence = activePeer ? presenceMap[activePeer.uid] : undefined;
  const activeOnline = isEffectivelyOnline(activePresence, nowMs);
  const totalUnread = conversations.reduce((acc, c) => acc + unreadCountFor(c, profile.userId), 0);

  useEffect(() => {
    const el = scrollContainerRef.current;
    if (!el) return;
    el.scrollTo({
      top: el.scrollHeight,
      behavior: messages.length <= 1 ? "auto" : "smooth"
    });
  }, [messages.length, activeConversationId]);

  useEffect(() => {
    const closeMenu = () => {
      setContextMenu(null);
      setShowAttachMenu(false);
    };
    window.addEventListener("click", closeMenu);
    return () => window.removeEventListener("click", closeMenu);
  }, []);

  useEffect(() => {
    return () => {
      recorderRef.current.cancel();
    };
  }, []);

  const handlePhotoFile = async (file: File) => {
    if (!activeConv) return;
    setSendingMedia(true);
    try {
      const uploaded = await uploadChatPhoto(file);
      const caption = draft.trim() || undefined;
      await onSendImage({ ...uploaded, caption });
      if (caption) setDraft("");
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not upload photo.");
    } finally {
      setSendingMedia(false);
    }
  };

  const handleVideoFile = async (file: File) => {
    if (!activeConv) return;
    setSendingMedia(true);
    onNotify("Uploading video (free HTTPS cloud)…");
    try {
      const uploaded = await uploadChatVideo(file);
      const caption = draft.trim() || undefined;
      await onSendVideo({ ...uploaded, caption });
      if (caption) setDraft("");
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "Could not upload video.");
    } finally {
      setSendingMedia(false);
    }
  };

  const handleSendText = async () => {
    const text = draft.trim();
    if (!text || !activeConv) return;
    setDraft("");
    setShowEmoji(false);
    try {
      await onSendText(text);
    } catch (err) {
      setDraft(text);
      onNotify(err instanceof Error ? err.message : "Failed to send message.");
    }
  };

  const startRecording = async () => {
    try {
      setVoicePreview(null);
      await recorderRef.current.start((elapsed, bars) => {
        setRecordElapsedMs(elapsed);
        setLiveBars(bars);
        if (elapsed >= 88_000) {
          stopRecording();
        }
      });
      setRecording(true);
      setShowEmoji(false);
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
    if (!voicePreview || !activeConv) return;
    setSendingMedia(true);
    try {
      await onSendVoice(voicePreview.base64, voicePreview.durationMs, voicePreview.waveform);
      setVoicePreview(null);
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

  return (
    <div className="wyze-app-shell">
      {/* Left Vertical Icon Rail (Chats | Story | Settings + Log Out — NO Calls tab) */}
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

      {/* Middle Sidebar: User Name + Search + Chats / Story */}
      <aside className="sidebar">
        <div className="sidebar-header" style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 8 }}>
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
              size={40}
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
            onClick={() => {
              const next = !showSearchBar;
              setShowSearchBar(next);
              if (next) {
                window.setTimeout(() => searchInputRef.current?.focus(), 40);
              }
            }}
            title={showSearchBar ? "Close search" : "Search @username (Ctrl+K)"}
            aria-label={showSearchBar ? "Close search" : "Search @username"}
          >
            {showSearchBar ? <X size={19} color="#EF4444" /> : <Search size={19} />}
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
                    <div style={{ fontWeight: 600, whiteSpace: "nowrap", overflow: "hidden", textOverflow: "ellipsis" }}>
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
                <div style={{ fontSize: 11.5, color: "#A1A1AA" }}>24-hour updates</div>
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
                    <div style={{ fontWeight: 600, fontSize: 14, color: "#F4F4F5", overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                      {group.authorId === profile.userId ? "My Story" : group.authorDisplayName}
                    </div>
                    <div style={{ fontSize: 12, color: group.hasUnviewed ? "#FCA5A5" : "#A1A1AA" }}>
                      {group.stories.length} active · {formatTime(group.stories[group.stories.length - 1]?.createdAt)}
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
                <MessageCircle size={14} />
                All Chats
              </button>
              <button
                type="button"
                className={`filter-pill-btn ${chatFilter === "ONLINE" ? "active" : ""}`}
                onClick={() => setChatFilter("ONLINE")}
              >
                <span className="online-pill-dot" />
                Online
              </button>
            </div>

            <div className="conv-list">
              {(() => {
                const visibleConvs =
                  chatFilter === "ONLINE"
                    ? conversations.filter((c) => isEffectivelyOnline(presenceMap[peerOf(c, profile.userId).uid], nowMs))
                    : conversations;
                if (visibleConvs.length === 0) {
                  return (
                    <div style={{ padding: "36px 16px", textAlign: "center", color: "#A1A1AA", fontSize: 13 }}>
                      <MessageCircle size={32} color="#FCA5A5" style={{ opacity: 0.7, marginBottom: 8 }} />
                      <div style={{ fontWeight: 600, color: "#F4F4F5" }}>
                        {chatFilter === "ONLINE" ? "No one online right now" : "No chats yet"}
                      </div>
                      <div style={{ marginTop: 4 }}>
                        {chatFilter === "ONLINE"
                          ? "Switch to All Chats to see all conversations."
                          : "Search a friend's exact @username above to begin."}
                      </div>
                    </div>
                  );
                }
                return visibleConvs.map((conv) => {
                  const peer = peerOf(conv, profile.userId);
                  const presence = presenceMap[peer.uid];
                  const online = isEffectivelyOnline(presence, nowMs);
                  const status = presence ? formatPresenceLabel(presence, nowMs) : `@${peer.username}`;
                  const isActive = conv.id === activeConversationId;
                  const unread = unreadCountFor(conv, profile.userId);
                  const prefix =
                    conv.lastMessageSenderId === profile.userId && conv.lastMessageType !== "NONE"
                      ? "You: "
                      : "";

                  return (
                    <button
                      key={conv.id}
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
                            {conv.lastMessageType === "VOICE" && <Mic size={12} color="#FCA5A5" />}
                            {conv.lastMessageType === "IMAGE" && <ImageIcon size={12} color="#FCA5A5" />}
                            {conv.lastMessageType === "VIDEO" && <Video size={12} color="#FCA5A5" />}
                            <span style={{ overflow: "hidden", textOverflow: "ellipsis" }}>
                              {prefix}
                              {conv.lastMessagePreview}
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
                });
              })()}
            </div>
          </>
        )}

      </aside>

      {/* Right Pane: Active Conversation */}
      <main
        className="chat-pane"
        onDragOver={(e) => {
          if (!activeConv) return;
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
          if (file && file.type.startsWith("image/")) {
            handlePhotoFile(file);
          } else if (file && file.type.startsWith("video/")) {
            handleVideoFile(file);
          }
        }}
      >
        {!activeConv || !activePeer ? (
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
            <div
              style={{
                width: 72,
                height: 72,
                borderRadius: "50%",
                background: "rgba(63,18,20,0.5)",
                display: "flex",
                alignItems: "center",
                justifyContent: "center"
              }}
            >
              <MessageCircle size={34} color="#FCA5A5" />
            </div>
            <h2 style={{ margin: 0, fontSize: 21 }}>Select a conversation</h2>
            <p style={{ margin: 0, fontSize: 13.5, color: "#A1A1AA" }}>
              Or press <strong>Ctrl+K</strong> to search an exact @username.
            </p>
          </div>
        ) : (
          <>
            <header className="chat-header">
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
                    style={{
                      fontSize: 12.5,
                      color: activeOnline ? "#22C55E" : "#FCA5A5"
                    }}
                  >
                    {activePresence ? formatPresenceLabel(activePresence, nowMs) : `@${activePeer.username}`}
                  </div>
                </div>
              </button>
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
              <button
                type="button"
                className="icon-btn"
                onClick={() => searchInputRef.current?.focus()}
                title="Search @username (Ctrl+K)"
                aria-label="Search @username"
              >
                <Search size={19} />
              </button>
              {sendingMedia && (
                <span style={{ fontSize: 12, color: "#FCA5A5" }}>Uploading media…</span>
              )}
            </header>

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
                    initials={activePeer.initials}
                    photoUrl={activePeer.photoUrl}
                    size={62}
                  />
                  <div style={{ marginTop: 10, fontWeight: 600, color: "#F4F4F5", fontSize: 16 }}>
                    Say hello to {activePeer.displayName}
                  </div>
                  <div style={{ marginTop: 4 }}>
                    Send a message, drag &amp; drop a photo, or record a voice note.
                  </div>
                </div>
              ) : (
                messages.map((msg) => {
                  const isMine = msg.senderId === profile.userId;
                  const readByPeer = msg.readBy.some((id) => id !== profile.userId);
                  const photoSrc = msg.type === "IMAGE" ? safeImgSrc(msg) : null;
                  const videoSrc =
                    msg.type === "VIDEO" && msg.videoUrl?.startsWith("https://")
                      ? msg.videoUrl
                      : null;
                  const emojiOnlyList =
                    msg.type === "TEXT" ? extractEmojiOnlyList(msg.text) : null;

                  return (
                    <div key={msg.id} className={`msg-row ${isMine ? "mine" : "peer"}`}>
                      {!isMine && (
                        <Avatar
                          initials={activePeer.initials}
                          photoUrl={activePeer.photoUrl}
                          size={26}
                          accent={false}
                        />
                      )}
                      {emojiOnlyList ? (
                        <div
                          onContextMenu={(e) => {
                            e.preventDefault();
                            setContextMenu({ x: e.clientX, y: e.clientY, msg, isMine });
                          }}
                        >
                          <AnimatedEmojiRow
                            emojis={emojiOnlyList}
                            performanceMode={visualMode === "PERFORMANCE"}
                          />
                          <div className="emoji-only-meta">
                            <span>{formatTime(msg.createdAt)}</span>
                            {isMine &&
                              (readByPeer ? (
                                <CheckCheck size={14} color="#EF4444" />
                              ) : (
                                <Check size={14} color="rgba(255,255,255,0.65)" />
                              ))}
                          </div>
                        </div>
                      ) : (
                        <div
                          className={`msg-bubble ${isMine ? "mine" : "peer"} ${
                            msg.type === "TEXT" && msg.text && msg.text.length < 180 ? "inline-text" : ""
                          }`}
                          onContextMenu={(e) => {
                            e.preventDefault();
                            setContextMenu({ x: e.clientX, y: e.clientY, msg, isMine });
                          }}
                        >
                          {msg.type === "IMAGE" && photoSrc && (
                            <img
                              src={photoSrc}
                              alt="Shared photo"
                              className="msg-photo"
                              onClick={() => setLightboxSrc(photoSrc)}
                            />
                          )}
                          {msg.type === "VIDEO" && videoSrc && (
                            <video
                              src={videoSrc}
                              controls
                              preload="metadata"
                              playsInline
                              className="msg-video"
                            />
                          )}
                          {msg.type === "VOICE" && msg.audioBase64 && (
                            <VoicePlayer
                              audioBase64={msg.audioBase64}
                              durationMs={msg.audioDurationMs || 0}
                              waveform={msg.waveform || []}
                              isMine={isMine}
                            />
                          )}
                          {msg.text && <span>{msg.text}</span>}

                          <span className="msg-meta">
                            <span>{formatTime(msg.createdAt)}</span>
                            {isMine &&
                              (readByPeer ? (
                                <CheckCheck size={14} color="#fff" />
                              ) : (
                                <Check size={14} color="rgba(255,255,255,0.72)" />
                              ))}
                          </span>
                        </div>
                      )}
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
                    onClick={() => setDraft((d) => (d.length + emoji.length <= 2000 ? d + emoji : d))}
                  >
                    {emoji}
                  </button>
                ))}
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
                      className="composer-input"
                      rows={1}
                      value={draft}
                      maxLength={2000}
                      placeholder="Type a message…"
                      onChange={(e) => setDraft(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === "Enter" && !e.shiftKey) {
                          e.preventDefault();
                          handleSendText();
                        }
                      }}
                    />
                    <div
                      style={{ position: "relative" }}
                      onClick={(e) => e.stopPropagation()}
                    >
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
                  </div>
                  {draft.trim() ? (
                    <button
                      type="button"
                      className="composer-circle-btn"
                      onClick={handleSendText}
                      aria-label="Send message"
                    >
                      <Send size={19} />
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

      {/* Right-click context menu */}
      {contextMenu && (
        <div
          className="context-menu"
          style={{
            left: Math.min(contextMenu.x, window.innerWidth - 190),
            top: Math.min(contextMenu.y, window.innerHeight - 130)
          }}
          onClick={(e) => e.stopPropagation()}
        >
          {contextMenu.msg.text && (
            <button
              type="button"
              onClick={() => {
                navigator.clipboard.writeText(contextMenu.msg.text || "");
                setContextMenu(null);
                onNotify("Message copied.");
              }}
            >
              <Copy size={14} /> Copy text
            </button>
          )}
          {contextMenu.msg.type === "IMAGE" && safeImgSrc(contextMenu.msg) && (
            <button
              type="button"
              onClick={() => {
                setLightboxSrc(safeImgSrc(contextMenu.msg));
                setContextMenu(null);
              }}
            >
              <ImageIcon size={14} /> View full size
            </button>
          )}
          {contextMenu.isMine && (
            <button
              type="button"
              className="danger"
              onClick={async () => {
                const id = contextMenu.msg.id;
                setContextMenu(null);
                await onDeleteMessage(id);
              }}
            >
              <Trash2 size={14} /> Delete message
            </button>
          )}
        </div>
      )}

      {/* Photo lightbox */}
      {lightboxSrc && (
        <div
          className="modal-backdrop"
          style={{ background: "rgba(0,0,0,0.94)" }}
          onClick={() => setLightboxSrc(null)}
        >
          <img
            src={lightboxSrc}
            alt="Full screen preview"
            style={{ maxWidth: "92vw", maxHeight: "90vh", borderRadius: 12 }}
            onClick={(e) => e.stopPropagation()}
          />
          <button
            type="button"
            className="icon-btn"
            style={{ position: "fixed", top: 18, right: 18, background: "rgba(0,0,0,0.65)" }}
            onClick={() => setLightboxSrc(null)}
            aria-label="Close photo viewer"
          >
            <X size={22} color="#fff" />
          </button>
        </div>
      )}
    </div>
  );
};

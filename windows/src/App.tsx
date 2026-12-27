import React, { useEffect, useRef, useState } from "react";
import { onAuthStateChanged, signOut, type User } from "firebase/auth";
import { auth } from "./firebase";
import {
  acceptFriendRequest,
  addGroupMember,
  clearConversationUnread,
  clearGroupUnread,
  createGroup,
  createOrCompleteProfile,
  createStory,
  deleteCallLog,
  deleteGroup,
  deleteStory,
  editGroupMessage,
  editMessage,
  friendlyFirestoreMessage,
  getE2eeDevicesForUsernames,
  leaveGroup,
  lookupByUsername,
  markGroupMessagesRead,
  markMessagesRead,
  markStoryViewed,
  observeActiveStories,
  observeCallLogs,
  observeConversations,
  observeFriendships,
  observeGroupMessages,
  observeGroups,
  observeMessages,
  observeMyProfile,
  observePresence,
  purgeMyExpiredStories,
  registerE2eeDeviceKey,
  removeFriendship,
  removeGroupMember,
  sendFileMessage,
  sendFriendRequest,
  sendGroupFileMessage,
  sendGroupImageMessage,
  sendGroupTextMessage,
  sendGroupVideoMessage,
  sendGroupVoiceMessage,
  sendImageMessage,
  sendTextMessage,
  sendVideoMessage,
  sendVoiceMessage,
  setConversationTyping,
  setGroupTyping,
  setPresence,
  softDeleteGroupMessage,
  softDeleteMessage,
  startOrOpenConversation,
  toggleGroupReaction,
  toggleMessageReaction,
  touchLastSeen,
  updateGroupInfo,
  updateProfile,
  updateProfilePhoto
} from "./services/chatService";
import { desktopBridge } from "./services/desktopBridge";
import {
  clearDecryptedMediaCaches,
  ensureDeviceIdentity,
  fetchAndDecryptMediaBytes,
  uint8ToBase64
} from "./services/mediaCrypto";
import {
  encryptVoiceBase64,
  uploadEncryptedFile,
  uploadEncryptedPhoto,
  uploadEncryptedVideo
} from "./services/mediaService";
import { playMessageChime } from "./services/soundService";
import {
  DesktopVoiceCallController,
  IDLE_CALL_STATE,
  type CallUiState
} from "./services/voiceCallService";
import {
  DesktopGroupCallController,
  IDLE_GROUP_CALL_STATE,
  type GroupCallParticipant,
  type GroupCallUiState
} from "./services/groupCallService";
import { AuthScreen } from "./components/AuthScreen";
import { OnboardingScreen } from "./components/OnboardingScreen";
import { ChatWorkspace } from "./components/ChatWorkspace";
import { SettingsModal } from "./components/SettingsModal";
import { ProfileModal } from "./components/ProfileModal";
import { FriendsModal } from "./components/FriendsModal";
import { CreateGroupModal, GroupInfoModal } from "./components/GroupsModal";
import { CreateStoryModal, StoryViewerModal } from "./components/StoriesUI";
import { PinLockScreen } from "./components/PinLockScreen";
import { VoiceCallOverlay } from "./components/VoiceCallOverlay";
import { KlyroSplashLoader } from "./components/KlyroSplashLoader";
import {
  conversationIdFor,
  friendshipPeer,
  peerOf,
  timestampToMs,
  type CallLogEntry,
  type ChatMessage,
  type Conversation,
  type DirectoryEntry,
  type Friendship,
  type GroupChat,
  type PublicDesktopSettings,
  type StoryGroup,
  type UserPresence,
  type UserProfile,
  type ViewedUserProfile
} from "./types";

const DEFAULT_SETTINGS: PublicDesktopSettings = {
  visualMode: "BALANCED",
  notificationsEnabled: true,
  minimizeToTray: true,
  startWithWindows: false,
  appLockEnabled: false,
  hasPin: false,
  encryptionAvailable: false
};

export const App: React.FC = () => {
  const [authUser, setAuthUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [showSplash, setShowSplash] = useState(true);
  const [profile, setProfile] = useState<UserProfile | null | undefined>(undefined);
  const [profileError, setProfileError] = useState<string | null>(null);
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [groups, setGroups] = useState<GroupChat[]>([]);
  const [friendships, setFriendships] = useState<Friendship[]>([]);
  const [showFriends, setShowFriends] = useState(false);
  const [showCreateGroup, setShowCreateGroup] = useState(false);
  const [showGroupInfo, setShowGroupInfo] = useState(false);
  const [activeThreadKind, setActiveThreadKind] = useState<"DM" | "GROUP" | null>(null);
  const [activeThreadId, setActiveThreadId] = useState<string | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [presenceMap, setPresenceMap] = useState<Record<string, UserPresence>>({});
  const [nowMs, setNowMs] = useState(Date.now());
  const [settings, setSettings] = useState<PublicDesktopSettings>(DEFAULT_SETTINGS);
  const [locked, setLocked] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const [storyGroups, setStoryGroups] = useState<StoryGroup[]>([]);
  const [callLogs, setCallLogs] = useState<CallLogEntry[]>([]);
  const [showCreateStory, setShowCreateStory] = useState(false);
  const [activeStoryAuthorId, setActiveStoryAuthorId] = useState<string | null>(null);
  const [viewedProfile, setViewedProfile] = useState<ViewedUserProfile | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [callState, setCallState] = useState<CallUiState>(IDLE_CALL_STATE);
  const [groupCallState, setGroupCallState] = useState<GroupCallUiState>(IDLE_GROUP_CALL_STATE);

  const [lookupResult, setLookupResult] = useState<DirectoryEntry | null>(null);
  const [lookupError, setLookupError] = useState<string | null>(null);
  const [lookupBusy, setLookupBusy] = useState(false);

  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const remoteAudioRef = useRef<HTMLAudioElement | null>(null);
  const callControllerRef = useRef<DesktopVoiceCallController | null>(null);
  const groupCallControllerRef = useRef<DesktopGroupCallController | null>(null);
  const callStateRef = useRef<CallUiState>(IDLE_CALL_STATE);
  const groupCallStateRef = useRef<GroupCallUiState>(IDLE_GROUP_CALL_STATE);
  const toastTimerRef = useRef<number | null>(null);
  const activeThreadRef = useRef<{ kind: "DM" | "GROUP" | null; id: string | null }>({
    kind: null,
    id: null
  });
  const seededConvsRef = useRef(false);
  const seededGroupsRef = useRef(false);
  const lastConvTimeRef = useRef<Record<string, number>>({});
  const lastGroupTimeRef = useRef<Record<string, number>>({});
  const messageCacheRef = useRef<Record<string, ChatMessage[]>>({});
  const notificationsEnabledRef = useRef<boolean>(settings.notificationsEnabled);

  activeThreadRef.current = { kind: activeThreadKind, id: activeThreadId };
  callStateRef.current = callState;
  groupCallStateRef.current = groupCallState;
  notificationsEnabledRef.current = settings.notificationsEnabled;

  const storeCachedMessages = (key: string, list: ChatMessage[]) => {
    const cache = messageCacheRef.current;
    delete cache[key];
    cache[key] = list;
    const keys = Object.keys(cache);
    if (keys.length > 16) {
      delete cache[keys[0]];
    }
  };

  const selectDM = (convId: string) => {
    setActiveThreadKind("DM");
    setActiveThreadId(convId);
    setShowGroupInfo(false);
  };

  const selectGroup = (groupId: string) => {
    setActiveThreadKind("GROUP");
    setActiveThreadId(groupId);
    setShowGroupInfo(false);
  };

  const showToast = (msg: string) => {
    setToast(msg);
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => setToast(null), 3600);
  };

  // Load desktop settings & lock on launch if enabled
  useEffect(() => {
    desktopBridge.getSettings().then((s) => {
      setSettings(s);
      if (s.appLockEnabled && s.hasPin) setLocked(true);
    });
  }, []);

  // Auth listener
  useEffect(() => {
    if (!auth) {
      setAuthUser(null);
      setAuthReady(true);
      return;
    }
    return onAuthStateChanged(auth, (u) => {
      setAuthUser(u);
      setAuthReady(true);
      if (!u) {
        setProfile(undefined);
        setConversations([]);
        setGroups([]);
        setFriendships([]);
        setShowFriends(false);
        setShowCreateGroup(false);
        setShowGroupInfo(false);
        setActiveThreadKind(null);
        setActiveThreadId(null);
        setMessages([]);
        setStoryGroups([]);
        setCallLogs([]);
        setActiveStoryAuthorId(null);
        setViewedProfile(null);
        seededConvsRef.current = false;
        seededGroupsRef.current = false;
        lastConvTimeRef.current = {};
        lastGroupTimeRef.current = {};
        messageCacheRef.current = {};
        clearDecryptedMediaCaches();
      }
    });
  }, []);

  // Clock tick for crisp online -> last seen & typing expiration (30s avoids unnecessary full-tree re-renders)
  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), 30_000);
    return () => clearInterval(id);
  }, []);

  // Global keyboard shortcuts (Ctrl+K search) + Electron tray/notification events
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        searchInputRef.current?.focus();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    const unsubOpen = desktopBridge.onOpenConversation((threadId) => {
      if (threadId.startsWith("grp_")) selectGroup(threadId);
      else selectDM(threadId);
    });
    const unsubSearch = desktopBridge.onFocusSearch(() => searchInputRef.current?.focus());
    const unsubShutdown = desktopBridge.onBeforeShutdown(async () => {
      await setPresence(false);
      desktopBridge.notifyShutdownReady();
    });
    return () => {
      window.removeEventListener("keydown", onKeyDown);
      unsubOpen();
      unsubSearch();
      unsubShutdown();
    };
  }, []);

  // Profile listener
  useEffect(() => {
    if (!authUser) return;
    setProfileError(null);
    return observeMyProfile(
      authUser.uid,
      (p) => setProfile(p),
      (msg) => setProfileError(msg)
    );
  }, [authUser?.uid]);

  // Register E2EE ECDH P-256 device key for cross-platform encrypted media
  useEffect(() => {
    if (!authUser || !profile?.username) return;
    ensureDeviceIdentity()
      .then((identity) =>
        registerE2eeDeviceKey(profile.username, identity.deviceId, identity.publicKeySpkiB64)
      )
      .catch(() => {});
  }, [authUser?.uid, profile?.username]);

  // Call logs listener (synced with Android)
  useEffect(() => {
    if (!authUser || !profile) {
      setCallLogs([]);
      return;
    }
    return observeCallLogs(authUser.uid, (list) => setCallLogs(list));
  }, [authUser?.uid, profile?.userId]);

  // PC Online Presence: go Offline immediately when minimized/hidden; resume Online + 25s heartbeat when restored/visible.
  useEffect(() => {
    if (!authUser || !profile) return;
    let isWindowVisible = document.visibilityState === "visible";
    let heartbeatId: number | null = null;

    const stopHeartbeat = () => {
      if (heartbeatId !== null) {
        clearInterval(heartbeatId);
        heartbeatId = null;
      }
    };

    const startHeartbeat = () => {
      stopHeartbeat();
      setPresence(true).catch(() => {});
      heartbeatId = window.setInterval(() => {
        if (isWindowVisible) setPresence(true).catch(() => {});
      }, 25_000);
    };

    const setWindowVisibleState = (visible: boolean) => {
      if (isWindowVisible === visible && (visible ? heartbeatId !== null : heartbeatId === null)) {
        return;
      }
      isWindowVisible = visible;
      if (visible) {
        touchLastSeen();
        startHeartbeat();
      } else {
        stopHeartbeat();
        setPresence(false).catch(() => {});
      }
    };

    if (isWindowVisible) {
      touchLastSeen();
      startHeartbeat();
    } else {
      setPresence(false).catch(() => {});
    }

    const unsubWinVis = desktopBridge.onWindowVisibility((visible) => {
      setWindowVisibleState(visible);
    });
    const onVisibility = () => {
      setWindowVisibleState(document.visibilityState === "visible");
    };
    const onFocus = () => {
      if (document.visibilityState === "visible") setWindowVisibleState(true);
    };
    const onNetworkOnline = () => {
      if (isWindowVisible) setPresence(true).catch(() => {});
    };
    const onUnload = () => {
      stopHeartbeat();
      setPresence(false).catch(() => {});
    };

    document.addEventListener("visibilitychange", onVisibility);
    window.addEventListener("focus", onFocus);
    window.addEventListener("online", onNetworkOnline);
    window.addEventListener("beforeunload", onUnload);
    window.addEventListener("pagehide", onUnload);

    return () => {
      stopHeartbeat();
      unsubWinVis();
      document.removeEventListener("visibilitychange", onVisibility);
      window.removeEventListener("focus", onFocus);
      window.removeEventListener("online", onNetworkOnline);
      window.removeEventListener("beforeunload", onUnload);
      window.removeEventListener("pagehide", onUnload);
    };
  }, [authUser?.uid, profile?.userId]);

  // Conversations listener + desktop notifications + KLYRO chime
  useEffect(() => {
    if (!authUser || !profile) return;
    seededConvsRef.current = false;
    lastConvTimeRef.current = {};

    return observeConversations(
      authUser.uid,
      (list) => {
        if (!seededConvsRef.current) {
          list.forEach((c) => {
            lastConvTimeRef.current[c.id] = timestampToMs(c.lastMessageAt);
          });
          seededConvsRef.current = true;
        } else {
          list.forEach((c) => {
            const msgMs = timestampToMs(c.lastMessageAt);
            const prevMs = lastConvTimeRef.current[c.id] || 0;
            lastConvTimeRef.current[c.id] = Math.max(prevMs, msgMs);
            const isIncoming =
              msgMs > prevMs &&
              c.lastMessageSenderId &&
              c.lastMessageSenderId !== authUser.uid &&
              c.lastMessageType !== "NONE";
            if (!isIncoming) return;

            const windowHidden = document.visibilityState !== "visible" || !document.hasFocus();
            const isOpenHere =
              activeThreadRef.current.kind === "DM" && activeThreadRef.current.id === c.id;
            if (windowHidden || !isOpenHere) {
              playMessageChime();
              if (notificationsEnabledRef.current) {
                const peer = peerOf(c, authUser.uid);
                desktopBridge.showNotification({
                  conversationId: c.id,
                  title: peer.displayName || `@${peer.username}`,
                  body: c.lastMessagePreview || "New message"
                });
              }
            }
          });
        }
        setConversations(list);
      },
      (msg) => showToast(msg)
    );
  }, [authUser?.uid, profile?.userId]);

  // Groups listener + desktop notifications + KLYRO chime
  useEffect(() => {
    if (!authUser || !profile) return;
    seededGroupsRef.current = false;
    lastGroupTimeRef.current = {};

    return observeGroups(
      authUser.uid,
      (list) => {
        if (!seededGroupsRef.current) {
          list.forEach((g) => {
            lastGroupTimeRef.current[g.id] = timestampToMs(g.lastMessageAt);
          });
          seededGroupsRef.current = true;
        } else {
          list.forEach((g) => {
            const msgMs = timestampToMs(g.lastMessageAt);
            const prevMs = lastGroupTimeRef.current[g.id] || 0;
            lastGroupTimeRef.current[g.id] = Math.max(prevMs, msgMs);
            const isIncoming =
              msgMs > prevMs &&
              g.lastMessageSenderId &&
              g.lastMessageSenderId !== authUser.uid &&
              g.lastMessageType !== "NONE";
            if (!isIncoming) return;

            const windowHidden = document.visibilityState !== "visible" || !document.hasFocus();
            const isOpenHere =
              activeThreadRef.current.kind === "GROUP" && activeThreadRef.current.id === g.id;
            if (windowHidden || !isOpenHere) {
              playMessageChime();
              if (notificationsEnabledRef.current) {
                desktopBridge.showNotification({
                  conversationId: g.id,
                  title: `${g.name} · ${g.lastMessageSenderName || "Member"}`,
                  body: g.lastMessagePreview || "New group message"
                });
              }
            }
          });
        }
        setGroups(list);
      },
      (msg) => showToast(msg)
    );
  }, [authUser?.uid, profile?.userId]);

  // Friendships listener
  useEffect(() => {
    if (!authUser || !profile) {
      setFriendships([]);
      return;
    }
    return observeFriendships(authUser.uid, (list) => setFriendships(list));
  }, [authUser?.uid, profile?.userId]);

  // Peer presence listeners (DMs + friends + group members)
  useEffect(() => {
    if (!authUser) return;
    const peerUids = Array.from(
      new Set(
        [
          ...conversations.map((c) => peerOf(c, authUser.uid).uid),
          ...friendships
            .filter((f) => f.status === "ACCEPTED")
            .map((f) => friendshipPeer(f, authUser.uid).uid),
          ...groups.flatMap((g) => g.memberUids.filter((u) => u !== authUser.uid))
        ].filter(Boolean)
      )
    ).slice(0, 35);

    const unsubs = peerUids.map((uid) =>
      observePresence(uid, (p) => {
        setPresenceMap((prev) => {
          const existing = prev[uid];
          if (!p) {
            if (!existing) return prev;
            const copy = { ...prev };
            delete copy[uid];
            return copy;
          }
          if (
            existing &&
            existing.online === p.online &&
            timestampToMs(existing.lastSeen) === timestampToMs(p.lastSeen)
          ) {
            return prev;
          }
          return { ...prev, [uid]: p };
        });
      })
    );
    return () => unsubs.forEach((u) => u());
  }, [
    authUser?.uid,
    conversations.map((c) => c.id).join(","),
    friendships.map((f) => `${f.id}:${f.status}`).join(","),
    groups.map((g) => `${g.id}:${g.memberUids.length}`).join(",")
  ]);

  // Active thread messages listener + instant cache + unread/notification auto-clear
  useEffect(() => {
    if (!authUser || !activeThreadKind || !activeThreadId) {
      setMessages([]);
      return;
    }
    const cacheKey = `${activeThreadKind}:${activeThreadId}`;
    const cached = messageCacheRef.current[cacheKey];
    setMessages(cached ?? []);
    desktopBridge.dismissNotification(activeThreadId).catch(() => {});

    if (activeThreadKind === "DM") {
      clearConversationUnread(activeThreadId).catch(() => {});
      return observeMessages(
        activeThreadId,
        authUser.uid,
        (list) => {
          storeCachedMessages(cacheKey, list);
          setMessages(list);
          desktopBridge.dismissNotification(activeThreadId).catch(() => {});
          markMessagesRead(activeThreadId, list).catch(() => {});
        },
        (msg) => showToast(msg)
      );
    }

    clearGroupUnread(activeThreadId).catch(() => {});
    return observeGroupMessages(
      activeThreadId,
      (list) => {
        storeCachedMessages(cacheKey, list);
        setMessages(list);
        desktopBridge.dismissNotification(activeThreadId).catch(() => {});
        markGroupMessagesRead(activeThreadId, list).catch(() => {});
      },
      (msg) => showToast(msg)
    );
  }, [authUser?.uid, activeThreadKind, activeThreadId]);

  // Active 24h stories listener for self + accepted mutual friends + active DM partners
  const storyPeerUidsKey = authUser
    ? Array.from(
        new Set([
          ...friendships
            .filter((f) => f.status === "ACCEPTED")
            .map((f) => friendshipPeer(f, authUser.uid).uid),
          ...conversations.map((c) => peerOf(c, authUser.uid).uid)
        ].filter((u) => Boolean(u) && u !== authUser.uid))
      )
        .sort()
        .join(",")
    : "";

  useEffect(() => {
    if (!authUser || !profile) {
      setStoryGroups([]);
      return;
    }
    purgeMyExpiredStories().catch(() => {});
    const peerUids = storyPeerUidsKey ? storyPeerUidsKey.split(",") : [];
    return observeActiveStories(
      authUser.uid,
      peerUids,
      (grps) => setStoryGroups(grps),
      (msg) => showToast(msg)
    );
  }, [authUser?.uid, profile?.userId, storyPeerUidsKey]);

  // Audio-only WebRTC 1-on-1 & Group voice call controllers + native always-on-top incoming call popup
  useEffect(() => {
    if (!authUser || !profile) {
      callControllerRef.current?.dispose();
      callControllerRef.current = null;
      groupCallControllerRef.current?.dispose();
      groupCallControllerRef.current = null;
      setCallState(IDLE_CALL_STATE);
      setGroupCallState(IDLE_GROUP_CALL_STATE);
      desktopBridge.closeIncomingCallPopup();
      return;
    }

    const controller = new DesktopVoiceCallController({
      onStateChange: (next) => setCallState(next),
      onIncomingNotify: (call) => {
        desktopBridge.showIncomingCallPopup({
          callId: call.id,
          callerName: call.callerDisplayName || `@${call.callerUsername}`,
          callerUsername: call.callerUsername || "user",
          subtitle: "Incoming voice call",
          initials: call.callerInitials || "KL",
          photoUrl: call.callerPhotoUrl
        });
      },
      onError: (msg) => showToast(msg)
    });
    controller.attachAudioElement(remoteAudioRef.current);
    callControllerRef.current = controller;
    const unsub1to1 = controller.observeIncomingCalls(authUser.uid);

    const groupController = new DesktopGroupCallController({
      onStateChange: (next) => setGroupCallState(next),
      onIncomingNotify: (gCall) => {
        const hostPhoto = gCall.hostId ? gCall.memberPhotos?.[gCall.hostId] : undefined;
        desktopBridge.showIncomingCallPopup({
          callId: gCall.id,
          callerName: gCall.groupName || "Group Voice Call",
          callerUsername: "group",
          subtitle: `Group call · ${gCall.participantUids.length} members`,
          initials: (gCall.groupName || "GC").slice(0, 2).toUpperCase(),
          photoUrl: gCall.groupPhotoUrl || hostPhoto
        });
      },
      onError: (msg) => showToast(msg)
    });
    groupCallControllerRef.current = groupController;
    const unsubGroup = groupController.observeIncomingGroupCalls(authUser.uid);

    const unsubPopupAction = desktopBridge.onCallPopupAction(({ action, callId }) => {
      const isGroup = groupCallStateRef.current.phase === "incoming" && groupCallStateRef.current.callId === callId;
      if (isGroup) {
        if (action === "answer") groupCallControllerRef.current?.acceptIncoming();
        else groupCallControllerRef.current?.declineIncoming();
      } else {
        if (action === "answer") callControllerRef.current?.acceptIncomingCall();
        else callControllerRef.current?.declineIncomingCall();
      }
      desktopBridge.closeIncomingCallPopup();
    });

    return () => {
      unsub1to1();
      unsubGroup();
      unsubPopupAction();
      controller.dispose();
      groupController.dispose();
      callControllerRef.current = null;
      groupCallControllerRef.current = null;
      desktopBridge.closeIncomingCallPopup();
    };
  }, [authUser?.uid, profile?.userId, settings.notificationsEnabled]);

  useEffect(() => {
    if (callState.phase !== "incoming" && groupCallState.phase !== "incoming") {
      desktopBridge.closeIncomingCallPopup();
    }
  }, [callState.phase, groupCallState.phase]);

  const activeConv =
    activeThreadKind === "DM" && activeThreadId
      ? conversations.find((c) => c.id === activeThreadId) || null
      : null;
  const activeGroup =
    activeThreadKind === "GROUP" && activeThreadId
      ? groups.find((g) => g.id === activeThreadId) || null
      : null;
  const activeStoryGroup = activeStoryAuthorId
    ? storyGroups.find((g) => g.authorId === activeStoryAuthorId) || null
    : null;

  const handleLookup = async (raw: string) => {
    if (!raw.trim()) return;
    setLookupBusy(true);
    setLookupError(null);
    setLookupResult(null);
    try {
      const entry = await lookupByUsername(raw);
      if (!entry) {
        setLookupError(`No user found with @${raw.replace(/^@+/, "")}.`);
      } else {
        setLookupResult(entry);
      }
    } catch (err) {
      setLookupError(friendlyFirestoreMessage(err, "directory"));
    } finally {
      setLookupBusy(false);
    }
  };

  const handleSignOut = async () => {
    setShowSettings(false);
    callControllerRef.current?.endCurrentCall();
    callControllerRef.current?.dispose();
    groupCallControllerRef.current?.leaveCall();
    groupCallControllerRef.current?.dispose();
    await setPresence(false);
    if (auth) await signOut(auth);
  };

  const handleForwardMessage = async (
    msg: ChatMessage,
    target: { kind: "DM"; conv: Conversation } | { kind: "GROUP"; group: GroupChat }
  ) => {
    if (!profile) return;
    try {
      const targetId = target.kind === "DM" ? target.conv.id : target.group.id;
      const sourceChatId = activeThreadId || targetId;
      const usernames =
        target.kind === "DM"
          ? [profile.username, peerOf(target.conv, profile.userId).username]
          : target.group.memberUids
              .map((uid) => (uid === profile.userId ? profile.username : target.group.members?.[uid]?.username || ""))
              .filter(Boolean);

      if (msg.messageType === "TEXT" && msg.text) {
        if (target.kind === "DM") await sendTextMessage(target.conv, profile, msg.text, null);
        else await sendGroupTextMessage(target.group, profile, msg.text, null);
        showToast("Message forwarded!");
        return;
      }

      const peerDevices = await getE2eeDevicesForUsernames(usernames);
      if (msg.messageType === "IMAGE") {
        const src = msg.imageUrl || msg.imageBase64;
        if (!src) throw new Error("Missing image data.");
        if (msg.isEncrypted) {
          const dec = await fetchAndDecryptMediaBytes(
            `fwd_${msg.id}`,
            src,
            sourceChatId,
            profile.userId,
            msg.encKeys,
            msg.encMime || "image/jpeg"
          );
          if (!dec) throw new Error("Could not decrypt image to forward.");
          const f = new File([dec.bytes as unknown as BlobPart], msg.encFileName || "photo.jpg", { type: dec.mime || "image/jpeg" });
          const up = await uploadEncryptedPhoto(f, targetId, profile.userId, peerDevices);
          if (target.kind === "DM") await sendImageMessage(target.conv, profile, { ...up, caption: msg.text }, null);
          else await sendGroupImageMessage(target.group, profile, { ...up, caption: msg.text }, null);
        } else {
          if (target.kind === "DM") await sendImageMessage(target.conv, profile, { imageUrl: msg.imageUrl, imageBase64: msg.imageBase64, mime: msg.imageMime || "image/jpeg", caption: msg.text }, null);
          else await sendGroupImageMessage(target.group, profile, { imageUrl: msg.imageUrl, imageBase64: msg.imageBase64, mime: msg.imageMime || "image/jpeg", caption: msg.text }, null);
        }
      } else if (msg.messageType === "VIDEO" && msg.videoUrl) {
        if (msg.isEncrypted) {
          const dec = await fetchAndDecryptMediaBytes(`fwd_${msg.id}`, msg.videoUrl, sourceChatId, profile.userId, msg.encKeys, msg.encMime || "video/mp4");
          if (!dec) throw new Error("Could not decrypt video to forward.");
          const f = new File([dec.bytes as unknown as BlobPart], msg.encFileName || "video.mp4", { type: dec.mime || "video/mp4" });
          const up = await uploadEncryptedVideo(f, targetId, profile.userId, peerDevices);
          if (target.kind === "DM") await sendVideoMessage(target.conv, profile, { ...up, caption: msg.text }, null);
          else await sendGroupVideoMessage(target.group, profile, { ...up, caption: msg.text }, null);
        } else {
          if (target.kind === "DM") await sendVideoMessage(target.conv, profile, { videoUrl: msg.videoUrl, videoMime: msg.videoMime || "video/mp4", videoDurationMs: msg.videoDurationMs || 0, caption: msg.text }, null);
          else await sendGroupVideoMessage(target.group, profile, { videoUrl: msg.videoUrl, videoMime: msg.videoMime || "video/mp4", videoDurationMs: msg.videoDurationMs || 0, caption: msg.text }, null);
        }
      } else if (msg.messageType === "FILE" && msg.fileUrl) {
        if (msg.isEncrypted) {
          const dec = await fetchAndDecryptMediaBytes(`fwd_${msg.id}`, msg.fileUrl, sourceChatId, profile.userId, msg.encKeys, msg.encMime || msg.fileMime || "application/octet-stream");
          if (!dec) throw new Error("Could not decrypt file to forward.");
          const f = new File([dec.bytes as unknown as BlobPart], msg.fileName || msg.encFileName || "file", { type: dec.mime || "application/octet-stream" });
          const up = await uploadEncryptedFile(f, targetId, profile.userId, peerDevices);
          if (target.kind === "DM") await sendFileMessage(target.conv, profile, { ...up, caption: msg.text }, null);
          else await sendGroupFileMessage(target.group, profile, { ...up, caption: msg.text }, null);
        } else {
          if (target.kind === "DM") await sendFileMessage(target.conv, profile, { fileUrl: msg.fileUrl, fileName: msg.fileName || "file", fileMime: msg.fileMime || "application/octet-stream", fileSize: msg.fileSize || 0, caption: msg.text }, null);
          else await sendGroupFileMessage(target.group, profile, { fileUrl: msg.fileUrl, fileName: msg.fileName || "file", fileMime: msg.fileMime || "application/octet-stream", fileSize: msg.fileSize || 0, caption: msg.text }, null);
        }
      } else if (msg.messageType === "VOICE" && msg.audioBase64) {
        if (msg.isEncrypted) {
          const dec = await fetchAndDecryptMediaBytes(`fwd_${msg.id}`, msg.audioBase64, sourceChatId, profile.userId, msg.encKeys, msg.encMime || "audio/mp4");
          if (!dec) throw new Error("Could not decrypt voice note to forward.");
          const enc = await encryptVoiceBase64(uint8ToBase64(dec.bytes), dec.mime || "audio/mp4", targetId, profile.userId, peerDevices);
          if (target.kind === "DM") await sendVoiceMessage(target.conv, profile, enc.audioBase64, msg.audioDurationMs || 0, msg.waveform || [], null, enc);
          else await sendGroupVoiceMessage(target.group, profile, enc.audioBase64, msg.audioDurationMs || 0, msg.waveform || [], null, enc);
        } else {
          if (target.kind === "DM") await sendVoiceMessage(target.conv, profile, msg.audioBase64, msg.audioDurationMs || 0, msg.waveform || [], null);
          else await sendGroupVoiceMessage(target.group, profile, msg.audioBase64, msg.audioDurationMs || 0, msg.waveform || [], null);
        }
      }
      showToast("Forwarded!");
    } catch (err) {
      showToast(err instanceof Error ? err.message : "Could not forward message.");
    }
  };

  const availableCallPeople: GroupCallParticipant[] = profile
    ? Array.from(
        new Map(
          [
            ...conversations.map((c) => {
              const p = peerOf(c, profile.userId);
              return [p.uid, { uid: p.uid, displayName: p.displayName, username: p.username, initials: p.initials, photoUrl: p.photoUrl }] as const;
            }),
            ...friendships
              .filter((f) => f.status === "ACCEPTED")
              .map((f) => {
                const p = friendshipPeer(f, profile.userId);
                return [p.uid, { uid: p.uid, displayName: p.displayName, username: p.username, initials: p.initials, photoUrl: p.photoUrl }] as const;
              })
          ].filter(([uid]) => Boolean(uid) && uid !== profile.userId)
        ).values()
      )
    : [];

  return (
    <div className={`wyze-bg mode-${settings.visualMode}`}>
      {!authReady ? (
        <div
          style={{
            height: "100%",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            color: "#A1A1AA"
          }}
        >
          Loading KLYRO…
        </div>
      ) : !authUser ? (
        <AuthScreen onSignedIn={() => showToast("Signed in to KLYRO!")} />
      ) : profileError ? (
        <div
          style={{
            height: "100%",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            padding: 32,
            color: "#FCA5A5"
          }}
        >
          {profileError}
        </div>
      ) : profile === undefined ? (
        <div
          style={{
            height: "100%",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            color: "#A1A1AA"
          }}
        >
          Syncing profile…
        </div>
      ) : profile === null ? (
        <OnboardingScreen
          uid={authUser.uid}
          initialDisplayName={authUser.displayName}
          email={authUser.email}
          onSave={async (u, d) => {
            await createOrCompleteProfile(u, d, authUser.email);
            showToast(`Welcome to KLYRO, @${u}!`);
          }}
          onSignOut={handleSignOut}
        />
      ) : (
        <>
          <ChatWorkspace
            profile={profile}
            visualMode={settings.visualMode}
            conversations={conversations}
            groups={groups}
            storyGroups={storyGroups}
            callLogs={callLogs}
            activeThreadKind={activeThreadKind}
            activeThreadId={activeThreadId}
            messages={messages}
            presenceMap={presenceMap}
            nowMs={nowMs}
            lookupResult={lookupResult}
            lookupError={lookupError}
            lookupBusy={lookupBusy}
            searchInputRef={searchInputRef}
            onLookup={handleLookup}
            onClearLookup={() => {
              setLookupResult(null);
              setLookupError(null);
            }}
            onStartChat={async (peer) => {
              try {
                const convId = await startOrOpenConversation(profile, peer);
                selectDM(convId);
              } catch (err) {
                showToast(friendlyFirestoreMessage(err, "conversations"));
              }
            }}
            onSelectConversation={selectDM}
            onSelectGroup={selectGroup}
            onOpenCreateGroup={() => setShowCreateGroup(true)}
            onOpenGroupInfo={() => {
              if (activeGroup) setShowGroupInfo(true);
            }}
            onOpenSettings={() => setShowSettings(true)}
            onViewProfile={(target) => setViewedProfile(target)}
            onAddStory={() => setShowCreateStory(true)}
            onOpenStoryGroup={(group) => setActiveStoryAuthorId(group.authorId)}
            onFetchE2eeDevices={(usernames) => getE2eeDevicesForUsernames(usernames)}
            onSendText={async (text, replyTo) => {
              if (activeConv) await sendTextMessage(activeConv, profile, text, replyTo);
              else if (activeGroup) await sendGroupTextMessage(activeGroup, profile, text, replyTo);
            }}
            onSendImage={async (payload, replyTo) => {
              if (activeConv) await sendImageMessage(activeConv, profile, payload, replyTo);
              else if (activeGroup) await sendGroupImageMessage(activeGroup, profile, payload, replyTo);
            }}
            onSendVideo={async (payload, replyTo) => {
              if (activeConv) await sendVideoMessage(activeConv, profile, payload, replyTo);
              else if (activeGroup) await sendGroupVideoMessage(activeGroup, profile, payload, replyTo);
            }}
            onSendFile={async (payload, replyTo) => {
              if (activeConv) await sendFileMessage(activeConv, profile, payload, replyTo);
              else if (activeGroup) await sendGroupFileMessage(activeGroup, profile, payload, replyTo);
            }}
            onSendVoice={async (b64, dur, wf, replyTo, encryption) => {
              if (activeConv) await sendVoiceMessage(activeConv, profile, b64, dur, wf, replyTo, encryption);
              else if (activeGroup) await sendGroupVoiceMessage(activeGroup, profile, b64, dur, wf, replyTo, encryption);
            }}
            onToggleReaction={async (msg, emoji) => {
              try {
                if (activeConv) await toggleMessageReaction(activeConv.id, msg, emoji);
                else if (activeGroup) await toggleGroupReaction(activeGroup.id, msg, emoji);
              } catch (err) {
                showToast(friendlyFirestoreMessage(err, "reactions"));
              }
            }}
            onEditMessage={async (msgId, newText) => {
              if (activeConv) await editMessage(activeConv.id, msgId, newText);
              else if (activeGroup) await editGroupMessage(activeGroup.id, msgId, newText);
            }}
            onDeleteMessage={async (msgId) => {
              try {
                if (activeConv) await softDeleteMessage(activeConv.id, msgId);
                else if (activeGroup) await softDeleteGroupMessage(activeGroup.id, msgId);
              } catch (err) {
                showToast(friendlyFirestoreMessage(err, "messages"));
              }
            }}
            onDeleteCallLog={(logId) => {
              deleteCallLog(logId).catch(() => {});
            }}
            onSetTyping={(isTyping) => {
              if (activeConv) setConversationTyping(activeConv.id, isTyping);
              else if (activeGroup) setGroupTyping(activeGroup.id, isTyping);
            }}
            onStartVoiceCall={(conv) => {
              callControllerRef.current?.startOutgoingCall(profile, conv);
            }}
            onStartVoiceCallByUid={async (peer) => {
              try {
                const targetId = conversationIdFor(profile.userId, peer.uid);
                let conv = conversations.find((c) => c.id === targetId);
                if (!conv) {
                  await startOrOpenConversation(profile, {
                    docId: peer.username,
                    userId: peer.uid,
                    username: peer.username,
                    displayName: peer.displayName,
                    avatarInitials: peer.initials,
                    photoUrl: peer.photoUrl
                  });
                  const meIsA = profile.userId < peer.uid;
                  conv = {
                    id: targetId,
                    participantUids: [meIsA ? profile.userId : peer.uid, meIsA ? peer.uid : profile.userId],
                    userA: meIsA ? profile.userId : peer.uid,
                    userB: meIsA ? peer.uid : profile.userId,
                    displayNameA: meIsA ? profile.displayName : peer.displayName,
                    displayNameB: meIsA ? peer.displayName : profile.displayName,
                    usernameA: meIsA ? profile.username : peer.username,
                    usernameB: meIsA ? peer.username : profile.username,
                    initialsA: meIsA ? profile.avatarInitials : peer.initials,
                    initialsB: meIsA ? peer.initials : profile.avatarInitials,
                    photoUrlA: meIsA ? profile.photoUrl : peer.photoUrl,
                    photoUrlB: meIsA ? peer.photoUrl : profile.photoUrl,
                    lastMessagePreview: "",
                    lastMessageType: "NONE",
                    lastMessageSenderId: profile.userId
                  };
                }
                callControllerRef.current?.startOutgoingCall(profile, conv);
              } catch (err) {
                showToast(friendlyFirestoreMessage(err, "calls"));
              }
            }}
            onStartGroupCall={(group) => {
              if (callState.phase !== "idle") {
                showToast("End current call first.");
                return;
              }
              groupCallControllerRef.current?.startFromGroup(profile, group);
            }}
            onForwardMessage={handleForwardMessage}
            callActive={callState.phase !== "idle" || groupCallState.phase !== "idle"}
            onNotify={showToast}
            onSignOut={handleSignOut}
          />

          {showCreateGroup && (
            <CreateGroupModal
              me={profile}
              friendships={friendships}
              onLookupUsername={lookupByUsername}
              onCreate={async (name, members, photoUrl) => {
                const gid = await createGroup(profile, name, members, photoUrl);
                selectGroup(gid);
                showToast(`Group "${name}" created!`);
              }}
              onClose={() => setShowCreateGroup(false)}
            />
          )}

          {showGroupInfo && activeGroup && (
            <GroupInfoModal
              group={activeGroup}
              me={profile}
              presenceMap={presenceMap}
              nowMs={nowMs}
              onLookupUsername={lookupByUsername}
              onRename={async (name, photoUrl) => {
                await updateGroupInfo(activeGroup.id, name, photoUrl);
                showToast("Group updated.");
              }}
              onAddMember={async (entry) => {
                await addGroupMember(activeGroup, entry);
                showToast(`Added @${entry.username} to ${activeGroup.name}.`);
              }}
              onRemoveMember={async (targetUid) => {
                await removeGroupMember(activeGroup, targetUid);
                showToast("Member removed.");
              }}
              onLeave={async () => {
                await leaveGroup(activeGroup);
                setActiveThreadKind(null);
                setActiveThreadId(null);
                showToast("Left group.");
              }}
              onDelete={async () => {
                await deleteGroup(activeGroup.id);
                setActiveThreadKind(null);
                setActiveThreadId(null);
                showToast("Group deleted.");
              }}
              onClose={() => setShowGroupInfo(false)}
            />
          )}

          {showSettings && (
            <SettingsModal
              profile={profile}
              settings={settings}
              onClose={() => setShowSettings(false)}
              onSaveProfile={async (dn, un) => {
                await updateProfile(profile, dn, un);
              }}
              onUploadPhoto={async (dataUrl) => {
                await updateProfilePhoto(profile, dataUrl);
              }}
              onRemovePhoto={async () => {
                await updateProfilePhoto(profile, null);
              }}
              onUpdateSettings={async (patch) => {
                const next = await desktopBridge.updateSettings(patch);
                setSettings(next);
              }}
              onSetPin={async (pin) => {
                const next = await desktopBridge.setPin(pin);
                setSettings(next);
              }}
              onRemovePin={async (pin) => {
                const res = await desktopBridge.removePin(pin);
                setSettings(res.settings);
                return res.ok;
              }}
              onNotify={showToast}
              onSignOut={handleSignOut}
            />
          )}

          {showCreateStory && (
            <CreateStoryModal
              onCreate={async (payload) => {
                await createStory(profile, payload);
                showToast("Story shared for 24 hours!");
              }}
              onClose={() => setShowCreateStory(false)}
              onNotify={showToast}
            />
          )}

          {activeStoryGroup && (
            <StoryViewerModal
              group={activeStoryGroup}
              myUid={profile.userId}
              onViewed={(story) => {
                markStoryViewed(story).catch(() => {});
              }}
              onDelete={async (story) => {
                try {
                  await deleteStory(story.id);
                  showToast("Story deleted.");
                } catch (err) {
                  showToast(friendlyFirestoreMessage(err, "stories"));
                }
              }}
              onViewAuthorProfile={() => {
                setActiveStoryAuthorId(null);
                setViewedProfile({
                  userId: activeStoryGroup.authorId,
                  username: activeStoryGroup.authorUsername,
                  displayName: activeStoryGroup.authorDisplayName,
                  avatarInitials: activeStoryGroup.authorInitials,
                  photoUrl: activeStoryGroup.authorPhotoUrl,
                  email:
                    activeStoryGroup.authorId === profile.userId
                      ? profile.email || authUser.email || undefined
                      : undefined,
                  isMe: activeStoryGroup.authorId === profile.userId,
                  canStartChat: activeStoryGroup.authorId !== profile.userId
                });
              }}
              onAddAnother={() => {
                setActiveStoryAuthorId(null);
                setShowCreateStory(true);
              }}
              onClose={() => setActiveStoryAuthorId(null)}
            />
          )}

          {viewedProfile && (() => {
            const matchingFriendship = !viewedProfile.isMe
              ? friendships.find(
                  (f) =>
                    f.participantUids?.includes(viewedProfile.userId) ||
                    f.uids?.includes(viewedProfile.userId) ||
                    f.userA === viewedProfile.userId ||
                    f.userB === viewedProfile.userId
                )
              : undefined;
            const friendState = viewedProfile.isMe
              ? "ACCEPTED"
              : !matchingFriendship
                ? "NONE"
                : matchingFriendship.status === "ACCEPTED"
                  ? "ACCEPTED"
                  : matchingFriendship.recipientId === profile.userId ||
                      (matchingFriendship.requestedBy &&
                        matchingFriendship.requestedBy !== profile.userId)
                    ? "INCOMING_PENDING"
                    : "OUTGOING_PENDING";
            const targetEntry: DirectoryEntry = {
              docId: viewedProfile.username,
              userId: viewedProfile.userId,
              username: viewedProfile.username,
              displayName: viewedProfile.displayName,
              avatarInitials: viewedProfile.avatarInitials,
              photoUrl: viewedProfile.photoUrl
            };
            return (
              <ProfileModal
                profile={
                  viewedProfile.isMe
                    ? {
                        ...viewedProfile,
                        email: viewedProfile.email || profile.email || authUser.email || undefined
                      }
                    : viewedProfile
                }
                presence={presenceMap[viewedProfile.userId]}
                nowMs={nowMs}
                mutualFriendsCount={friendships.filter((f) => f.status === "ACCEPTED").length}
                pendingFriendRequestsCount={
                  friendships.filter(
                    (f) => f.status === "PENDING" && f.recipientId === profile.userId
                  ).length
                }
                friendState={friendState}
                onAddFriend={
                  !viewedProfile.isMe && friendState === "NONE"
                    ? async () => {
                        try {
                          await sendFriendRequest(profile, targetEntry);
                          showToast(`Friend request sent to @${viewedProfile.username}.`);
                        } catch (err) {
                          showToast(friendlyFirestoreMessage(err, "friendships"));
                        }
                      }
                    : undefined
                }
                onConfirmFriend={
                  !viewedProfile.isMe && friendState === "INCOMING_PENDING" && matchingFriendship
                    ? async () => {
                        try {
                          await acceptFriendRequest(matchingFriendship.id, profile);
                          showToast("Friend request accepted!");
                        } catch (err) {
                          showToast(
                            friendlyFirestoreMessage(err, `friendships/${matchingFriendship.id}`)
                          );
                        }
                      }
                    : undefined
                }
                onOpenFriends={() => setShowFriends(true)}
                onMessage={
                  !viewedProfile.isMe
                    ? async () => {
                        try {
                          const convId = await startOrOpenConversation(profile, targetEntry);
                          selectDM(convId);
                        } catch (err) {
                          showToast(friendlyFirestoreMessage(err, "conversations"));
                        }
                      }
                    : undefined
                }
                onNotify={showToast}
                onClose={() => setViewedProfile(null)}
              />
            );
          })()}

          {showFriends && (
            <FriendsModal
              me={profile}
              friendships={friendships}
              presenceMap={presenceMap}
              nowMs={nowMs}
              onLookupUsername={lookupByUsername}
              onSendRequest={async (peer) => {
                try {
                  await sendFriendRequest(profile, peer);
                  showToast(`Friend request sent to @${peer.username}.`);
                } catch (err) {
                  showToast(friendlyFirestoreMessage(err, "friendships"));
                }
              }}
              onAcceptRequest={async (pairId) => {
                try {
                  await acceptFriendRequest(pairId, profile);
                  showToast("Friend request accepted! You can now view each other's stories.");
                } catch (err) {
                  showToast(friendlyFirestoreMessage(err, `friendships/${pairId}`));
                }
              }}
              onDeclineOrRemove={async (pairId, msg) => {
                try {
                  await removeFriendship(pairId);
                  showToast(msg);
                } catch (err) {
                  showToast(friendlyFirestoreMessage(err, `friendships/${pairId}`));
                }
              }}
              onMessageFriend={async (peer) => {
                try {
                  const convId = await startOrOpenConversation(profile, peer);
                  selectDM(convId);
                } catch (err) {
                  showToast(friendlyFirestoreMessage(err, "conversations"));
                }
              }}
              onClose={() => setShowFriends(false)}
            />
          )}
        </>
      )}

      {locked && authUser && (
        <PinLockScreen
          onVerify={async (pin) => {
            const ok = await desktopBridge.verifyPin(pin);
            if (ok) setLocked(false);
            return ok;
          }}
        />
      )}

      <audio ref={remoteAudioRef} autoPlay playsInline style={{ display: "none" }} />

      <VoiceCallOverlay
        call={callState}
        groupCall={groupCallState}
        availablePeople={availableCallPeople}
        onAccept={() => callControllerRef.current?.acceptIncomingCall()}
        onDecline={() => callControllerRef.current?.declineIncomingCall()}
        onEnd={() => callControllerRef.current?.endCurrentCall()}
        onToggleMute={() => callControllerRef.current?.toggleMute()}
        onAcceptGroup={() => groupCallControllerRef.current?.acceptIncoming()}
        onDeclineGroup={() => groupCallControllerRef.current?.declineIncoming()}
        onLeaveGroup={() => groupCallControllerRef.current?.leaveCall()}
        onToggleGroupMute={() => groupCallControllerRef.current?.toggleMute()}
        onAddParticipant={(person) => {
          if (!profile) return;
          if (groupCallState.phase !== "idle" && groupCallState.phase !== "ended") {
            groupCallControllerRef.current?.inviteParticipant(person);
            showToast(`Invited ${person.displayName} to the call!`);
          } else if (callState.phase !== "idle" && callState.peerUid) {
            const currentPeer: GroupCallParticipant = {
              uid: callState.peerUid,
              displayName: callState.peerDisplayName,
              username: callState.peerUsername,
              initials: callState.peerInitials,
              photoUrl: callState.peerPhotoUrl
            };
            callControllerRef.current?.endCurrentCall();
            groupCallControllerRef.current?.startAdHocGroupCall(
              profile,
              `${currentPeer.displayName}, ${person.displayName}`,
              [currentPeer, person],
              350
            );
            showToast(`Started group call with ${person.displayName}!`);
          }
        }}
      />

      {showSplash && (
        <KlyroSplashLoader
          ready={authReady && (!authUser || profile !== undefined || Boolean(profileError))}
          onFinished={() => setShowSplash(false)}
        />
      )}

      {toast && <div className="toast">{toast}</div>}
    </div>
  );
};

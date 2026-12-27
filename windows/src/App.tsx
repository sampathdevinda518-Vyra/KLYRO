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
import { ensureDeviceIdentity } from "./services/mediaCrypto";
import { playMessageChime } from "./services/soundService";
import {
  DesktopVoiceCallController,
  IDLE_CALL_STATE,
  type CallUiState
} from "./services/voiceCallService";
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

  const [lookupResult, setLookupResult] = useState<DirectoryEntry | null>(null);
  const [lookupError, setLookupError] = useState<string | null>(null);
  const [lookupBusy, setLookupBusy] = useState(false);

  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const remoteAudioRef = useRef<HTMLAudioElement | null>(null);
  const callControllerRef = useRef<DesktopVoiceCallController | null>(null);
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

  activeThreadRef.current = { kind: activeThreadKind, id: activeThreadId };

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

  // FIXED PC Online Presence: keep broadcasting online every 25s while KLYRO is open
  // (even when minimized to tray or unfocused), and immediately refresh on focus/visibility/network.
  useEffect(() => {
    if (!authUser || !profile) return;
    const pingOnline = () => {
      setPresence(true).catch(() => {});
    };

    touchLastSeen();
    pingOnline();

    const heartbeatId = window.setInterval(pingOnline, 25_000);
    const onVisibility = () => {
      if (document.visibilityState === "visible") pingOnline();
    };
    const onFocus = () => pingOnline();
    const onNetworkOnline = () => pingOnline();
    const onUnload = () => {
      setPresence(false).catch(() => {});
    };

    document.addEventListener("visibilitychange", onVisibility);
    window.addEventListener("focus", onFocus);
    window.addEventListener("online", onNetworkOnline);
    window.addEventListener("beforeunload", onUnload);
    window.addEventListener("pagehide", onUnload);

    return () => {
      clearInterval(heartbeatId);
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
              if (settings.notificationsEnabled) {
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
  }, [authUser?.uid, profile?.userId, settings.notificationsEnabled]);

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
              if (settings.notificationsEnabled) {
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
  }, [authUser?.uid, profile?.userId, settings.notificationsEnabled]);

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
          if (!p) {
            const copy = { ...prev };
            delete copy[uid];
            return copy;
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
          messageCacheRef.current[cacheKey] = list;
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
        messageCacheRef.current[cacheKey] = list;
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

  // Audio-only WebRTC voice call controller
  useEffect(() => {
    if (!authUser || !profile) {
      callControllerRef.current?.dispose();
      callControllerRef.current = null;
      setCallState(IDLE_CALL_STATE);
      return;
    }
    const controller = new DesktopVoiceCallController({
      onStateChange: (next) => setCallState(next),
      onIncomingNotify: (call) => {
        const windowHidden = document.visibilityState !== "visible" || !document.hasFocus();
        if (settings.notificationsEnabled && windowHidden) {
          desktopBridge.showNotification({
            conversationId: call.conversationId,
            title: call.callerDisplayName || `@${call.callerUsername}`,
            body: "Incoming voice call"
          });
        }
      },
      onError: (msg) => showToast(msg)
    });
    controller.attachAudioElement(remoteAudioRef.current);
    callControllerRef.current = controller;
    const unsub = controller.observeIncomingCalls(authUser.uid);
    return () => {
      unsub();
      controller.dispose();
      callControllerRef.current = null;
    };
  }, [authUser?.uid, profile?.userId, settings.notificationsEnabled]);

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
    await setPresence(false);
    if (auth) await signOut(auth);
  };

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
            callActive={callState.phase !== "idle"}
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

          {viewedProfile && (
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
              onOpenFriends={() => setShowFriends(true)}
              onMessage={
                !viewedProfile.isMe && viewedProfile.canStartChat
                  ? async () => {
                      try {
                        const convId = await startOrOpenConversation(profile, {
                          docId: viewedProfile.username,
                          userId: viewedProfile.userId,
                          username: viewedProfile.username,
                          displayName: viewedProfile.displayName,
                          avatarInitials: viewedProfile.avatarInitials,
                          photoUrl: viewedProfile.photoUrl
                        });
                        selectDM(convId);
                      } catch (err) {
                        showToast(friendlyFirestoreMessage(err, "conversations"));
                      }
                    }
                  : undefined
              }
              onClose={() => setViewedProfile(null)}
            />
          )}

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
        onAccept={() => callControllerRef.current?.acceptIncomingCall()}
        onDecline={() => callControllerRef.current?.declineIncomingCall()}
        onEnd={() => callControllerRef.current?.endCurrentCall()}
        onToggleMute={() => callControllerRef.current?.toggleMute()}
      />

      {toast && <div className="toast">{toast}</div>}
    </div>
  );
};

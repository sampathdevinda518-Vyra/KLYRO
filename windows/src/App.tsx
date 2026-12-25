import React, { useEffect, useRef, useState } from "react";
import { onAuthStateChanged, signOut, type User } from "firebase/auth";
import { auth } from "./firebase";
import {
  acceptFriendRequest,
  clearConversationUnread,
  createOrCompleteProfile,
  createStory,
  deleteMessage,
  deleteStory,
  friendlyFirestoreMessage,
  lookupByUsername,
  markMessagesRead,
  markStoryViewed,
  observeActiveStories,
  observeConversations,
  observeFriendships,
  observeMessages,
  observeMyProfile,
  observePresence,
  purgeMyExpiredStories,
  removeFriendship,
  sendFriendRequest,
  sendImageMessage,
  sendTextMessage,
  sendVideoMessage,
  sendVoiceMessage,
  setPresence,
  startOrOpenConversation,
  touchLastSeen,
  updateProfile,
  updateProfilePhoto
} from "./services/chatService";
import { desktopBridge } from "./services/desktopBridge";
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
import { CreateStoryModal, StoryViewerModal } from "./components/StoriesUI";
import { PinLockScreen } from "./components/PinLockScreen";
import { VoiceCallOverlay } from "./components/VoiceCallOverlay";
import {
  friendshipPeer,
  peerOf,
  timestampToMs,
  type ChatMessage,
  type Conversation,
  type DirectoryEntry,
  type Friendship,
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
  const [friendships, setFriendships] = useState<Friendship[]>([]);
  const [showFriends, setShowFriends] = useState(false);
  const [activeConvId, setActiveConvId] = useState<string | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [presenceMap, setPresenceMap] = useState<Record<string, UserPresence>>({});
  const [nowMs, setNowMs] = useState(Date.now());
  const [settings, setSettings] = useState<PublicDesktopSettings>(DEFAULT_SETTINGS);
  const [locked, setLocked] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const [storyGroups, setStoryGroups] = useState<StoryGroup[]>([]);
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
  const activeConvRef = useRef<string | null>(null);
  const seededConvsRef = useRef(false);
  const lastConvTimeRef = useRef<Record<string, number>>({});
  const messageCacheRef = useRef<Record<string, ChatMessage[]>>({});

  activeConvRef.current = activeConvId;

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
        setFriendships([]);
        setShowFriends(false);
        setActiveConvId(null);
        setMessages([]);
        setStoryGroups([]);
        setActiveStoryAuthorId(null);
        setViewedProfile(null);
        seededConvsRef.current = false;
        lastConvTimeRef.current = {};
        messageCacheRef.current = {};
      }
    });
  }, []);

  // Clock tick for online -> last seen transition
  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), 25_000);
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
    const unsubOpen = desktopBridge.onOpenConversation((convId) => setActiveConvId(convId));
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

  // Real-time presence heartbeat while signed in & profile exists
  useEffect(() => {
    if (!authUser || !profile) return;
    touchLastSeen();
    setPresence(true);
    const id = window.setInterval(() => {
      if (document.visibilityState === "visible") setPresence(true);
    }, 35_000);

    const onUnload = () => {
      setPresence(false);
    };
    window.addEventListener("beforeunload", onUnload);
    return () => {
      clearInterval(id);
      window.removeEventListener("beforeunload", onUnload);
    };
  }, [authUser?.uid, profile?.userId]);

  // Conversations listener + native desktop notifications for incoming messages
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
            const windowHidden = document.visibilityState !== "visible" || !document.hasFocus();
            if (
              isIncoming &&
              settings.notificationsEnabled &&
              (windowHidden || activeConvRef.current !== c.id)
            ) {
              const peer = peerOf(c, authUser.uid);
              desktopBridge.showNotification({
                conversationId: c.id,
                title: peer.displayName || `@${peer.username}`,
                body: c.lastMessagePreview || "New message"
              });
            }
          });
        }
        setConversations(list);
      },
      (msg) => showToast(msg)
    );
  }, [authUser?.uid, profile?.userId, settings.notificationsEnabled]);

  // Friendships listener (mutual friends + incoming/outgoing requests)
  useEffect(() => {
    if (!authUser || !profile) {
      setFriendships([]);
      return;
    }
    return observeFriendships(authUser.uid, (list) => setFriendships(list));
  }, [authUser?.uid, profile?.userId]);

  // Peer presence listeners (conversations + mutual friends)
  useEffect(() => {
    if (!authUser) return;
    const peerUids = Array.from(
      new Set([
        ...conversations.map((c) => peerOf(c, authUser.uid).uid),
        ...friendships.filter((f) => f.status === "ACCEPTED").map((f) => friendshipPeer(f, authUser.uid).uid)
      ].filter(Boolean))
    ).slice(0, 25);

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
    friendships.map((f) => `${f.id}:${f.status}`).join(",")
  ]);

  // Active conversation messages listener + instant cache + unread/notification auto-clear
  useEffect(() => {
    if (!authUser || !activeConvId) {
      setMessages([]);
      return;
    }
    const cached = messageCacheRef.current[activeConvId];
    setMessages(cached ?? []);
    desktopBridge.dismissNotification(activeConvId).catch(() => {});
    clearConversationUnread(activeConvId).catch(() => {});

    return observeMessages(
      activeConvId,
      authUser.uid,
      (list) => {
        messageCacheRef.current[activeConvId] = list;
        setMessages(list);
        desktopBridge.dismissNotification(activeConvId).catch(() => {});
        markMessagesRead(activeConvId, list).catch(() => {});
      },
      (msg) => showToast(msg)
    );
  }, [authUser?.uid, activeConvId]);

  // Active 24h stories listener strictly for self + mutual friends
  const mutualFriendUidsKey = authUser
    ? friendships
        .filter((f) => f.status === "ACCEPTED")
        .map((f) => friendshipPeer(f, authUser.uid).uid)
        .filter(Boolean)
        .sort()
        .join(",")
    : "";

  useEffect(() => {
    if (!authUser || !profile) {
      setStoryGroups([]);
      return;
    }
    purgeMyExpiredStories().catch(() => {});
    const mutualUids = mutualFriendUidsKey ? mutualFriendUidsKey.split(",") : [];
    return observeActiveStories(
      authUser.uid,
      mutualUids,
      (groups) => setStoryGroups(groups),
      (msg) => showToast(msg)
    );
  }, [authUser?.uid, profile?.userId, mutualFriendUidsKey]);

  // Audio-only WebRTC voice call controller & incoming call listener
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

  const activeConv = conversations.find((c) => c.id === activeConvId) || null;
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
            storyGroups={storyGroups}
            activeConversationId={activeConvId}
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
                setActiveConvId(convId);
              } catch (err) {
                showToast(friendlyFirestoreMessage(err, "conversations"));
              }
            }}
            onSelectConversation={setActiveConvId}
            onOpenSettings={() => setShowSettings(true)}
            onViewProfile={(target) => setViewedProfile(target)}
            onAddStory={() => setShowCreateStory(true)}
            onOpenStoryGroup={(group) => setActiveStoryAuthorId(group.authorId)}
            onSendText={async (text) => {
              if (!activeConv) return;
              await sendTextMessage(activeConv, profile, text);
            }}
            onSendImage={async (payload) => {
              if (!activeConv) return;
              await sendImageMessage(activeConv, profile, payload);
            }}
            onSendVideo={async (payload) => {
              if (!activeConv) return;
              await sendVideoMessage(activeConv, profile, payload);
            }}
            onSendVoice={async (b64, dur, wf) => {
              if (!activeConv) return;
              await sendVoiceMessage(activeConv, profile, b64, dur, wf);
            }}
            onDeleteMessage={async (msgId) => {
              if (!activeConvId) return;
              try {
                await deleteMessage(activeConvId, msgId);
              } catch (err) {
                showToast(friendlyFirestoreMessage(err, `conversations/${activeConvId}/messages`));
              }
            }}
            onStartVoiceCall={(conv) => {
              callControllerRef.current?.startOutgoingCall(profile, conv);
            }}
            callActive={callState.phase !== "idle"}
            onNotify={showToast}
            onSignOut={handleSignOut}
          />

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
                  ? { ...viewedProfile, email: viewedProfile.email || profile.email || authUser.email || undefined }
                  : viewedProfile
              }
              presence={presenceMap[viewedProfile.userId]}
              nowMs={nowMs}
              mutualFriendsCount={friendships.filter((f) => f.status === "ACCEPTED").length}
              pendingFriendRequestsCount={
                friendships.filter((f) => f.status === "PENDING" && f.recipientId === profile.userId).length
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
                        setActiveConvId(convId);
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
                  setActiveConvId(convId);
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

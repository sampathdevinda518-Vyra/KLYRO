import React, { useEffect, useState } from "react";
import {
  MatChatBubble,
  MatClose,
  MatContentCopy,
  MatEmail,
  MatGroups,
  MatPersonAdd,
  MatSchedule
} from "./MaterialIcons";
import { Avatar } from "./Avatar";
import { desktopBridge } from "../services/desktopBridge";
import {
  formatPresenceLabel,
  isEffectivelyOnline,
  type UserPresence,
  type ViewedUserProfile
} from "../types";

export type ProfileFriendState = "NONE" | "OUTGOING_PENDING" | "INCOMING_PENDING" | "ACCEPTED";

interface ProfileModalProps {
  profile: ViewedUserProfile;
  presence?: UserPresence;
  nowMs: number;
  mutualFriendsCount?: number;
  pendingFriendRequestsCount?: number;
  friendState?: ProfileFriendState;
  onAddFriend?: () => void;
  onConfirmFriend?: () => void;
  onOpenFriends?: () => void;
  onMessage?: () => void;
  onNotify?: (msg: string) => void;
  onClose: () => void;
}

export const ProfileModal: React.FC<ProfileModalProps> = ({
  profile,
  presence,
  nowMs,
  mutualFriendsCount = 0,
  pendingFriendRequestsCount = 0,
  friendState = "ACCEPTED",
  onAddFriend,
  onConfirmFriend,
  onOpenFriends,
  onMessage,
  onNotify,
  onClose
}) => {
  const [zoomPhoto, setZoomPhoto] = useState(false);

  useEffect(() => {
    desktopBridge.setContentProtection(zoomPhoto);
    return () => {
      desktopBridge.setContentProtection(false);
    };
  }, [zoomPhoto]);
  const copyUsername = () => {
    const tag = `@${profile.username}`;
    navigator.clipboard?.writeText(tag).catch(() => {});
    onNotify?.(`Copied ${tag}`);
  };
  const online = isEffectivelyOnline(presence, nowMs);
  const presenceLabel = profile.isMe
    ? "Online (You)"
    : presence
      ? formatPresenceLabel(presence, nowMs)
      : "Offline";

  const safePhoto =
    profile.photoUrl &&
    (profile.photoUrl.startsWith("data:image/") || profile.photoUrl.startsWith("https://"))
      ? profile.photoUrl
      : undefined;

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal-card profile-modal-card"
        onClick={(e) => e.stopPropagation()}
        style={{ maxWidth: 380, alignItems: "center", textAlign: "center" }}
      >
        <div
          style={{
            width: "100%",
            display: "flex",
            justifyContent: "space-between",
            alignItems: "center"
          }}
        >
          <span style={{ fontSize: 13, fontWeight: 600, color: "#A1A1AA" }}>Profile</span>
          <button
            type="button"
            className="icon-btn"
            onClick={onClose}
            aria-label="Close profile"
          >
            <MatClose size={18} />
          </button>
        </div>

        <button
          type="button"
          className="profile-avatar-btn"
          onClick={() => safePhoto && setZoomPhoto(true)}
          style={{ cursor: safePhoto ? "zoom-in" : "default" }}
          aria-label={safePhoto ? "View profile photo full size" : profile.displayName}
        >
          <Avatar
            initials={profile.avatarInitials}
            photoUrl={profile.photoUrl}
            size={104}
            accent
            showOnlineDot={!profile.isMe}
            isOnline={online}
          />
        </button>

        <div>
          <h2 style={{ margin: 0, fontSize: 21, fontWeight: 700 }}>{profile.displayName}</h2>
          <button
            type="button"
            onClick={copyUsername}
            title="Click to copy username"
            style={{
              display: "inline-flex",
              alignItems: "center",
              gap: 5,
              marginTop: 4,
              padding: "3px 10px",
              borderRadius: 999,
              border: "none",
              background: "rgba(252,165,165,0.08)",
              color: "#FCA5A5",
              fontSize: 13.5,
              cursor: "pointer"
            }}
          >
            <span>@{profile.username}</span>
            <MatContentCopy size={13} color="#FCA5A5" />
          </button>
        </div>

        <div
          style={{
            display: "inline-flex",
            alignItems: "center",
            gap: 6,
            padding: "6px 12px",
            borderRadius: 999,
            background: online || profile.isMe ? "rgba(34,197,94,0.14)" : "rgba(255,255,255,0.06)",
            border: `1px solid ${online || profile.isMe ? "rgba(34,197,94,0.35)" : "rgba(255,255,255,0.08)"}`,
            color: online || profile.isMe ? "#4ADE80" : "#A1A1AA",
            fontSize: 12.5,
            fontWeight: 500
          }}
        >
          <span
            style={{
              width: 8,
              height: 8,
              borderRadius: "50%",
              background: online || profile.isMe ? "#22C55E" : "#71717A"
            }}
          />
          {presenceLabel}
        </div>

        {profile.isMe && profile.email && (
          <div
            style={{
              width: "100%",
              display: "flex",
              alignItems: "center",
              justifyContent: "center",
              gap: 7,
              padding: "12px 14px",
              borderRadius: 14,
              background: "rgba(255,255,255,0.03)",
              border: "1px solid var(--border)",
              color: "#A1A1AA",
              fontSize: 12.5,
              wordBreak: "break-all"
            }}
          >
            <MatEmail size={14} color="#FCA5A5" style={{ flexShrink: 0 }} />
            <span style={{ color: "#F4F4F5" }}>{profile.email}</span>
          </div>
        )}

        {profile.isMe && onOpenFriends && (
          <button
            type="button"
            className="btn btn-outline"
            style={{ width: "100%", justifyContent: "space-between", padding: "0 16px" }}
            onClick={() => {
              onClose();
              onOpenFriends();
            }}
          >
            <span style={{ display: "inline-flex", alignItems: "center", gap: 8 }}>
              <MatGroups size={17} color="#FCA5A5" />
              <span>Friends &amp; Requests ({mutualFriendsCount})</span>
            </span>
            {pendingFriendRequestsCount > 0 && (
              <span
                style={{
                  minWidth: 22,
                  height: 22,
                  padding: "0 7px",
                  borderRadius: 999,
                  background: "#EF4444",
                  color: "#fff",
                  fontSize: 11.5,
                  fontWeight: 700,
                  display: "inline-flex",
                  alignItems: "center",
                  justifyContent: "center"
                }}
              >
                {pendingFriendRequestsCount > 99 ? "99+" : pendingFriendRequestsCount}
              </span>
            )}
          </button>
        )}

        {!profile.isMe && friendState === "NONE" && onAddFriend && (
          <button
            type="button"
            className="btn btn-outline"
            style={{
              width: "100%",
              borderColor: "rgba(242,15,22,0.65)",
              color: "#FCA5A5"
            }}
            onClick={onAddFriend}
          >
            <MatPersonAdd size={17} color="#FCA5A5" />
            Add Friend
          </button>
        )}

        {!profile.isMe && friendState === "OUTGOING_PENDING" && (
          <div
            style={{
              width: "100%",
              height: 44,
              borderRadius: 12,
              display: "inline-flex",
              alignItems: "center",
              justifyContent: "center",
              gap: 7,
              background: "rgba(255,255,255,0.06)",
              border: "1px solid var(--border)",
              color: "#A1A1AA",
              fontSize: 13.5,
              fontWeight: 500
            }}
          >
            <MatSchedule size={16} color="#A1A1AA" />
            Request Sent
          </div>
        )}

        {!profile.isMe && friendState === "INCOMING_PENDING" && onConfirmFriend && (
          <button
            type="button"
            className="btn btn-primary"
            style={{
              width: "100%",
              background: "#22C55E",
              borderColor: "#22C55E"
            }}
            onClick={onConfirmFriend}
          >
            <MatPersonAdd size={17} color="#ffffff" />
            Confirm Friend
          </button>
        )}

        {!profile.isMe && onMessage && (
          <button
            type="button"
            className="btn btn-primary"
            style={{ width: "100%" }}
            onClick={() => {
              onClose();
              onMessage();
            }}
          >
            <MatChatBubble size={17} />
            Send Message
          </button>
        )}
      </div>

      {zoomPhoto && safePhoto && (
        <div
          className="modal-backdrop"
          style={{ background: "rgba(0,0,0,0.94)", zIndex: 80, userSelect: "none" }}
          onContextMenu={(e) => e.preventDefault()}
          onClick={(e) => {
            e.stopPropagation();
            setZoomPhoto(false);
          }}
        >
          <img
            src={safePhoto}
            alt={profile.displayName}
            className="lightbox-img-crisp"
            draggable={false}
            onContextMenu={(e) => e.preventDefault()}
            onDragStart={(e) => e.preventDefault()}
            style={{ userSelect: "none", WebkitUserDrag: "none" } as React.CSSProperties}
            onClick={(e) => e.stopPropagation()}
          />
          <button
            type="button"
            className="icon-btn"
            style={{ position: "fixed", top: 18, right: 18, background: "rgba(0,0,0,0.65)" }}
            onClick={(e) => {
              e.stopPropagation();
              setZoomPhoto(false);
            }}
            aria-label="Close photo"
          >
            <MatClose size={22} color="#fff" />
          </button>
        </div>
      )}
    </div>
  );
};

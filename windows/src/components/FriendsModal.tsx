import React, { useState } from "react";
import { Check, MessageCircle, Search, UserMinus, UserPlus, X } from "lucide-react";
import { Avatar } from "./Avatar";
import {
  friendshipPeer,
  isEffectivelyOnline,
  type DirectoryEntry,
  type Friendship,
  type UserPresence,
  type UserProfile
} from "../types";

interface FriendsModalProps {
  me: UserProfile;
  friendships: Friendship[];
  presenceMap: Record<string, UserPresence>;
  nowMs: number;
  onLookupUsername: (rawUsername: string) => Promise<DirectoryEntry | null>;
  onSendRequest: (peer: DirectoryEntry) => Promise<void>;
  onAcceptRequest: (pairId: string) => Promise<void>;
  onDeclineOrRemove: (pairId: string, toastMsg: string) => Promise<void>;
  onMessageFriend: (peer: DirectoryEntry) => Promise<void>;
  onClose: () => void;
}

export const FriendsModal: React.FC<FriendsModalProps> = ({
  me,
  friendships,
  presenceMap,
  nowMs,
  onLookupUsername,
  onSendRequest,
  onAcceptRequest,
  onDeclineOrRemove,
  onMessageFriend,
  onClose
}) => {
  const [query, setQuery] = useState("");
  const [searching, setSearching] = useState(false);
  const [found, setFound] = useState<DirectoryEntry | null>(null);
  const [note, setNote] = useState<string | null>(null);

  const mutual = friendships.filter((f) => f.status === "ACCEPTED");
  const incoming = friendships.filter((f) => f.status === "PENDING" && f.recipientId === me.userId);
  const outgoing = friendships.filter((f) => f.status === "PENDING" && f.requesterId === me.userId);

  const doSearch = async (e: React.FormEvent) => {
    e.preventDefault();
    const raw = query.trim();
    if (!raw) return;
    setSearching(true);
    setFound(null);
    setNote(null);
    try {
      const entry = await onLookupUsername(raw);
      if (!entry) setNote(`No user found for @${raw.replace(/^@+/, "")}.`);
      else setFound(entry);
    } catch (err) {
      setNote(err instanceof Error ? err.message : "Lookup failed.");
    } finally {
      setSearching(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal-card"
        onClick={(e) => e.stopPropagation()}
        style={{ maxWidth: 460, maxHeight: "86vh", overflowY: "auto" }}
      >
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <div>
            <h3 style={{ margin: 0, fontSize: 18 }}>Friends &amp; Requests</h3>
            <div style={{ fontSize: 12, color: "#A1A1AA", marginTop: 2 }}>
              Mutual friends can see each other&apos;s 24h stories
            </div>
          </div>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close friends">
            <X size={18} />
          </button>
        </div>

        <form className="search-box" onSubmit={doSearch} style={{ marginTop: 4 }}>
          <Search size={16} color="#A1A1AA" />
          <input
            value={query}
            onChange={(e) => {
              const v = e.target.value.replace(/\s+/g, "").slice(0, 25);
              setQuery(v);
              if (!v) {
                setFound(null);
                setNote(null);
              }
            }}
            placeholder="Add friend by exact @username…"
          />
          <button
            type="submit"
            className="btn btn-primary"
            disabled={searching || !query.trim()}
            style={{ height: 32, padding: "0 12px", borderRadius: 999, fontSize: 12.5 }}
          >
            <UserPlus size={14} /> Find
          </button>
        </form>

        {note && <div style={{ fontSize: 12.5, color: "#FCA5A5" }}>{note}</div>}

        {found && (() => {
          const existing = friendships.find((f) => friendshipPeer(f, me.userId).uid === found.userId);
          return (
            <div
              className="glass-panel"
              style={{
                display: "flex",
                alignItems: "center",
                gap: 12,
                padding: 12,
                borderRadius: 14
              }}
            >
              <Avatar initials={found.avatarInitials} photoUrl={found.photoUrl} size={42} />
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontWeight: 600, fontSize: 14 }}>{found.displayName}</div>
                <div style={{ fontSize: 12, color: "#FCA5A5" }}>@{found.username}</div>
              </div>
              {found.userId === me.userId ? (
                <span style={{ fontSize: 12, color: "#71717A" }}>You</span>
              ) : existing?.status === "ACCEPTED" ? (
                <span style={{ fontSize: 12, color: "#22C55E", fontWeight: 600 }}>Friends</span>
              ) : existing?.status === "PENDING" && existing.recipientId === me.userId ? (
                <button
                  type="button"
                  className="btn btn-primary"
                  style={{ height: 34, background: "#22C55E", borderColor: "#22C55E" }}
                  onClick={async () => {
                    await onAcceptRequest(existing.id);
                    setFound(null);
                    setQuery("");
                  }}
                >
                  Accept
                </button>
              ) : existing?.status === "PENDING" ? (
                <span style={{ fontSize: 12, color: "#A1A1AA" }}>Pending</span>
              ) : (
                <button
                  type="button"
                  className="btn btn-primary"
                  style={{ height: 34 }}
                  onClick={async () => {
                    await onSendRequest(found);
                    setFound(null);
                    setQuery("");
                  }}
                >
                  Add
                </button>
              )}
            </div>
          );
        })()}

        {incoming.length > 0 && (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div style={{ fontSize: 12.5, fontWeight: 600, color: "#FCA5A5" }}>
              Pending Requests ({incoming.length})
            </div>
            {incoming.map((req) => {
              const peer = friendshipPeer(req, me.userId);
              return (
                <div
                  key={req.id}
                  style={{
                    display: "flex",
                    flexDirection: "column",
                    gap: 10,
                    padding: 12,
                    borderRadius: 14,
                    background: "rgba(63,18,20,0.28)",
                    border: "1px solid rgba(239,68,68,0.4)"
                  }}
                >
                  <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
                    <Avatar initials={peer.initials} photoUrl={peer.photoUrl} size={42} />
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ fontWeight: 600, fontSize: 14 }}>{peer.displayName}</div>
                      <div style={{ fontSize: 12, color: "#A1A1AA" }}>
                        @{peer.username} wants to be friends
                      </div>
                    </div>
                  </div>
                  <div style={{ display: "flex", gap: 8 }}>
                    <button
                      type="button"
                      className="btn btn-primary"
                      style={{ flex: 1, height: 38, background: "#22C55E", borderColor: "#22C55E" }}
                      onClick={() => onAcceptRequest(req.id)}
                    >
                      <Check size={15} /> Accept
                    </button>
                    <button
                      type="button"
                      className="btn btn-outline"
                      style={{ flex: 1, height: 38, color: "#FCA5A5" }}
                      onClick={() => onDeclineOrRemove(req.id, "Request rejected.")}
                    >
                      <X size={15} /> Reject
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}

        {outgoing.length > 0 && (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div style={{ fontSize: 12.5, fontWeight: 600, color: "#A1A1AA" }}>
              Sent Requests ({outgoing.length})
            </div>
            {outgoing.map((req) => {
              const peer = friendshipPeer(req, me.userId);
              return (
                <div
                  key={req.id}
                  className="glass-panel"
                  style={{ display: "flex", alignItems: "center", gap: 10, padding: 10, borderRadius: 14 }}
                >
                  <Avatar initials={peer.initials} photoUrl={peer.photoUrl} size={38} />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ fontWeight: 600, fontSize: 13.5 }}>{peer.displayName}</div>
                    <div style={{ fontSize: 11.5, color: "#71717A" }}>
                      Waiting for @{peer.username} to accept
                    </div>
                  </div>
                  <button
                    type="button"
                    className="btn btn-outline"
                    style={{ height: 32, padding: "0 12px", fontSize: 12, color: "#FCA5A5" }}
                    onClick={() => onDeclineOrRemove(req.id, "Request cancelled.")}
                  >
                    Cancel
                  </button>
                </div>
              );
            })}
          </div>
        )}

        <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
          <div style={{ fontSize: 12.5, fontWeight: 600, color: "#A1A1AA" }}>
            Mutual Friends ({mutual.length})
          </div>
          {mutual.length === 0 ? (
            <div
              style={{
                padding: 18,
                borderRadius: 14,
                background: "rgba(255,255,255,0.03)",
                border: "1px solid var(--border)",
                fontSize: 12.5,
                color: "#A1A1AA",
                textAlign: "center"
              }}
            >
              No mutual friends yet. Add someone by @username above — stories stay private until both accept.
            </div>
          ) : (
            mutual.map((fr) => {
              const peer = friendshipPeer(fr, me.userId);
              const online = isEffectivelyOnline(presenceMap[peer.uid], nowMs);
              return (
                <div
                  key={fr.id}
                  className="glass-panel"
                  style={{ display: "flex", alignItems: "center", gap: 10, padding: 10, borderRadius: 14 }}
                >
                  <Avatar
                    initials={peer.initials}
                    photoUrl={peer.photoUrl}
                    size={42}
                    showOnlineDot
                    isOnline={online}
                  />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ fontWeight: 600, fontSize: 14 }}>{peer.displayName}</div>
                    <div style={{ fontSize: 11.5, color: online ? "#22C55E" : "#A1A1AA" }}>
                      {online ? "Online · Mutual friend" : `@${peer.username} · Mutual friend`}
                    </div>
                  </div>
                  <button
                    type="button"
                    className="icon-btn"
                    title="Message friend"
                    aria-label="Message friend"
                    onClick={async () => {
                      await onMessageFriend({
                        docId: peer.username,
                        userId: peer.uid,
                        username: peer.username,
                        displayName: peer.displayName,
                        avatarInitials: peer.initials,
                        photoUrl: peer.photoUrl
                      });
                      onClose();
                    }}
                  >
                    <MessageCircle size={18} color="#FCA5A5" />
                  </button>
                  <button
                    type="button"
                    className="icon-btn"
                    title="Remove friend"
                    aria-label="Remove friend"
                    onClick={() => onDeclineOrRemove(fr.id, "Removed from friends.")}
                  >
                    <UserMinus size={17} color="#71717A" />
                  </button>
                </div>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
};

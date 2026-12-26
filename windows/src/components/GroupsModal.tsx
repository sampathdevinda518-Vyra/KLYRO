import React, { useRef, useState } from "react";
import { Camera, Check, Crown, LogOut, Search, Trash2, UserMinus, UserPlus, Users, X } from "lucide-react";
import { Avatar } from "./Avatar";
import { compressAvatarDataUrl } from "../services/mediaService";
import {
  friendshipPeer,
  isEffectivelyOnline,
  type DirectoryEntry,
  type Friendship,
  type GroupChat,
  type UserPresence,
  type UserProfile
} from "../types";

interface CreateGroupModalProps {
  me: UserProfile;
  friendships: Friendship[];
  onLookupUsername: (raw: string) => Promise<DirectoryEntry | null>;
  onCreate: (name: string, members: DirectoryEntry[], photoUrl: string | null) => Promise<void>;
  onClose: () => void;
}

export const CreateGroupModal: React.FC<CreateGroupModalProps> = ({
  me,
  friendships,
  onLookupUsername,
  onCreate,
  onClose
}) => {
  const fileRef = useRef<HTMLInputElement | null>(null);
  const [name, setName] = useState("");
  const [photoUrl, setPhotoUrl] = useState<string | null>(null);
  const [selected, setSelected] = useState<Record<string, DirectoryEntry>>({});
  const [searchInput, setSearchInput] = useState("");
  const [searching, setSearching] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const mutualFriends: DirectoryEntry[] = friendships
    .filter((f) => f.status === "ACCEPTED")
    .map((f) => {
      const p = friendshipPeer(f, me.userId);
      return {
        docId: p.username,
        userId: p.uid,
        username: p.username,
        displayName: p.displayName,
        avatarInitials: p.initials,
        photoUrl: p.photoUrl
      };
    });

  const toggleMember = (entry: DirectoryEntry) => {
    setSelected((prev) => {
      const next = { ...prev };
      if (next[entry.userId]) delete next[entry.userId];
      else next[entry.userId] = entry;
      return next;
    });
  };

  const handleAddByUsername = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!searchInput.trim()) return;
    setSearching(true);
    setError(null);
    try {
      const found = await onLookupUsername(searchInput);
      if (!found) {
        setError(`No user found with @${searchInput.replace(/^@+/, "")}.`);
      } else if (found.userId === me.userId) {
        setError("You are automatically included as group admin.");
      } else {
        setSelected((prev) => ({ ...prev, [found.userId]: found }));
        setSearchInput("");
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Lookup failed.");
    } finally {
      setSearching(false);
    }
  };

  const handlePickPhoto = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    try {
      const url = await compressAvatarDataUrl(file);
      setPhotoUrl(url);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not process photo.");
    }
  };

  const selectedList = Object.values(selected);

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()} style={{ maxWidth: 460 }}>
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <Users size={18} color="#FCA5A5" />
            <h3 style={{ margin: 0, fontSize: 18 }}>New Group</h3>
          </div>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close">
            <X size={18} />
          </button>
        </div>

        <input ref={fileRef} type="file" accept="image/*" hidden onChange={handlePickPhoto} />
        <div style={{ display: "flex", alignItems: "center", gap: 12 }}>
          <button
            type="button"
            className="profile-avatar-btn"
            onClick={() => fileRef.current?.click()}
            style={{ position: "relative", cursor: "pointer" }}
            title="Set group photo"
          >
            <Avatar initials={name.trim().slice(0, 2).toUpperCase() || "GR"} photoUrl={photoUrl || undefined} size={56} />
            <span
              style={{
                position: "absolute",
                right: -2,
                bottom: -2,
                width: 22,
                height: 22,
                borderRadius: "50%",
                background: "#EF4444",
                border: "2px solid #121214",
                display: "flex",
                alignItems: "center",
                justifyContent: "center"
              }}
            >
              <Camera size={11} color="#fff" />
            </span>
          </button>
          <input
            className="field-input"
            value={name}
            maxLength={60}
            onChange={(e) => setName(e.target.value)}
            placeholder="Group name (e.g. Squad, Family)"
            style={{ flex: 1 }}
          />
        </div>

        <form className="search-box" onSubmit={handleAddByUsername}>
          <Search size={15} color="#A1A1AA" />
          <input
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value.replace(/\s+/g, "").slice(0, 25))}
            placeholder="Add member by @username…"
          />
          <button
            type="submit"
            className="btn btn-primary"
            disabled={searching || !searchInput.trim()}
            style={{ height: 30, padding: "0 10px", fontSize: 12, borderRadius: 999 }}
          >
            <UserPlus size={13} /> Add
          </button>
        </form>

        {selectedList.length > 0 && (
          <div style={{ display: "flex", flexWrap: "wrap", gap: 6 }}>
            {selectedList.map((m) => (
              <button
                key={m.userId}
                type="button"
                className="group-member-chip"
                onClick={() => toggleMember(m)}
                title="Remove"
              >
                <span>{m.displayName}</span>
                <X size={12} />
              </button>
            ))}
          </div>
        )}

        {mutualFriends.length > 0 && (
          <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
            <div style={{ fontSize: 12, color: "#A1A1AA", fontWeight: 600 }}>Friends</div>
            <div style={{ maxHeight: 190, overflowY: "auto", display: "flex", flexDirection: "column", gap: 5 }}>
              {mutualFriends.map((f) => {
                const picked = Boolean(selected[f.userId]);
                return (
                  <button
                    key={f.userId}
                    type="button"
                    className={`conv-item ${picked ? "active" : ""}`}
                    style={{ padding: "8px 10px" }}
                    onClick={() => toggleMember(f)}
                  >
                    <Avatar initials={f.avatarInitials} photoUrl={f.photoUrl} size={34} />
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ fontSize: 13.5, fontWeight: 600 }}>{f.displayName}</div>
                      <div style={{ fontSize: 11.5, color: "#A1A1AA" }}>@{f.username}</div>
                    </div>
                    {picked && <Check size={16} color="#EF4444" />}
                  </button>
                );
              })}
            </div>
          </div>
        )}

        {error && <div style={{ color: "#FCA5A5", fontSize: 12.5 }}>{error}</div>}

        <button
          type="button"
          className="btn btn-primary"
          disabled={!name.trim() || saving}
          onClick={async () => {
            setSaving(true);
            setError(null);
            try {
              await onCreate(name.trim(), selectedList, photoUrl);
              onClose();
            } catch (err) {
              setError(err instanceof Error ? err.message : "Could not create group.");
            } finally {
              setSaving(false);
            }
          }}
        >
          {saving ? "Creating…" : `Create Group (${selectedList.length + 1})`}
        </button>
      </div>
    </div>
  );
};

interface GroupInfoModalProps {
  group: GroupChat;
  me: UserProfile;
  presenceMap: Record<string, UserPresence>;
  nowMs: number;
  onLookupUsername: (raw: string) => Promise<DirectoryEntry | null>;
  onRename: (name: string, photoUrl?: string | null) => Promise<void>;
  onAddMember: (entry: DirectoryEntry) => Promise<void>;
  onRemoveMember: (uid: string) => Promise<void>;
  onLeave: () => Promise<void>;
  onDelete: () => Promise<void>;
  onClose: () => void;
}

export const GroupInfoModal: React.FC<GroupInfoModalProps> = ({
  group,
  me,
  presenceMap,
  nowMs,
  onLookupUsername,
  onRename,
  onAddMember,
  onRemoveMember,
  onLeave,
  onDelete,
  onClose
}) => {
  const isAdmin = group.adminId === me.userId;
  const [name, setName] = useState(group.name);
  const [addInput, setAddInput] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const fileRef = useRef<HTMLInputElement | null>(null);

  const members = group.memberUids
    .map((uid) => group.members[uid])
    .filter(Boolean);

  const handlePhotoChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    setBusy(true);
    setError(null);
    try {
      const dataUrl = await compressAvatarDataUrl(file);
      await onRename(name.trim() || group.name, dataUrl);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not update photo.");
    } finally {
      setBusy(false);
    }
  };

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!addInput.trim()) return;
    setBusy(true);
    setError(null);
    try {
      const entry = await onLookupUsername(addInput);
      if (!entry) {
        setError(`No user found with @${addInput.replace(/^@+/, "")}.`);
      } else {
        await onAddMember(entry);
        setAddInput("");
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not add member.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()} style={{ maxWidth: 460 }}>
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <h3 style={{ margin: 0, fontSize: 18 }}>Group Info</h3>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close">
            <X size={18} />
          </button>
        </div>

        <div style={{ display: "flex", flexDirection: "column", alignItems: "center", gap: 8 }}>
          <input ref={fileRef} type="file" accept="image/*" hidden onChange={handlePhotoChange} />
          <div style={{ position: "relative" }}>
            <Avatar initials={group.initials} photoUrl={group.photoUrl} size={68} />
            {isAdmin && (
              <button
                type="button"
                onClick={() => fileRef.current?.click()}
                style={{
                  position: "absolute",
                  right: -2,
                  bottom: -2,
                  width: 26,
                  height: 26,
                  borderRadius: "50%",
                  background: "#EF4444",
                  border: "2px solid #121214",
                  display: "flex",
                  alignItems: "center",
                  justifyContent: "center",
                  cursor: "pointer"
                }}
                title="Change group photo"
              >
                <Camera size={13} color="#fff" />
              </button>
            )}
          </div>
          <div style={{ fontSize: 12.5, color: "#A1A1AA" }}>
            {members.length} {members.length === 1 ? "member" : "members"}
          </div>
        </div>

        {isAdmin && (
          <>
            <div style={{ display: "flex", gap: 8 }}>
              <input
                className="field-input"
                value={name}
                maxLength={60}
                onChange={(e) => setName(e.target.value)}
              />
              <button
                type="button"
                className="btn btn-primary"
                disabled={busy || !name.trim() || name.trim() === group.name}
                onClick={async () => {
                  setBusy(true);
                  setError(null);
                  try {
                    await onRename(name.trim());
                  } catch (err) {
                    setError(err instanceof Error ? err.message : "Could not rename group.");
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                Save
              </button>
            </div>

            <form className="search-box" onSubmit={handleAdd}>
              <Search size={15} color="#A1A1AA" />
              <input
                value={addInput}
                onChange={(e) => setAddInput(e.target.value.replace(/\s+/g, "").slice(0, 25))}
                placeholder="Add member by @username…"
              />
              <button
                type="submit"
                className="btn btn-primary"
                disabled={busy || !addInput.trim()}
                style={{ height: 30, padding: "0 10px", fontSize: 12, borderRadius: 999 }}
              >
                <UserPlus size={13} /> Add
              </button>
            </form>
          </>
        )}

        <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
          <div style={{ fontSize: 12, color: "#A1A1AA", fontWeight: 600 }}>Members</div>
          <div style={{ maxHeight: 220, overflowY: "auto", display: "flex", flexDirection: "column", gap: 6 }}>
            {members.map((m) => {
              const online = m.userId === me.userId || isEffectivelyOnline(presenceMap[m.userId], nowMs);
              const memberIsAdmin = m.userId === group.adminId;
              return (
                <div
                  key={m.userId}
                  className="glass-panel"
                  style={{
                    display: "flex",
                    alignItems: "center",
                    gap: 10,
                    padding: "8px 10px",
                    borderRadius: 12
                  }}
                >
                  <Avatar initials={m.initials} photoUrl={m.photoUrl} size={36} online={online} />
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ display: "flex", alignItems: "center", gap: 5, fontSize: 13.5, fontWeight: 600 }}>
                      <span style={{ overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                        {m.userId === me.userId ? "You" : m.displayName}
                      </span>
                      {memberIsAdmin && <Crown size={13} color="#FACC15" />}
                    </div>
                    <div style={{ fontSize: 11.5, color: "#A1A1AA" }}>@{m.username}</div>
                  </div>
                  {isAdmin && m.userId !== me.userId && (
                    <button
                      type="button"
                      className="icon-btn"
                      disabled={busy}
                      onClick={async () => {
                        setBusy(true);
                        try {
                          await onRemoveMember(m.userId);
                        } catch (err) {
                          setError(err instanceof Error ? err.message : "Could not remove member.");
                        } finally {
                          setBusy(false);
                        }
                      }}
                      title="Remove member"
                    >
                      <UserMinus size={15} color="#FCA5A5" />
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        </div>

        {error && <div style={{ color: "#FCA5A5", fontSize: 12.5 }}>{error}</div>}

        {isAdmin ? (
          confirmDelete ? (
            <div style={{ display: "flex", gap: 8 }}>
              <button
                type="button"
                className="btn btn-outline"
                style={{ flex: 1 }}
                onClick={() => setConfirmDelete(false)}
              >
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-primary"
                style={{ flex: 1 }}
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    await onDelete();
                    onClose();
                  } catch (err) {
                    setError(err instanceof Error ? err.message : "Could not delete group.");
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                <Trash2 size={15} /> Confirm Delete
              </button>
            </div>
          ) : (
            <button
              type="button"
              className="btn btn-outline"
              style={{ color: "#FCA5A5", borderColor: "rgba(239,68,68,0.4)" }}
              onClick={() => setConfirmDelete(true)}
            >
              <Trash2 size={15} /> Delete Group
            </button>
          )
        ) : (
          <button
            type="button"
            className="btn btn-outline"
            style={{ color: "#FCA5A5", borderColor: "rgba(239,68,68,0.4)" }}
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              try {
                await onLeave();
                onClose();
              } catch (err) {
                setError(err instanceof Error ? err.message : "Could not leave group.");
              } finally {
                setBusy(false);
              }
            }}
          >
            <LogOut size={15} /> Leave Group
          </button>
        )}
      </div>
    </div>
  );
};

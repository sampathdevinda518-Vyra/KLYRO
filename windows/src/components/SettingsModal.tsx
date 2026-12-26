import React, { useEffect, useRef, useState } from "react";
import {
  Camera,
  Check,
  Cloud,
  Copy,
  Download,
  Info,
  Lock,
  LogOut,
  Mail,
  RefreshCw,
  Shield,
  Trash2,
  Volume2,
  X
} from "lucide-react";
import { Avatar } from "./Avatar";
import { auth } from "../firebase";
import { compressAvatarDataUrl } from "../services/mediaService";
import { desktopBridge } from "../services/desktopBridge";
import {
  getSoundPrefs,
  playMessageChime,
  previewCallRingtone,
  setSoundPrefs,
  type SoundPrefs
} from "../services/soundService";
import {
  isValidUsername,
  normalizeUsername,
  type PublicDesktopSettings,
  type UpdateStatusPayload,
  type UserProfile,
  type VisualMode
} from "../types";

const RULES_SNIPPET = `rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{userId} {
      allow get, create, update: if request.auth != null && request.auth.uid == userId;
    }
    match /directory/{username} {
      allow get: if request.auth != null;
      allow create, update, delete: if request.auth != null;
    }
    match /presence/{userId} {
      allow get: if request.auth != null;
      allow create, update: if request.auth != null && request.auth.uid == userId;
    }
    match /conversations/{conversationId} {
      allow get: if request.auth != null && (resource == null || request.auth.uid in resource.data.participantUids);
      allow list: if request.auth != null && request.auth.uid in resource.data.participantUids;
      allow create, update: if request.auth != null;
      match /messages/{messageId} {
        allow get, list: if request.auth != null && request.auth.uid in resource.data.participantUids;
        allow create: if request.auth != null && request.resource.data.senderId == request.auth.uid;
        allow delete: if request.auth != null && resource.data.senderId == request.auth.uid;
      }
    }
  }
}`;

interface SettingsModalProps {
  profile: UserProfile;
  settings: PublicDesktopSettings;
  onClose: () => void;
  onSaveProfile: (displayName: string, username: string) => Promise<void>;
  onUploadPhoto: (dataUrl: string) => Promise<void>;
  onRemovePhoto: () => Promise<void>;
  onUpdateSettings: (patch: Partial<PublicDesktopSettings>) => Promise<void>;
  onSetPin: (pin: string) => Promise<void>;
  onRemovePin: (currentPin: string) => Promise<boolean>;
  onNotify: (msg: string) => void;
  onSignOut: () => void;
}

export const SettingsModal: React.FC<SettingsModalProps> = ({
  profile,
  settings,
  onClose,
  onSaveProfile,
  onUploadPhoto,
  onRemovePhoto,
  onUpdateSettings,
  onSetPin,
  onRemovePin,
  onNotify,
  onSignOut
}) => {
  const fileRef = useRef<HTMLInputElement | null>(null);
  const [displayName, setDisplayName] = useState(profile.displayName);
  const [username, setUsername] = useState(profile.username);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [pinInput, setPinInput] = useState("");
  const [showRules, setShowRules] = useState(false);
  const [showAbout, setShowAbout] = useState(false);
  const [soundPrefs, setSoundPrefsState] = useState<SoundPrefs>(() => getSoundPrefs());
  const [updateState, setUpdateState] = useState<UpdateStatusPayload>({
    status: "idle",
    currentVersion: "1.0.0"
  });

  useEffect(() => {
    let mounted = true;
    desktopBridge.getAppVersion().then((ver) => {
      if (mounted && ver) {
        setUpdateState((prev) => ({ ...prev, currentVersion: ver }));
      }
    });
    const unsub = desktopBridge.onUpdateStatus((payload) => {
      if (mounted) setUpdateState(payload);
    });
    return () => {
      mounted = false;
      unsub();
    };
  }, []);

  const cleanUser = normalizeUsername(username);
  const valid = displayName.trim().length > 0 && isValidUsername(cleanUser);
  const changed = displayName.trim() !== profile.displayName || cleanUser !== profile.username;

  const handleAvatarFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    setSaving(true);
    setError(null);
    try {
      const dataUrl = await compressAvatarDataUrl(file);
      await onUploadPhoto(dataUrl);
      onNotify("Profile photo updated and synced to Android!");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not upload profile photo.");
    } finally {
      setSaving(false);
    }
  };

  const visualModes: { id: VisualMode; label: string; desc: string }[] = [
    { id: "PERFORMANCE", label: "Performance", desc: "Flat obsidian, zero blur or animations" },
    { id: "BALANCED", label: "Balanced", desc: "Subtle crimson glow & light glass panels" },
    { id: "APPEARANCE", label: "Appearance", desc: "Animated dynamic crimson glow & rich glass" }
  ];

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <h3 style={{ margin: 0, fontSize: 18 }}>Profile &amp; Settings</h3>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="Close settings">
            <X size={18} />
          </button>
        </div>

        {/* Profile Identity */}
        <div style={{ display: "flex", alignItems: "center", gap: 14 }}>
          <Avatar initials={profile.avatarInitials} photoUrl={profile.photoUrl} size={60} />
          <div style={{ flex: 1, minWidth: 0 }}>
            <div style={{ fontSize: 17, fontWeight: 700 }}>{profile.displayName}</div>
            <div style={{ fontSize: 13, color: "#FCA5A5" }}>@{profile.username}</div>
            {(profile.email || auth?.currentUser?.email) && (
              <div
                style={{
                  display: "flex",
                  alignItems: "center",
                  gap: 5,
                  fontSize: 12,
                  color: "#A1A1AA",
                  marginTop: 2,
                  wordBreak: "break-all"
                }}
              >
                <Mail size={12} color="#FCA5A5" style={{ flexShrink: 0 }} />
                <span>{profile.email || auth?.currentUser?.email}</span>
              </div>
            )}
          </div>
        </div>

        <input
          ref={fileRef}
          type="file"
          accept="image/*"
          hidden
          onChange={handleAvatarFile}
        />
        <div style={{ display: "flex", gap: 8 }}>
          <button
            type="button"
            className="btn btn-outline"
            disabled={saving}
            onClick={() => fileRef.current?.click()}
            style={{ flex: 1 }}
          >
            <Camera size={16} />
            {profile.photoUrl ? "Change Photo" : "Upload Photo"}
          </button>
          {profile.photoUrl && (
            <button
              type="button"
              className="btn btn-outline"
              disabled={saving}
              onClick={async () => {
                setSaving(true);
                await onRemovePhoto();
                setSaving(false);
                onNotify("Profile photo removed.");
              }}
            >
              <Trash2 size={16} />
              Remove
            </button>
          )}
        </div>

        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 8,
            padding: "9px 12px",
            borderRadius: 12,
            background: "rgba(34,197,94,0.1)",
            border: "1px solid rgba(34,197,94,0.28)",
            fontSize: 12.5
          }}
        >
          <Cloud size={16} color="#22C55E" />
          <span>Synced in real time with KLYRO Android · Shared Cloud Firestore</span>
        </div>

        {/* Edit Profile */}
        <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
          <label style={{ fontSize: 12.5, color: "#A1A1AA" }}>Display Name</label>
          <input
            className="field-input"
            value={displayName}
            maxLength={50}
            onChange={(e) => setDisplayName(e.target.value)}
          />
          <label style={{ fontSize: 12.5, color: "#A1A1AA" }}>Username</label>
          <input
            className="field-input"
            value={username}
            maxLength={24}
            onChange={(e) => setUsername(e.target.value.toLowerCase().replace(/[^a-z0-9_]/g, ""))}
          />
          {error && <div style={{ color: "#FCA5A5", fontSize: 12.5 }}>{error}</div>}
          <button
            type="button"
            className="btn btn-primary"
            disabled={!valid || !changed || saving}
            onClick={async () => {
              setSaving(true);
              setError(null);
              try {
                await onSaveProfile(displayName.trim(), cleanUser);
                onNotify("Profile saved.");
              } catch (err) {
                setError(err instanceof Error ? err.message : "Could not save profile.");
              } finally {
                setSaving(false);
              }
            }}
          >
            Save Profile Changes
          </button>
        </div>

        {/* Visual Mode */}
        <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
          <div style={{ fontSize: 13.5, fontWeight: 600 }}>Visual &amp; Performance Mode</div>
          {visualModes.map((m) => {
            const active = settings.visualMode === m.id;
            return (
              <button
                key={m.id}
                type="button"
                onClick={() => onUpdateSettings({ visualMode: m.id })}
                className="toggle-row"
                style={{
                  cursor: "pointer",
                  textAlign: "left",
                  borderColor: active ? "#EF4444" : "var(--border)",
                  background: active ? "rgba(63,18,20,0.52)" : "rgba(255,255,255,0.02)"
                }}
              >
                <div>
                  <div style={{ fontSize: 13.5, fontWeight: 600, color: active ? "#FCA5A5" : "#F4F4F5" }}>
                    {m.label}
                  </div>
                  <div style={{ fontSize: 12, color: "#A1A1AA" }}>{m.desc}</div>
                </div>
                {active && <Check size={18} color="#EF4444" />}
              </button>
            );
          })}
        </div>

        {/* Windows Desktop Options */}
        <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
          <div style={{ fontSize: 13.5, fontWeight: 600 }}>Windows Desktop</div>
          <div className="toggle-row">
            <div>
              <div style={{ fontSize: 13.5 }}>Desktop Notifications</div>
              <div style={{ fontSize: 12, color: "#A1A1AA" }}>Alert on incoming messages</div>
            </div>
            <button
              type="button"
              className={`switch ${settings.notificationsEnabled ? "on" : ""}`}
              onClick={() =>
                onUpdateSettings({ notificationsEnabled: !settings.notificationsEnabled })
              }
              aria-label="Toggle desktop notifications"
            />
          </div>
          <div className="toggle-row">
            <div>
              <div style={{ fontSize: 13.5 }}>Minimize to System Tray</div>
              <div style={{ fontSize: 12, color: "#A1A1AA" }}>Keep listening when window closes</div>
            </div>
            <button
              type="button"
              className={`switch ${settings.minimizeToTray ? "on" : ""}`}
              onClick={() => onUpdateSettings({ minimizeToTray: !settings.minimizeToTray })}
              aria-label="Toggle minimize to tray"
            />
          </div>
          <div className="toggle-row">
            <div>
              <div style={{ fontSize: 13.5 }}>Start with Windows</div>
              <div style={{ fontSize: 12, color: "#A1A1AA" }}>Launch automatically on sign-in</div>
            </div>
            <button
              type="button"
              className={`switch ${settings.startWithWindows ? "on" : ""}`}
              onClick={() => onUpdateSettings({ startWithWindows: !settings.startWithWindows })}
              aria-label="Toggle start with Windows"
            />
          </div>
        </div>

        {/* Sounds & Ringtones */}
        <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 6, fontSize: 13.5, fontWeight: 600 }}>
            <Volume2 size={15} color="#FCA5A5" />
            Sounds &amp; Ringtones
          </div>
          <div className="toggle-row">
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ fontSize: 13.5 }}>Message Tone</div>
              <div style={{ fontSize: 12, color: "#A1A1AA" }}>Play KLYRO chime on new messages</div>
            </div>
            <button
              type="button"
              className="btn btn-outline"
              style={{ height: 30, padding: "0 10px", fontSize: 12 }}
              onClick={() => playMessageChime(true)}
            >
              Play
            </button>
            <button
              type="button"
              className={`switch ${soundPrefs.messageSoundEnabled ? "on" : ""}`}
              onClick={() =>
                setSoundPrefsState(
                  setSoundPrefs({ messageSoundEnabled: !soundPrefs.messageSoundEnabled })
                )
              }
              aria-label="Toggle message tone"
            />
          </div>
          <div className="toggle-row">
            <div style={{ flex: 1, minWidth: 0 }}>
              <div style={{ fontSize: 13.5 }}>Call Ringtone</div>
              <div style={{ fontSize: 12, color: "#A1A1AA" }}>Ring on incoming voice calls</div>
            </div>
            <button
              type="button"
              className="btn btn-outline"
              style={{ height: 30, padding: "0 10px", fontSize: 12 }}
              onClick={() => previewCallRingtone()}
            >
              Play
            </button>
            <button
              type="button"
              className={`switch ${soundPrefs.callRingtoneEnabled ? "on" : ""}`}
              onClick={() =>
                setSoundPrefsState(
                  setSoundPrefs({ callRingtoneEnabled: !soundPrefs.callRingtoneEnabled })
                )
              }
              aria-label="Toggle call ringtone"
            />
          </div>
        </div>

        {/* App Lock */}
        <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 6, fontSize: 13.5, fontWeight: 600 }}>
            <Lock size={15} color="#FCA5A5" />
            Desktop PIN Lock {settings.encryptionAvailable ? "(DPAPI Encrypted)" : ""}
          </div>
          <div style={{ display: "flex", gap: 8 }}>
            <input
              className="field-input"
              type="password"
              inputMode="numeric"
              maxLength={8}
              value={pinInput}
              onChange={(e) => setPinInput(e.target.value.replace(/\D/g, ""))}
              placeholder={settings.hasPin ? "Enter current PIN to remove" : "Set 4–8 digit PIN"}
            />
            {settings.hasPin ? (
              <button
                type="button"
                className="btn btn-outline"
                disabled={pinInput.length < 4}
                onClick={async () => {
                  const ok = await onRemovePin(pinInput);
                  if (ok) {
                    setPinInput("");
                    onNotify("Desktop PIN lock removed.");
                  } else {
                    setError("Current PIN is incorrect.");
                  }
                }}
              >
                Remove
              </button>
            ) : (
              <button
                type="button"
                className="btn btn-primary"
                disabled={pinInput.length < 4}
                onClick={async () => {
                  try {
                    await onSetPin(pinInput);
                    setPinInput("");
                    onNotify("Desktop PIN lock enabled.");
                  } catch (err) {
                    setError(err instanceof Error ? err.message : "Could not enable PIN.");
                  }
                }}
              >
                Enable
              </button>
            )}
          </div>
          <div style={{ fontSize: 11.5, color: "#71717A" }}>
            PIN is hashed with scrypt + random salt and encrypted with OS safeStorage. Optional native Windows Hello binding activates when compiled natively on Windows.
          </div>
        </div>

        {/* About KLYRO (Video only mounts & plays when About is opened) */}
        <button
          type="button"
          className="btn btn-outline"
          onClick={() => setShowAbout((v) => !v)}
        >
          <Info size={16} />
          {showAbout ? "Hide" : "About"} KLYRO
        </button>
        {showAbout && (
          <div
            style={{
              display: "flex",
              flexDirection: "column",
              alignItems: "center",
              gap: 10,
              padding: "12px 10px",
              borderRadius: 14,
              background: "rgba(255,255,255,0.03)",
              border: "1px solid var(--border)"
            }}
          >
            <video
              src="./assets/klyro_about_video.mp4"
              autoPlay
              loop
              playsInline
              disablePictureInPicture
              disableRemotePlayback
              controlsList="nodownload nofullscreen noremoteplayback noplaybackrate"
              tabIndex={-1}
              onContextMenu={(e) => e.preventDefault()}
              onPause={(e) => {
                const el = e.currentTarget;
                if (!el.ended) {
                  el.play().catch(() => {});
                }
              }}
              style={{
                width: "92%",
                aspectRatio: "1280 / 546",
                borderRadius: 14,
                background: "#000",
                border: "1px solid rgba(255,255,255,0.1)",
                display: "block",
                pointerEvents: "none",
                userSelect: "none",
                outline: "none"
              }}
            />
            <div style={{ fontSize: 12.5, color: "#A1A1AA", textAlign: "center", lineHeight: 1.45 }}>
              KLYRO is synced across Android &amp; Windows via Cloud Firestore. Messages, photos, videos, voice notes, and 24-hour mutual-friend stories are free with zero ads.
            </div>
          </div>
        )}

        {/* Security Rules reference + Updates */}
        <button
          type="button"
          className="btn btn-outline"
          onClick={() => setShowRules((v) => !v)}
        >
          <Shield size={16} />
          {showRules ? "Hide" : "View"} Shared Firestore Security Rules
        </button>
        {showRules && (
          <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <pre
              style={{
                margin: 0,
                padding: 10,
                borderRadius: 10,
                background: "#09090B",
                border: "1px solid var(--border)",
                fontSize: 11,
                overflowX: "auto",
                color: "#E4E4E7"
              }}
            >
              {RULES_SNIPPET}
            </pre>
            <button
              type="button"
              className="btn btn-outline"
              onClick={() => {
                navigator.clipboard.writeText(RULES_SNIPPET);
                onNotify("Firestore rules copied.");
              }}
            >
              <Copy size={15} /> Copy Rules Snippet
            </button>
          </div>
        )}

        {/* App Updates (Free GitHub Releases auto-update) */}
        <div
          style={{
            display: "flex",
            flexDirection: "column",
            gap: 8,
            padding: "12px 14px",
            borderRadius: 14,
            background: "rgba(255,255,255,0.03)",
            border:
              updateState.status === "downloaded"
                ? "1px solid rgba(34,197,94,0.55)"
                : "1px solid var(--border)"
          }}
        >
          <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 8 }}>
            <div style={{ minWidth: 0 }}>
              <div style={{ fontSize: 13.5, fontWeight: 600 }}>App Updates</div>
              <div style={{ fontSize: 12, color: updateState.status === "downloaded" || updateState.status === "up-to-date" ? "#22C55E" : "#A1A1AA" }}>
                {updateState.message || `Version ${updateState.currentVersion} · Free automatic updates`}
              </div>
            </div>
            {updateState.status === "downloaded" ? (
              <button
                type="button"
                className="btn btn-primary"
                style={{ background: "#22C55E", color: "#000", whiteSpace: "nowrap" }}
                onClick={() => desktopBridge.installUpdate()}
              >
                <Download size={15} /> Restart &amp; Install
              </button>
            ) : (
              <button
                type="button"
                className="btn btn-outline"
                disabled={updateState.status === "checking" || updateState.status === "downloading"}
                style={{ whiteSpace: "nowrap" }}
                onClick={async () => {
                  setUpdateState((prev) => ({
                    ...prev,
                    status: "checking",
                    message: "Checking for updates…"
                  }));
                  const res = await desktopBridge.checkForUpdates();
                  setUpdateState(res);
                  if (res.message) onNotify(res.message);
                }}
              >
                <RefreshCw size={15} />{" "}
                {updateState.status === "checking"
                  ? "Checking…"
                  : updateState.status === "downloading"
                    ? `${updateState.percent ?? 0}%`
                    : "Update"}
              </button>
            )}
          </div>
          {(updateState.status === "downloading" || updateState.status === "available") && (
            <div
              style={{
                width: "100%",
                height: 6,
                borderRadius: 99,
                background: "rgba(255,255,255,0.1)",
                overflow: "hidden"
              }}
            >
              <div
                style={{
                  width: `${Math.max(4, updateState.percent ?? 0)}%`,
                  height: "100%",
                  background: "#22C55E",
                  transition: "width 0.2s ease"
                }}
              />
            </div>
          )}
        </div>

        <button
          type="button"
          className="btn btn-outline"
          style={{ width: "100%", color: "#FCA5A5" }}
          onClick={onSignOut}
        >
          <LogOut size={15} /> Log Out
        </button>
      </div>
    </div>
  );
};

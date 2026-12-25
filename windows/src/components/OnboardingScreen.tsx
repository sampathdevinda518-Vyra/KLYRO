import React, { useState } from "react";
import { normalizeUsername, isValidUsername, suggestUsername } from "../types";

interface OnboardingScreenProps {
  uid: string;
  initialDisplayName?: string | null;
  email?: string | null;
  onSave: (username: string, displayName: string) => Promise<void>;
  onSignOut: () => void;
}

export const OnboardingScreen: React.FC<OnboardingScreenProps> = ({
  uid,
  initialDisplayName,
  email,
  onSave,
  onSignOut
}) => {
  const [displayName, setDisplayName] = useState(initialDisplayName || "");
  const [username, setUsername] = useState(suggestUsername(initialDisplayName, email, uid));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const cleanUser = normalizeUsername(username);
  const canSave = displayName.trim().length > 0 && isValidUsername(cleanUser) && !saving;

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!canSave) return;
    setSaving(true);
    setError(null);
    try {
      await onSave(cleanUser, displayName.trim());
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not create profile.");
    } finally {
      setSaving(false);
    }
  };

  return (
    <div
      style={{
        position: "relative",
        zIndex: 1,
        width: "100%",
        height: "100%",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        padding: 24
      }}
    >
      <form
        onSubmit={submit}
        className="glass-panel"
        style={{
          width: "100%",
          maxWidth: 420,
          borderRadius: 24,
          padding: 28,
          display: "flex",
          flexDirection: "column",
          gap: 14
        }}
      >
        <div>
          <h2 style={{ margin: 0, fontSize: 22 }}>Complete your KLYRO profile</h2>
          <p style={{ margin: "6px 0 0", fontSize: 13, color: "#A1A1AA" }}>
            Friends on Android &amp; Windows can find you by your exact @username.
          </p>
        </div>

        <label style={{ display: "flex", flexDirection: "column", gap: 6, fontSize: 13 }}>
          <span style={{ color: "#A1A1AA" }}>Display Name</span>
          <input
            className="field-input"
            value={displayName}
            maxLength={50}
            onChange={(e) => setDisplayName(e.target.value)}
            placeholder="Your name"
          />
        </label>

        <label style={{ display: "flex", flexDirection: "column", gap: 6, fontSize: 13 }}>
          <span style={{ color: "#A1A1AA" }}>Unique @username</span>
          <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
            <span style={{ color: "#EF4444", fontWeight: 700, fontSize: 16 }}>@</span>
            <input
              className="field-input"
              value={username}
              maxLength={24}
              onChange={(e) =>
                setUsername(e.target.value.toLowerCase().replace(/[^a-z0-9_]/g, ""))
              }
              placeholder="your_handle"
            />
          </div>
          <span style={{ fontSize: 11.5, color: "#71717A" }}>
            3–24 lowercase letters, digits, or underscores.
          </span>
        </label>

        {error && <div style={{ color: "#FCA5A5", fontSize: 12.5 }}>{error}</div>}

        <button type="submit" className="btn btn-primary" disabled={!canSave}>
          {saving ? "Saving…" : "Continue to KLYRO"}
        </button>
        <button type="button" className="btn btn-outline" onClick={onSignOut}>
          Use another account
        </button>
      </form>
    </div>
  );
};

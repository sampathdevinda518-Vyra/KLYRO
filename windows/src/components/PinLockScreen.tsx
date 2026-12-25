import React, { useState } from "react";
import { Lock } from "lucide-react";

interface PinLockScreenProps {
  onVerify: (pin: string) => Promise<boolean>;
}

export const PinLockScreen: React.FC<PinLockScreenProps> = ({ onVerify }) => {
  const [pin, setPin] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [checking, setChecking] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!pin.trim() || checking) return;
    setChecking(true);
    setError(null);
    const ok = await onVerify(pin.trim());
    setChecking(false);
    if (!ok) {
      setError("Incorrect PIN. Please try again.");
      setPin("");
    }
  };

  return (
    <div
      style={{
        position: "fixed",
        inset: 0,
        zIndex: 80,
        background: "rgba(9,9,11,0.98)",
        display: "flex",
        alignItems: "center",
        justifyContent: "center",
        padding: 24
      }}
    >
      <form
        onSubmit={submit}
        style={{
          width: "100%",
          maxWidth: 340,
          textAlign: "center",
          display: "flex",
          flexDirection: "column",
          alignItems: "center",
          gap: 14
        }}
      >
        <div
          style={{
            width: 82,
            height: 82,
            borderRadius: "50%",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            background: "rgba(63,18,20,0.65)",
            border: "1.5px solid rgba(239,68,68,0.65)"
          }}
        >
          <Lock size={36} color="#FCA5A5" />
        </div>
        <h2 style={{ margin: 0, fontSize: 24, fontWeight: 800 }}>KLYRO Locked</h2>
        <p style={{ margin: 0, fontSize: 13, color: "#A1A1AA" }}>
          Enter your desktop PIN to unlock your messages.
        </p>

        <input
          className="field-input"
          type="password"
          inputMode="numeric"
          autoFocus
          maxLength={8}
          value={pin}
          onChange={(e) => setPin(e.target.value.replace(/\D/g, ""))}
          placeholder="Enter 4–8 digit PIN"
          style={{ textAlign: "center", letterSpacing: "0.35em", fontSize: 18 }}
        />

        {error && <div style={{ color: "#FCA5A5", fontSize: 12.5 }}>{error}</div>}

        <button type="submit" className="btn btn-primary" disabled={pin.length < 4 || checking} style={{ width: "100%" }}>
          {checking ? "Checking…" : "Unlock KLYRO"}
        </button>
      </form>
    </div>
  );
};

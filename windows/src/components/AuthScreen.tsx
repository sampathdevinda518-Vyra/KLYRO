import React, { useState } from "react";
import { GoogleAuthProvider, signInWithCredential, signInWithPopup } from "firebase/auth";
import { AlertCircle } from "lucide-react";
import {
  firebaseConfigStatus,
  GOOGLE_DESKTOP_CLIENT_ID,
  googleProvider,
  isFirebaseConfigured,
  isInvalidApiKeyError,
  requireAuth
} from "../firebase";
import { desktopBridge } from "../services/desktopBridge";

interface AuthScreenProps {
  onSignedIn: () => void;
}

export const AuthScreen: React.FC<AuthScreenProps> = ({ onSignedIn }) => {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleGoogleSignIn = async () => {
    setBusy(true);
    setError(null);
    try {
      if (!isFirebaseConfigured) {
        throw new Error(
          firebaseConfigStatus.message ||
            "Firebase is not configured. Copy windows/.env.example to windows/.env and set VITE_FIREBASE_API_KEY."
        );
      }

      const firebaseAuth = requireAuth();
      if (desktopBridge.isDesktop) {
        const tokens = GOOGLE_DESKTOP_CLIENT_ID
          ? await desktopBridge.googleLoopbackSignIn(GOOGLE_DESKTOP_CLIENT_ID)
          : await desktopBridge.firebaseBrowserSignIn();
        const credential = GoogleAuthProvider.credential(
          tokens.idToken || null,
          tokens.accessToken || null
        );
        await signInWithCredential(firebaseAuth, credential);
      } else if (window.location.protocol === "file:") {
        throw new Error(
          "Desktop sign-in bridge did not load. Rebuild the Windows app with npm run dist:win."
        );
      } else {
        await signInWithPopup(firebaseAuth, googleProvider);
      }
      onSignedIn();
    } catch (err) {
      const code = (err as { code?: string })?.code || "";
      if (isInvalidApiKeyError(err)) {
        setError(
          "Firebase rejected VITE_FIREBASE_API_KEY (auth/invalid-api-key). Verify windows/.env contains the Web API key for project gen-lang-client-0260958895 with no quotes/extra spaces or blocking API restrictions, then rebuild."
        );
      } else if (code === "auth/popup-blocked") {
        setError(
          "Popup was blocked. Please allow popups in your browser, or run the rebuilt KLYRO Desktop (.exe) which signs in via your system browser."
        );
      } else {
        const msg = err instanceof Error ? err.message : "Could not sign in with Google.";
        setError(msg);
      }
    } finally {
      setBusy(false);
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
      <div
        className="glass-panel"
        style={{
          width: "100%",
          maxWidth: 420,
          borderRadius: 26,
          padding: "36px 30px",
          textAlign: "center",
          display: "flex",
          flexDirection: "column",
          alignItems: "center",
          gap: 16
        }}
      >
        <img
          src="./assets/klyro_icon.png"
          alt="KLYRO logo"
          style={{
            width: 82,
            height: 82,
            borderRadius: 22,
            padding: 10,
            background: "#FFFFFF",
            objectFit: "contain",
            border: "1px solid rgba(255,255,255,0.22)",
            boxShadow: "0 10px 34px rgba(56,189,248,0.26)"
          }}
        />

        <div>
          <h1 style={{ margin: 0, fontSize: 32, fontWeight: 800, letterSpacing: "0.18em" }}>KLYRO</h1>
          <p style={{ margin: "6px 0 0", fontSize: 14, color: "#A1A1AA" }}>
            Private, zero-ad real-time messaging synchronized with your Android app.
          </p>
        </div>

        {!isFirebaseConfigured && (
          <div
            style={{
              width: "100%",
              padding: "10px 12px",
              borderRadius: 12,
              background: "rgba(245,158,11,0.12)",
              border: "1px solid rgba(245,158,11,0.35)",
              color: "#FCD34D",
              fontSize: 12.5,
              textAlign: "left",
              lineHeight: 1.45
            }}
          >
            {firebaseConfigStatus.message || (
              <>
                Set <strong>VITE_FIREBASE_API_KEY</strong> in <code>windows/.env</code> (copied from{" "}
                <code>.env.example</code>) to connect to the shared KLYRO Firebase project.
              </>
            )}
          </div>
        )}

        {error && (
          <div
            style={{
              width: "100%",
              padding: "10px 12px",
              borderRadius: 12,
              background: "rgba(239,68,68,0.14)",
              border: "1px solid rgba(239,68,68,0.4)",
              color: "#FCA5A5",
              fontSize: 12.5,
              display: "flex",
              alignItems: "flex-start",
              gap: 8,
              textAlign: "left"
            }}
          >
            <AlertCircle size={16} style={{ flexShrink: 0, marginTop: 1 }} />
            <span>{error}</span>
          </div>
        )}

        <button
          type="button"
          className="btn btn-primary"
          disabled={busy || !isFirebaseConfigured}
          onClick={handleGoogleSignIn}
          style={{ width: "100%", height: 48, fontSize: 15, marginTop: 4 }}
        >
          {busy ? "Signing in…" : "Continue with Google"}
        </button>

        <p style={{ margin: 0, fontSize: 11.5, color: "#71717A" }}>
          Uses your existing KLYRO Google account · System Browser Sign-In
        </p>
      </div>
    </div>
  );
};

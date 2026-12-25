import { initializeApp, getApps, getApp } from "firebase/app";
import { getAuth, GoogleAuthProvider, signInWithPopup } from "firebase/auth";

const SHARED_AUTH_DOMAIN = "gen-lang-client-0260958895.firebaseapp.com";
const SHARED_PROJECT_ID = "gen-lang-client-0260958895";
const SHARED_STORAGE_BUCKET = "gen-lang-client-0260958895.firebasestorage.app";
const SHARED_MESSAGING_SENDER_ID = "831490734942";
const FALLBACK_WEB_APP_ID = "1:831490734942:web:wyze-desktop";

const btn = document.getElementById("signin-btn") as HTMLButtonElement | null;
const statusEl = document.getElementById("status") as HTMLDivElement | null;
const subtitleEl = document.getElementById("subtitle") as HTMLParagraphElement | null;

function setStatus(msg: string, ok = false) {
  if (!statusEl) return;
  statusEl.textContent = msg;
  statusEl.className = ok ? "status ok" : "status";
}

async function postCallback(payload: Record<string, string>) {
  const res = await fetch("/__wyze_auth_callback", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload)
  });
  if (!res.ok) {
    throw new Error("Could not send sign-in session back to KLYRO Desktop. Please try again.");
  }
}

const params = new URLSearchParams(window.location.search);
const state = (params.get("state") || "").trim();
const apiKey = (import.meta.env.VITE_FIREBASE_API_KEY || "").trim();

if (!state) {
  if (btn) btn.disabled = true;
  setStatus("Missing desktop sign-in session. Please launch Sign-In from KLYRO Desktop.");
} else if (!apiKey) {
  if (btn) btn.disabled = true;
  setStatus("Firebase API key is missing in this build.");
} else {
  const firebaseConfig = {
    apiKey,
    authDomain: (import.meta.env.VITE_FIREBASE_AUTH_DOMAIN || "").trim() || SHARED_AUTH_DOMAIN,
    projectId: (import.meta.env.VITE_FIREBASE_PROJECT_ID || "").trim() || SHARED_PROJECT_ID,
    storageBucket:
      (import.meta.env.VITE_FIREBASE_STORAGE_BUCKET || "").trim() || SHARED_STORAGE_BUCKET,
    messagingSenderId:
      (import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID || "").trim() ||
      SHARED_MESSAGING_SENDER_ID,
    appId: (import.meta.env.VITE_FIREBASE_APP_ID || "").trim() || FALLBACK_WEB_APP_ID
  };

  const app = getApps().length > 0 ? getApp() : initializeApp(firebaseConfig);
  const auth = getAuth(app);
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });

  btn?.addEventListener("click", async () => {
    if (!btn) return;
    btn.disabled = true;
    setStatus("Waiting for Google Sign-In…");
    try {
      const result = await signInWithPopup(auth, provider);
      const credential = GoogleAuthProvider.credentialFromResult(result);
      const idToken = credential?.idToken || "";
      const accessToken = credential?.accessToken || "";
      if (!idToken && !accessToken) {
        throw new Error("Google did not return a sign-in token. Please try again.");
      }
      await postCallback({ state, idToken, accessToken });
      if (subtitleEl) {
        subtitleEl.textContent = "Signed in successfully. You can close this browser tab and return to KLYRO Desktop.";
      }
      btn.style.display = "none";
      setStatus("KLYRO Desktop is now signing you in…", true);
      window.setTimeout(() => {
        try {
          window.close();
        } catch {
          // User can close manually
        }
      }, 900);
    } catch (err) {
      const code = (err as { code?: string })?.code || "";
      const message =
        code === "auth/popup-blocked"
          ? "Your browser blocked the popup. Allow popups for localhost and click again."
          : code === "auth/popup-closed-by-user"
            ? "Sign-In window was closed. Click the button to try again."
            : code === "auth/unauthorized-domain"
              ? "Add 'localhost' to Firebase Console → Authentication → Settings → Authorized domains."
              : err instanceof Error
                ? err.message
                : "Google Sign-In failed.";
      setStatus(message);
      btn.disabled = false;
    }
  });
}

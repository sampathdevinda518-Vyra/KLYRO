import { initializeApp, getApps, getApp, type FirebaseApp } from "firebase/app";
import { getAuth, GoogleAuthProvider, type Auth } from "firebase/auth";
import {
  getFirestore,
  initializeFirestore,
  persistentLocalCache,
  persistentMultipleTabManager,
  type Firestore
} from "firebase/firestore";

const SHARED_AUTH_DOMAIN = "gen-lang-client-0260958895.firebaseapp.com";
const SHARED_PROJECT_ID = "gen-lang-client-0260958895";
const SHARED_STORAGE_BUCKET = "gen-lang-client-0260958895.firebasestorage.app";
const SHARED_MESSAGING_SENDER_ID = "831490734942";
const SHARED_DATABASE_ID = "ai-studio-android-wyze-383e2292-b332-4b21-8746-81b38df1a504";
const FALLBACK_WEB_APP_ID = "1:831490734942:web:wyze-desktop";

const PLACEHOLDER_PATTERN = /^(your_|replace_|changeme|placeholder|todo|none|null|undefined|<.*>)/i;
const FIREBASE_API_KEY_PATTERN = /^AIza[0-9A-Za-z_-]{20,}$/;

function readEnv(value: string | undefined): string {
  return typeof value === "string" ? value.trim() : "";
}

function isPlaceholder(value: string): boolean {
  return PLACEHOLDER_PATTERN.test(value);
}

const rawApiKey = readEnv(import.meta.env.VITE_FIREBASE_API_KEY);
const authDomain = readEnv(import.meta.env.VITE_FIREBASE_AUTH_DOMAIN) || SHARED_AUTH_DOMAIN;
const projectId = readEnv(import.meta.env.VITE_FIREBASE_PROJECT_ID) || SHARED_PROJECT_ID;
const storageBucket =
  readEnv(import.meta.env.VITE_FIREBASE_STORAGE_BUCKET) || SHARED_STORAGE_BUCKET;
const messagingSenderId =
  readEnv(import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID) || SHARED_MESSAGING_SENDER_ID;
const appId = readEnv(import.meta.env.VITE_FIREBASE_APP_ID) || FALLBACK_WEB_APP_ID;

export const DATABASE_ID =
  readEnv(import.meta.env.VITE_FIREBASE_DATABASE_ID) || SHARED_DATABASE_ID;

export const GOOGLE_DESKTOP_CLIENT_ID = readEnv(import.meta.env.VITE_GOOGLE_DESKTOP_CLIENT_ID);

export interface FirebaseConfigStatus {
  valid: boolean;
  missingKeys: string[];
  invalidKeys: string[];
  message: string | null;
}

function validateConfig(): FirebaseConfigStatus {
  const missingKeys: string[] = [];
  const invalidKeys: string[] = [];

  if (!rawApiKey) {
    missingKeys.push("VITE_FIREBASE_API_KEY");
  } else if (isPlaceholder(rawApiKey) || !FIREBASE_API_KEY_PATTERN.test(rawApiKey)) {
    invalidKeys.push("VITE_FIREBASE_API_KEY");
  }

  const requiredFields: Array<[string, string]> = [
    ["VITE_FIREBASE_AUTH_DOMAIN", authDomain],
    ["VITE_FIREBASE_PROJECT_ID", projectId],
    ["VITE_FIREBASE_STORAGE_BUCKET", storageBucket],
    ["VITE_FIREBASE_MESSAGING_SENDER_ID", messagingSenderId],
    ["VITE_FIREBASE_APP_ID", appId],
    ["VITE_FIREBASE_DATABASE_ID", DATABASE_ID]
  ];

  for (const [key, val] of requiredFields) {
    if (!val) {
      missingKeys.push(key);
    } else if (isPlaceholder(val)) {
      invalidKeys.push(key);
    }
  }

  if (missingKeys.length === 0 && invalidKeys.length === 0) {
    return { valid: true, missingKeys, invalidKeys, message: null };
  }

  const parts: string[] = [];
  if (missingKeys.length > 0) {
    parts.push(`Missing: ${missingKeys.join(", ")}.`);
  }
  if (invalidKeys.length > 0) {
    parts.push(`Invalid format or placeholder: ${invalidKeys.join(", ")}.`);
  }

  return {
    valid: false,
    missingKeys,
    invalidKeys,
    message: `${parts.join(" ")} Copy windows/.env.example to windows/.env, set your values for project ${SHARED_PROJECT_ID}, and rebuild.`
  };
}

let configStatus = validateConfig();

const firebaseConfig = {
  apiKey: rawApiKey,
  authDomain,
  projectId,
  storageBucket,
  messagingSenderId,
  appId
};

let appInstance: FirebaseApp | null = null;
let authInstance: Auth | null = null;
let firestoreInstance: Firestore | null = null;

if (configStatus.valid) {
  try {
    appInstance = getApps().length > 0 ? getApp() : initializeApp(firebaseConfig);
    authInstance = getAuth(appInstance);
    try {
      firestoreInstance = initializeFirestore(
        appInstance,
        {
          localCache: persistentLocalCache({ tabManager: persistentMultipleTabManager() })
        },
        DATABASE_ID
      );
    } catch {
      firestoreInstance = getFirestore(appInstance, DATABASE_ID);
    }
  } catch (err) {
    const code = (err as { code?: string })?.code || "initialization-failed";
    console.error(`[WYZE Firebase] Initialization failed (code: ${code}). Values omitted.`);
    appInstance = null;
    authInstance = null;
    firestoreInstance = null;
    configStatus = {
      valid: false,
      missingKeys: [],
      invalidKeys: code === "auth/invalid-api-key" ? ["VITE_FIREBASE_API_KEY"] : [],
      message:
        code === "auth/invalid-api-key"
          ? `Firebase rejected VITE_FIREBASE_API_KEY (${code}). Confirm it matches project ${SHARED_PROJECT_ID} in windows/.env and rebuild.`
          : `Firebase could not initialize (${code}). Check windows/.env and rebuild.`
    };
  }
} else {
  // Log only variable names, never credential values.
  console.warn(`[WYZE Firebase] Configuration incomplete. ${configStatus.message}`);
}

export const firebaseConfigStatus: FirebaseConfigStatus = configStatus;
export const isFirebaseConfigured = Boolean(
  configStatus.valid && appInstance && authInstance && firestoreInstance
);
export const auth: Auth | null = authInstance;
export const db: Firestore | null = firestoreInstance;

export const googleProvider = new GoogleAuthProvider();
googleProvider.setCustomParameters({ prompt: "select_account" });

export function requireAuth(): Auth {
  if (!authInstance) {
    throw new Error(
      configStatus.message ||
        "Firebase Auth is not initialized. Verify windows/.env and rebuild."
    );
  }
  return authInstance;
}

export function requireDb(): Firestore {
  if (!firestoreInstance) {
    throw new Error(
      configStatus.message ||
        "Cloud Firestore is not initialized. Verify windows/.env and rebuild."
    );
  }
  return firestoreInstance;
}

export function isInvalidApiKeyError(err: unknown): boolean {
  const code = (err as { code?: string })?.code;
  const message = err instanceof Error ? err.message : "";
  return code === "auth/invalid-api-key" || message.includes("auth/invalid-api-key");
}

# WYZE Dual-Platform Architecture (Android + Windows)

> **Project Structure Note:** The existing Android project remains completely untouched at the repository root (`/app`, `/gradle`, `/build.gradle.kts`, `/settings.gradle.kts`) so the Android Gradle build and AI Studio preview stay intact. The new Windows desktop application lives in `/windows`.

## 1. Shared Firebase Backend (Zero Changes to Existing Project)

| Setting | Value |
| :--- | :--- |
| Firebase Project ID | `gen-lang-client-0260958895` |
| Project Number / Messaging Sender ID | `831490734942` |
| Storage Bucket | `gen-lang-client-0260958895.firebasestorage.app` |
| Auth Domain | `gen-lang-client-0260958895.firebaseapp.com` |
| Firestore Named Database ID | `ai-studio-android-wyze-383e2292-b332-4b21-8746-81b38df1a504` |
| Existing Security Rules | `/firestore.rules` (unchanged, shared by Android & Windows) |

## 2. Exact Firestore Schema (Shared by Android & Windows)

### `/users/{userId}` (Private Profile — owner `get`/`create`/`update` only; `list` & `delete` denied)
- `userId`: string (Firebase Auth UID)
- `username`: string (`^[a-z0-9_]{3,24}$`)
- `displayName`: string (1–50 chars)
- `email`: optional string (<= 120 chars, private PII)
- `photoUrl`: optional string (200×200 JPEG base64 Data URL, <= 80,000 chars)
- `avatarInitials`: string (1–3 chars)
- `createdAt`: server Timestamp (immutable)
- `lastSeen`: server Timestamp (`<= request.time`)

### `/directory/{username}` (Public Exact `@username` Handle Lookup — `get` allowed for signed-in; `list` denied; NO email PII)
- `userId`, `username`, `displayName`, `photoUrl` (optional), `avatarInitials`, `createdAt`, `lastSeen`

### `/presence/{userId}` (Real-Time Online / Last Seen — owner writes; signed-in peer `get`; `list` & `delete` denied)
- `userId`: string
- `isOnline`: boolean
- `lastSeen`: server Timestamp
- Effective online TTL: **95 seconds** (both platforms send heartbeats every **35 seconds** while active, and set `isOnline: false` on background/close/sign-out).

### `/conversations/{conversationId}` (1-on-1 Direct Threads)
- Deterministic ID: `[uid1, uid2].sort().join('_')`
- `participantUids`: `[userA, userB]` where `userA < userB`
- `userA`, `userB`, `displayNameA`, `displayNameB`, `usernameA`, `usernameB`, `initialsA`, `initialsB`
- `photoUrlA`, `photoUrlB` (optional)
- `lastMessagePreview` (<= 160 chars), `lastMessageType` (`NONE | TEXT | VOICE | IMAGE`), `lastMessageSenderId`
- `lastMessageAt`, `createdAt`, `updatedAt` (server Timestamps)

### `/conversations/{conversationId}/messages/{messageId}`
- `senderId`, `senderUsername`, `participantUids` (denormalized pair matching parent)
- `type`: `TEXT | VOICE | IMAGE`
- `text` (optional, <= 2000 chars)
- `imageUrl` (optional, Catbox `https://...`, <= 500 chars)
- `imageBase64` (optional compressed JPEG fallback, <= 450,000 chars)
- `imageMime` (optional, e.g. `image/jpeg`)
- `audioBase64` (optional, <= 450,000 chars)
- `audioDurationMs` (optional, 0–180,000 ms)
- `waveform` (optional, <= 64 numbers in `[0.05, 1.0]`)
- `readBy`: array of 1–2 UIDs (recipient can update only `readBy`)
- `createdAt`: server Timestamp

## 3. Authentication Architecture (No Embedded Secrets)

- **Android:** Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption`).
- **Windows:**
  1. **Loopback OAuth 2.0 + PKCE (Recommended for packaged `.exe`):** Opens the user's system browser via `shell.openExternal`, listens temporarily on `http://127.0.0.1:<randomPort>/callback`, validates random CSRF `state` and SHA-256 PKCE `code_verifier`, exchanges the authorization code **without any client secret**, and signs into Firebase via `GoogleAuthProvider.credential(idToken)`. Requires adding a Google Cloud **Desktop App** OAuth Client ID to `VITE_GOOGLE_DESKTOP_CLIENT_ID`.
  2. **Firebase Popup Fallback (Dev / Web):** When running on `http://localhost:5173`, falls back cleanly to Firebase Auth `signInWithPopup(auth, new GoogleAuthProvider())`.

## 4. Media & Cross-Platform Compatibility Notes

- **Photo Sharing:** Preserves the exact Android flow — resizes/compresses to JPEG (max 1600px @ quality 82), uploads via **Electron Main process** IPC to `https://catbox.moe/user/api.php` (bypassing renderer CORS), caches locally, and falls back seamlessly to tightly compressed JPEG `imageBase64` (<= 420,000 chars) inside Firestore if Catbox is unreachable.
- **Voice Notes:**
  - Android records mono AAC/M4A (`24 kbps`, `16 kHz`).
  - Windows detects magic bytes (`ftyp` = `audio/mp4`, `EBML` = `audio/webm`, `OggS` = `audio/ogg`, `RIFF` = `audio/wav`) so Android M4A notes play smoothly on Windows.
  - When recording on Windows, the app prefers `audio/mp4` (`MediaRecorder.isTypeSupported`) for maximum compatibility with Android `VoiceNoteManager`, and falls back to `audio/webm;codecs=opus` if Chromium's open-source Electron build excludes proprietary AAC encoding. Note: older Android versions saving temp files as `.m4a` may require a future container-sniffing update in Android `VoiceNoteManager.kt` if Windows falls back to WebM/Opus.
- **App Lock:** Uses a **4–8 digit local PIN** hashed with random 16-byte salt via Node `crypto.scryptSync` and protected at rest by Electron OS-backed `safeStorage` (**Windows DPAPI**). A dedicated hook is included to attach a native WinRT **Windows Hello** (`UserConsentVerifier`) addon when built natively on Windows.

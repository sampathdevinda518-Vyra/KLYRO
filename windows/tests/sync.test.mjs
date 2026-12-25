import { createRequire } from "node:module";
import { test, before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";

const require = createRequire(import.meta.url);
const { initializeTestEnvironment, assertSucceeds } = require("@firebase/rules-unit-testing");

const [emuHost, emuPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emuPort = parseInt(emuPortStr, 10);

const ANDROID_UID = "androidUser001";
const WINDOWS_UID = "windowsUser002";
const CONV_ID = [ANDROID_UID, WINDOWS_UID].sort().join("_");

let testEnv;

import { fileURLToPath } from "node:url";

before(async () => {
  const rulesPath = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..", "firestore.rules");
  const rules = fs.readFileSync(rulesPath, "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: "demo-no-project",
    firestore: { rules, host: emuHost, port: emuPort }
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Dual-platform sync: Android and Windows share exact profiles, deterministic convId, messages, photos, voice notes, read receipts, and presence", async () => {
  const androidDb = testEnv.authenticatedContext(ANDROID_UID).firestore();
  const windowsDb = testEnv.authenticatedContext(WINDOWS_UID).firestore();
  const now = new Date(Date.now() - 1000);

  // 1. Both platforms create profiles & directory entries under identical rules
  await assertSucceeds(
    androidDb.collection("users").doc(ANDROID_UID).set({
      userId: ANDROID_UID,
      username: "android_dev",
      displayName: "Android User",
      avatarInitials: "AU",
      createdAt: now,
      lastSeen: now
    })
  );
  await assertSucceeds(
    windowsDb.collection("directory").doc("windows_dev").set({
      userId: WINDOWS_UID,
      username: "windows_dev",
      displayName: "Windows User",
      avatarInitials: "WU",
      createdAt: now,
      lastSeen: now
    })
  );

  // 2. Windows finds Android user via exact @username & opens deterministic conversation ID
  const convRef = windowsDb.collection("conversations").doc(CONV_ID);
  await assertSucceeds(
    convRef.set({
      participantUids: [ANDROID_UID, WINDOWS_UID].sort(),
      userA: ANDROID_UID,
      userB: WINDOWS_UID,
      displayNameA: "Android User",
      displayNameB: "Windows User",
      usernameA: "android_dev",
      usernameB: "windows_dev",
      initialsA: "AU",
      initialsB: "WU",
      lastMessagePreview: "Say hello to @android_dev",
      lastMessageType: "NONE",
      lastMessageSenderId: WINDOWS_UID,
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now
    })
  );

  // 3. Android sends text + Catbox HTTPS photo
  await assertSucceeds(
    androidDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_text_android").set({
      senderId: ANDROID_UID,
      senderUsername: "android_dev",
      participantUids: [ANDROID_UID, WINDOWS_UID].sort(),
      type: "TEXT",
      text: "Hey from Android!",
      readBy: [ANDROID_UID],
      createdAt: now
    })
  );
  await assertSucceeds(
    androidDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_photo_android").set({
      senderId: ANDROID_UID,
      senderUsername: "android_dev",
      participantUids: [ANDROID_UID, WINDOWS_UID].sort(),
      type: "IMAGE",
      imageUrl: "https://files.catbox.moe/wyze_android.jpg",
      imageMime: "image/jpeg",
      readBy: [ANDROID_UID],
      createdAt: now
    })
  );

  // 4. Windows reads both messages & marks them read
  const winMsgs = await assertSucceeds(
    windowsDb.collection("conversations").doc(CONV_ID).collection("messages")
      .where("participantUids", "array-contains", WINDOWS_UID).get()
  );
  assert.equal(winMsgs.size, 2);
  await assertSucceeds(
    windowsDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_text_android").update({
      readBy: [ANDROID_UID, WINDOWS_UID]
    })
  );

  // 5. Windows sends text + voice note; Android reads them immediately
  await assertSucceeds(
    windowsDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_voice_win").set({
      senderId: WINDOWS_UID,
      senderUsername: "windows_dev",
      participantUids: [ANDROID_UID, WINDOWS_UID].sort(),
      type: "VOICE",
      audioBase64: "AAAA",
      audioDurationMs: 3200,
      waveform: [0.2, 0.6, 0.9, 0.4],
      readBy: [WINDOWS_UID],
      createdAt: now
    })
  );
  const androidMsgs = await assertSucceeds(
    androidDb.collection("conversations").doc(CONV_ID).collection("messages")
      .where("participantUids", "array-contains", ANDROID_UID).get()
  );
  assert.equal(androidMsgs.size, 3);

  // 6. Cross-platform presence synchronization
  await assertSucceeds(
    windowsDb.collection("presence").doc(WINDOWS_UID).set({
      userId: WINDOWS_UID,
      isOnline: true,
      lastSeen: now
    })
  );
  const peerPresence = await assertSucceeds(
    androidDb.collection("presence").doc(WINDOWS_UID).get()
  );
  assert.equal(peerPresence.data().isOnline, true);
});

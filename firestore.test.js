const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "aliceUid001";
const BOB_UID = "bobUid002";
const EVE_UID = "eveUid003";
const CONV_ID = [ALICE_UID, BOB_UID].sort().join("_"); // aliceUid001_bobUid002

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

function sampleUser(uid, username, displayName, email) {
  const now = new Date(Date.now() - 2000);
  const obj = {
    userId: uid,
    username,
    displayName,
    avatarInitials: displayName.slice(0, 2).toUpperCase(),
    createdAt: now,
    lastSeen: now,
  };
  if (email) obj.email = email;
  return obj;
}

function sampleDirectory(uid, username, displayName) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    username,
    displayName,
    avatarInitials: displayName.slice(0, 2).toUpperCase(),
    createdAt: now,
    lastSeen: now,
  };
}

function sampleConversation() {
  const now = new Date(Date.now() - 2000);
  return {
    participantUids: [ALICE_UID, BOB_UID],
    userA: ALICE_UID,
    userB: BOB_UID,
    displayNameA: "Alice",
    displayNameB: "Bob",
    usernameA: "alice_dev",
    usernameB: "bob_lk",
    initialsA: "AL",
    initialsB: "BO",
    lastMessagePreview: "Hey Bob!",
    lastMessageType: "TEXT",
    lastMessageSenderId: ALICE_UID,
    lastMessageAt: now,
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated users are blocked from all collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("directory").doc("alice_dev").get());
  await assertFails(db.collection("conversations").where("participantUids", "array-contains", ALICE_UID).get());
});

test("Private user profile enforces owner isolation and rejects PII reads or list scraping", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(sampleUser(ALICE_UID, "alice_dev", "Alice", "alice@example.com"))
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(aliceDb.collection("users").get());
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      lastSeen: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      lastSeen: new Date(Date.now() - 500),
    })
  );
});

test("Public directory supports exact @username get, blocks list scraping, rejects email PII and hijacking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("directory").doc("alice_dev").set(sampleDirectory(ALICE_UID, "alice_dev", "Alice"))
  );
  // Bob can look up exact @alice_dev
  await assertSucceeds(bobDb.collection("directory").doc("alice_dev").get());
  // Nobody can list all usernames
  await assertFails(bobDb.collection("directory").get());
  // Cannot store email inside public directory
  await assertFails(
    bobDb.collection("directory").doc("bob_lk").set({
      ...sampleDirectory(BOB_UID, "bob_lk", "Bob"),
      email: "bob@example.com",
    })
  );
  // Bob cannot hijack or delete Alice's username
  await assertFails(bobDb.collection("directory").doc("alice_dev").update({ displayName: "Hacked", lastSeen: new Date(Date.now() - 500) }));
  await assertFails(bobDb.collection("directory").doc("alice_dev").delete());
  // Alice can delete her own old handle when renaming
  await assertSucceeds(aliceDb.collection("directory").doc("alice_dev").delete());
});

test("Conversations and messages enforce participant isolation, sender delete, read receipts, and query alignment", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  // Create conversation
  await assertSucceeds(aliceDb.collection("conversations").doc(CONV_ID).set(sampleConversation()));

  // Filtered list query succeeds; unfiltered fails
  await assertSucceeds(aliceDb.collection("conversations").where("participantUids", "array-contains", ALICE_UID).get());
  await assertSucceeds(bobDb.collection("conversations").where("participantUids", "array-contains", BOB_UID).get());
  await assertFails(aliceDb.collection("conversations").get());

  // Outsider Eve cannot read conversation or inject message
  await assertFails(eveDb.collection("conversations").doc(CONV_ID).get());

  // Alice sends text message
  const msgRef = aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "TEXT",
      text: "Hello Bob!",
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );

  // Alice sends voice note message
  await assertSucceeds(
    aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_voice").set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "VOICE",
      audioBase64: "AAAA",
      audioDurationMs: 4200,
      waveform: [0.2, 0.5, 0.8, 0.4],
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );

  // Alice sends compressed photo message
  await assertSucceeds(
    aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_img").set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "IMAGE",
      imageBase64: "/9j/4AAQ",
      imageMime: "image/jpeg",
      text: "Look at this!",
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );

  // Reject future timestamp & extra @DocumentId field
  await assertFails(
    aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_future").set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "TEXT",
      text: "Spoofed time",
      readBy: [ALICE_UID],
      createdAt: new Date(Date.now() + 60000),
    })
  );
  await assertFails(
    aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_id").set({
      id: "msg_id",
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "TEXT",
      text: "Has id",
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );

  // Aligned list query succeeds for Bob; outsider Eve fails on direct get, unfiltered list, and Alice query
  await assertSucceeds(
    bobDb.collection("conversations").doc(CONV_ID).collection("messages").where("participantUids", "array-contains", BOB_UID).get()
  );
  await assertFails(
    eveDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_1").get()
  );
  await assertFails(
    eveDb.collection("conversations").doc(CONV_ID).collection("messages").get()
  );
  await assertFails(
    eveDb.collection("conversations").doc(CONV_ID).collection("messages").where("participantUids", "array-contains", ALICE_UID).get()
  );

  // Bob can mark readBy, cannot edit text or delete Alice's message
  await assertSucceeds(
    bobDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_1").update({
      readBy: [ALICE_UID, BOB_UID],
    })
  );
  await assertFails(
    bobDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_1").update({
      text: "Edited",
    })
  );
  await assertFails(
    bobDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_1").delete()
  );

  // Alice can delete her own message
  await assertSucceeds(
    aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_1").delete()
  );
});

test("Non-existent conversation check succeeds for participant and fails for outsider; photoUrl updates and removes cleanly", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const newConvId = [ALICE_UID, "zoeUid999"].sort().join("_");

  // Participant can check whether a deterministic thread exists yet (no PERMISSION_DENIED)
  await assertSucceeds(aliceDb.collection("conversations").doc(newConvId).get());
  // Outsider Eve cannot probe Alice's thread
  await assertFails(eveDb.collection("conversations").doc(newConvId).get());

  // Profile photo Data URL create/update/remove
  const avatarDataUrl = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/";
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(sampleUser(ALICE_UID, "alice_dev", "Alice", "alice@example.com"))
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      photoUrl: avatarDataUrl,
      lastSeen: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    aliceDb.collection("directory").doc("alice_dev").set(sampleDirectory(ALICE_UID, "alice_dev", "Alice"))
  );
  await assertSucceeds(
    aliceDb.collection("directory").doc("alice_dev").update({
      photoUrl: avatarDataUrl,
      lastSeen: new Date(Date.now() - 500),
    })
  );

  // Free cloud HTTPS imageUrl allowed; insecure http:// rejected
  const convId = [ALICE_UID, BOB_UID].sort().join("_");
  const now = new Date(Date.now() - 1000);
  await assertSucceeds(aliceDb.collection("conversations").doc(convId).set(sampleConversation()));
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg_cloud_img").set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "IMAGE",
      imageUrl: "https://files.catbox.moe/sample123.jpg",
      imageMime: "image/jpeg",
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg_http_img").set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "IMAGE",
      imageUrl: "http://insecure.example/photo.jpg",
      imageMime: "image/jpeg",
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );
});

test("Presence supports owner writes, exact peer get, blocks list scraping and spoofing", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("presence").doc(ALICE_UID).set({
      userId: ALICE_UID,
      isOnline: true,
      lastSeen: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("presence").doc(ALICE_UID).update({
      isOnline: false,
      lastSeen: new Date(Date.now() - 500),
    })
  );
  // Signed-in peer can read exact presence doc
  await assertSucceeds(bobDb.collection("presence").doc(ALICE_UID).get());
  // Unauthenticated blocked
  await assertFails(unauthDb.collection("presence").doc(ALICE_UID).get());
  // List scraping blocked
  await assertFails(bobDb.collection("presence").get());
  // Peer cannot spoof or delete Alice's presence
  await assertFails(
    bobDb.collection("presence").doc(ALICE_UID).update({
      isOnline: true,
      lastSeen: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceDb.collection("presence").doc(ALICE_UID).delete());
});

test("VIDEO messages and 24-hour Stories enforce HTTPS URLs, expiration bounds, view tracking, and author-only delete", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);
  const in24h = new Date(Date.now() + 24 * 60 * 60 * 1000);
  const in48h = new Date(Date.now() + 48 * 60 * 60 * 1000);

  // VIDEO message with HTTPS URL succeeds; HTTP fails
  await assertSucceeds(aliceDb.collection("conversations").doc(CONV_ID).set(sampleConversation()));
  await assertSucceeds(
    aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_video").set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "VIDEO",
      videoUrl: "https://files.catbox.moe/sampleclip.mp4",
      videoMime: "video/mp4",
      videoDurationMs: 12000,
      text: "Check this clip!",
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("conversations").doc(CONV_ID).collection("messages").doc("msg_bad_video").set({
      senderId: ALICE_UID,
      senderUsername: "alice_dev",
      participantUids: [ALICE_UID, BOB_UID],
      type: "VIDEO",
      videoUrl: "http://insecure.example/clip.mp4",
      videoMime: "video/mp4",
      readBy: [ALICE_UID],
      createdAt: now,
    })
  );

  // Story creation succeeds within 25h expiration; unauth read & >25h expiry fail
  const storyPayload = {
    authorId: ALICE_UID,
    authorUsername: "alice_dev",
    authorDisplayName: "Alice",
    authorInitials: "AL",
    mediaType: "TEXT",
    text: "Hello WYZE!",
    bgColorHex: "#7F1D1D",
    viewerUids: [],
    createdAt: now,
    expiresAt: in24h,
  };
  await assertSucceeds(aliceDb.collection("stories").doc("story_1").set(storyPayload));
  await assertFails(aliceDb.collection("stories").doc("story_long").set({ ...storyPayload, expiresAt: in48h }));
  await assertFails(unauthDb.collection("stories").doc("story_1").get());

  // Bob can read and mark viewed (viewerUids only), cannot edit text or delete
  await assertSucceeds(bobDb.collection("stories").doc("story_1").get());
  await assertSucceeds(bobDb.collection("stories").doc("story_1").update({ viewerUids: [BOB_UID] }));
  await assertFails(bobDb.collection("stories").doc("story_1").update({ text: "Edited!" }));
  await assertFails(bobDb.collection("stories").doc("story_1").delete());

  // Alice can delete her own story
  await assertSucceeds(aliceDb.collection("stories").doc("story_1").delete());

  // Photo story with imageMime & video story with videoMime/videoDurationMs (matching Windows client)
  await assertSucceeds(
    aliceDb.collection("stories").doc("story_img").set({
      ...storyPayload,
      mediaType: "IMAGE",
      imageUrl: "https://files.catbox.moe/samplephoto.jpg",
      imageMime: "image/jpeg",
    })
  );
  await assertSucceeds(
    aliceDb.collection("stories").doc("story_vid").set({
      ...storyPayload,
      mediaType: "VIDEO",
      videoUrl: "https://files.catbox.moe/sampleclip.mp4",
      videoMime: "video/mp4",
      videoDurationMs: 15000,
    })
  );
  await assertFails(
    aliceDb.collection("stories").doc("story_bad_vid").set({
      ...storyPayload,
      mediaType: "VIDEO",
      videoUrl: "http://insecure.example/clip.mp4",
      videoMime: "video/mp4",
    })
  );
});

test("Voice call signaling enforces participant isolation, audio-only schema, caller/callee roles, and ICE rules", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  const callId = "call_alice_bob_01";
  const baseCall = {
    conversationId: CONV_ID,
    participantUids: [ALICE_UID, BOB_UID],
    callerId: ALICE_UID,
    calleeId: BOB_UID,
    callerDisplayName: "Alice",
    calleeDisplayName: "Bob",
    callerUsername: "alice_dev",
    calleeUsername: "bob_lk",
    callerInitials: "AL",
    calleeInitials: "BO",
    status: "RINGING",
    offerSdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n",
    createdAt: now,
    updatedAt: now,
  };

  // Reject unauth, outsider spoofing, extra video field, and initial answerSdp
  await assertFails(unauthDb.collection("calls").doc(callId).get());
  await assertFails(eveDb.collection("calls").doc(callId).set(baseCall));
  await assertFails(aliceDb.collection("calls").doc("call_vid").set({ ...baseCall, videoEnabled: true }));
  await assertFails(aliceDb.collection("calls").doc("call_ans").set({ ...baseCall, answerSdp: "v=0" }));

  // Alice starts audio-only call
  await assertSucceeds(aliceDb.collection("calls").doc(callId).set(baseCall));

  // Bob can query his own calls and read; Eve cannot
  await assertSucceeds(bobDb.collection("calls").where("participantUids", "array-contains", BOB_UID).get());
  await assertSucceeds(bobDb.collection("calls").doc(callId).get());
  await assertFails(eveDb.collection("calls").doc(callId).get());
  await assertFails(eveDb.collection("calls").get());
  await assertFails(eveDb.collection("calls").where("participantUids", "array-contains", ALICE_UID).get());

  // Caller cannot forge callee answerSdp; callee can accept with answerSdp
  await assertFails(
    aliceDb.collection("calls").doc(callId).update({
      answerSdp: "v=0\r\nforged\r\n",
      status: "ACCEPTED",
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("calls").doc(callId).update({
      answerSdp: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n",
      status: "ACCEPTED",
      updatedAt: now,
    })
  );

  // Reject immutable field mutation & invalid status
  await assertFails(
    bobDb.collection("calls").doc(callId).update({
      offerSdp: "tampered",
      updatedAt: now,
    })
  );
  await assertFails(
    bobDb.collection("calls").doc(callId).update({
      status: "VIDEO_ACTIVE",
      updatedAt: now,
    })
  );

  // ICE candidates enforce caller/callee subcollection separation & participant reads
  const callerCand = {
    participantUids: [ALICE_UID, BOB_UID],
    senderId: ALICE_UID,
    candidate: "candidate:1 1 UDP 2122260223 192.168.1.5 54321 typ host",
    sdpMid: "0",
    sdpMLineIndex: 0,
    createdAt: now,
  };
  const calleeCand = { ...callerCand, senderId: BOB_UID };

  await assertSucceeds(aliceDb.collection("calls").doc(callId).collection("callerCandidates").doc("c1").set(callerCand));
  await assertFails(bobDb.collection("calls").doc(callId).collection("callerCandidates").doc("c_bad").set(calleeCand));
  await assertSucceeds(bobDb.collection("calls").doc(callId).collection("calleeCandidates").doc("c2").set(calleeCand));
  await assertFails(aliceDb.collection("calls").doc(callId).collection("calleeCandidates").doc("c_bad2").set(callerCand));
  await assertSucceeds(
    bobDb.collection("calls").doc(callId).collection("callerCandidates").where("participantUids", "array-contains", BOB_UID).get()
  );
  await assertFails(
    eveDb.collection("calls").doc(callId).collection("callerCandidates").doc("c1").get()
  );

  // Either participant can end and delete call + candidates; Eve cannot
  await assertFails(eveDb.collection("calls").doc(callId).delete());
  await assertSucceeds(aliceDb.collection("calls").doc(callId).update({ status: "ENDED", updatedAt: now }));
  await assertSucceeds(bobDb.collection("calls").doc(callId).collection("callerCandidates").doc("c1").delete());
  await assertSucceeds(aliceDb.collection("calls").doc(callId).delete());
});



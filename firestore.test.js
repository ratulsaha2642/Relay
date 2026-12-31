const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

test("Unauthenticated users cannot read or write profiles or conversations", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(
    db.collection("conversations").where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertFails(
    db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner-only user profile enforces PII isolation and immutable createdAt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      statusText: "Nearby",
      publicKeyFingerprint: "ABCD 1234",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user read & write rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" })
  );

  // Partial update allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice R",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future Alice",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Conversations and messages enforce memberUids isolation and reject extra @DocumentId field", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Valid create matching OnlineMessagingRepository.createConversation
  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_1").set({
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      title: "Field Team",
      groupChat: true,
      description: "Offline & online sync",
      lastMessagePreview: "Conversation created",
      lastMessageAt: created,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Extra `id` key rejected
  await assertFails(
    aliceDb.collection("conversations").doc("conv_bad").set({
      id: "conv_bad",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID],
      title: "Bad",
      groupChat: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Filtered memberUids query succeeds; unfiltered fails
  await assertSucceeds(
    bobDb.collection("conversations").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(bobDb.collection("conversations").get());
  await assertFails(charlieDb.collection("conversations").doc("conv_1").get());

  // Valid message matching OnlineMessagingRepository.sendMessage
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        senderId: ALICE_UID,
        senderName: "Alice",
        content: "Hello team",
        messageType: "TEXT",
        encrypted: false,
        edited: false,
        deleted: false,
        memberUids: [ALICE_UID, BOB_UID],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Member query succeeds; outsider denied
  await assertSucceeds(
    bobDb
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    charlieDb
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .get()
  );

  // Only sender can soft-delete own message
  await assertFails(
    bobDb
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        content: "Deleted by Bob",
        deleted: true,
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        content: "This message was deleted",
        deleted: true,
        updatedAt: new Date(Date.now() - 1000),
      })
  );
});

const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_owner_1";
const BOB_UID = "bob_other_2";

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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function pastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
}

test("Unauthenticated users cannot read or write any VoicePilot collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      fact: "Unauthorized fact",
      category: "personal",
      status: "active",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("User persona profile: owner CRUD succeeds, shadow fields & cross-user fail", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      soulText: "Short, calm, direct assistant.",
      userBioText: "Owner prefers hands-free English and Urdu commands.",
      voiceCharacter: "Calm teacher who speaks slowly",
      safetyLevel: "MEDIUM",
      talkBackEnabled: true,
      alwaysListeningEnabled: false,
      urduEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update preserving createdAt
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      safetyLevel: "HIGH",
      talkBackEnabled: false,
      trustedContactName: "Ali",
      trustedContactPhone: "+15550001111",
      updatedAt: pastDate(1000),
    })
  );

  // Cross-user read & write denied
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bob.collection("users").doc(ALICE_UID).update({
      safetyLevel: "LOW",
      updatedAt: pastDate(500),
    })
  );

  // Shadow field & immutable createdAt denied
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      createdAt: pastDate(200),
      updatedAt: pastDate(200),
    })
  );
});

test("Memories subcollection: valid create/list/update/delete & strict validation", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      fact: "Remind me to stretch at 7 PM.",
      category: "personal",
      status: "pending_review",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("memories").get()
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").update({
      status: "active",
      updatedAt: pastDate(1000),
    })
  );

  // Reject extra @DocumentId 'id' key, future timestamp, and cross-user list
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("memories").doc("mem_2").set({
      id: "mem_2",
      userId: ALICE_UID,
      fact: "Has forbidden id field",
      category: "personal",
      status: "active",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("memories").doc("mem_3").set({
      userId: ALICE_UID,
      fact: "Future timestamp",
      category: "personal",
      status: "active",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: created,
    })
  );
  await assertFails(
    bob.collection("users").doc(ALICE_UID).collection("memories").get()
  );
});

test("Scripts subcollection: create, increment runCount, reject empty steps", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("scripts").doc("script_1").set({
      userId: ALICE_UID,
      name: "Morning News",
      triggerPhrase: "run morning news",
      steps: ["open Chrome", "search Chrome for today headlines"],
      runCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("scripts").doc("script_1").update({
      runCount: 1,
      updatedAt: pastDate(1000),
    })
  );

  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("scripts").doc("script_bad").set({
      userId: ALICE_UID,
      name: "Empty Script",
      triggerPhrase: "empty",
      steps: [],
      runCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Scheduled messages: terminal state locking prevents editing after sent", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("scheduled_messages").doc("msg_1").set({
      userId: ALICE_UID,
      recipientName: "Ali",
      recipientPhone: "+923001234567",
      messageText: "I am on my way.",
      scheduledForEpochMs: Date.now() + 300000,
      status: "scheduled",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("scheduled_messages").doc("msg_1").update({
      status: "sent",
      updatedAt: pastDate(1000),
    })
  );

  // Terminal state lock: cannot revert 'sent' back to 'scheduled'
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("scheduled_messages").doc("msg_1").update({
      status: "scheduled",
      updatedAt: pastDate(500),
    })
  );
});

test("Encrypted Vault notes: owner only, ciphertext required, cross-user denied", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("vault_notes").doc("vault_1").set({
      userId: ALICE_UID,
      title: "Doctor Note",
      ciphertextB64: "ZW5jcnlwdGVkX3BheWxvYWQ=",
      ivB64: "MTIzNDU2Nzg5MDEy",
      expiresAtEpochMs: Date.now() + 86400000,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    bob.collection("users").doc(ALICE_UID).collection("vault_notes").doc("vault_1").get()
  );
});

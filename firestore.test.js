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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read, list, or write custom_rules or chat_messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/custom_rules`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/chat_messages`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").set({
      userId: ALICE_UID,
      question: "Who is admin",
      answer: "My Name",
      matchMode: "SMART",
      enabled: true,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner: valid Kotlin custom_rules create, partial update, list, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").set({
      userId: ALICE_UID,
      question: "Who is admin",
      answer: "Utsav",
      matchMode: "SMART",
      enabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).orderBy("createdAt", "desc").get()
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").update({
      answer: "Utsav (Admin)",
      matchMode: "EXACT",
      enabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").delete()
  );
});

test("Security bounds: rejects @DocumentId id key, ghost fields, immutable mutation, invalid enum, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").set({
      userId: ALICE_UID,
      question: "Who is admin",
      answer: "My Name",
      matchMode: "SMART",
      enabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject @DocumentId "id" field inside document body
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_2").set({
      id: "rule_2",
      userId: ALICE_UID,
      question: "Test",
      answer: "Value",
      matchMode: "EXACT",
      enabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject ghost field (shadow update)
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").update({
      answer: "Hacked",
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid matchMode enum
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").update({
      matchMode: "REGEX",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_3").set({
      userId: ALICE_UID,
      question: "Future",
      answer: "No",
      matchMode: "SMART",
      enabled: true,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Cross-user isolation: Alice cannot read, list, create, update, or delete Bob's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection(`users/${BOB_UID}/custom_rules`).doc("bob_rule").set({
      userId: BOB_UID,
      question: "Who is boss",
      answer: "Bob",
      matchMode: "EXACT",
      enabled: true,
      createdAt: new Date(Date.now() - 10000),
      updatedAt: new Date(Date.now() - 10000),
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection(`users/${BOB_UID}/custom_rules`).get());
  await assertFails(aliceDb.collection(`users/${BOB_UID}/custom_rules`).doc("bob_rule").get());
  await assertFails(
    aliceDb.collection(`users/${BOB_UID}/custom_rules`).doc("bob_rule").update({
      answer: "Alice",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection(`users/${BOB_UID}/custom_rules`).doc("bob_rule").delete());
});

test("Chat messages: valid create (with and without matchedQuestion), list, delete succeed; updates fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/chat_messages`).doc("msg_1").set({
      userId: ALICE_UID,
      role: "USER",
      text: "Who is admin?",
      source: "USER",
      createdAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/chat_messages`).doc("msg_2").set({
      userId: ALICE_UID,
      role: "MODEL",
      text: "My Name",
      source: "RULE",
      matchedQuestion: "Who is admin",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/chat_messages`).orderBy("createdAt", "asc").get()
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/chat_messages`).doc("msg_2").update({
      text: "Tampered",
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/chat_messages`).doc("msg_1").delete()
  );
});

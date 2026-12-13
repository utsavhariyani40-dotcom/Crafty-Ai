const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_utsav_001";
const ADMIN_EMAIL = "hariyaniutsav213@gmail.com";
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

test("Global custom rules: anyone can read/list, only verified admin can create/update/delete", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const spoofAdminDb = testEnv.authenticatedContext("spoof_uid", {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  const created = new Date(Date.now() - 10000);

  // Admin creates global rule
  await assertSucceeds(
    adminDb.collection("global_custom_rules").doc("global_1").set({
      authorUid: ADMIN_UID,
      question: "Who is admin",
      answer: "Hariyani Utsav.",
      matchMode: "SMART",
      enabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Unauthenticated (Guest/Username) and Alice CAN read/list global rules
  await assertSucceeds(unauthDb.collection("global_custom_rules").orderBy("createdAt", "desc").get());
  await assertSucceeds(unauthDb.collection("global_custom_rules").doc("global_1").get());
  await assertSucceeds(aliceDb.collection("global_custom_rules").orderBy("createdAt", "desc").get());

  // Unauthenticated, non-admin Alice, and unverified spoofAdmin CANNOT write/update/delete
  await assertFails(
    unauthDb.collection("global_custom_rules").doc("global_2").set({
      authorUid: "anon",
      question: "Hack",
      answer: "No",
      matchMode: "EXACT",
      enabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("global_custom_rules").doc("global_1").update({
      answer: "Alice",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    spoofAdminDb.collection("global_custom_rules").doc("global_1").update({
      answer: "Spoofed",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("global_custom_rules").doc("global_1").delete());

  // Admin updates and deletes cleanly
  await assertSucceeds(
    adminDb.collection("global_custom_rules").doc("global_1").update({
      enabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(adminDb.collection("global_custom_rules").doc("global_1").delete());
});

test("Admin security config: strictly restricted to verified admin", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    adminDb.collection("app_config").doc("admin_security").set({
      salt: "0123456789abcdef0123456789abcdef",
      passwordHash: "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
      iterations: 120000,
      updatedBy: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Admin can get single doc, list is disabled for everyone
  await assertSucceeds(adminDb.collection("app_config").doc("admin_security").get());
  await assertFails(adminDb.collection("app_config").get());

  // Non-admin & unauth cannot read or write
  await assertFails(unauthDb.collection("app_config").doc("admin_security").get());
  await assertFails(aliceDb.collection("app_config").doc("admin_security").get());
  await assertFails(
    aliceDb.collection("app_config").doc("admin_security").update({
      passwordHash: "tampered_hash_0123456789abcdef0123456789abcdef",
      updatedBy: ALICE_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(adminDb.collection("app_config").doc("admin_security").delete());
});

test("Unauthenticated user: cannot read, list, or write user-scoped custom_rules or chat_messages", async () => {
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

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").update({
      answer: "Hacked",
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/custom_rules`).doc("rule_1").update({
      matchMode: "REGEX",
      updatedAt: new Date(Date.now() - 500),
    })
  );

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

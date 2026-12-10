const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { describe, test, before, after, beforeEach } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const TASK_ID_1 = "550e8400-e29b-41d4-a716-446655440001";
const TASK_ID_2 = "550e8400-e29b-41d4-a716-446655440002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validTaskPayload(overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    title: "Draft monthly goals",
    status: "OPEN",
    loggedDate: "2026-11-29",
    activeMonth: "2026-11",
    carryoverCount: 0,
    sortOrder: 0,
    clientCreatedAtEpochMillis: Date.now() - 2000,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validMetaPayload(overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    activeYearMonth: "2026-11",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function fieldValue(db) {
  return db.app.firebase.firestore.FieldValue;
}

describe("Firestore Security Rules", () => {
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

// --- UNAUTHENTICATED & CROSS-USER ISOLATION ---

test("Unauthenticated user cannot read or write tasks or journal_meta", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("tasks").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tasks")
      .doc(TASK_ID_1)
      .set(validTaskPayload())
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("journal_meta")
      .doc("state")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("journal_meta")
      .doc("state")
      .set(validMetaPayload())
  );
});

test("Cross-user isolation: Alice cannot read, list, create, update, or delete Bob's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const adminDb = context.firestore();
    await adminDb
      .collection("users")
      .doc(BOB_UID)
      .collection("journal_meta")
      .doc("state")
      .set(validMetaPayload());
    await adminDb
      .collection("users")
      .doc(BOB_UID)
      .collection("tasks")
      .doc(TASK_ID_1)
      .set(validTaskPayload());
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("journal_meta")
      .doc("state")
      .get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("tasks").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("tasks")
      .doc(TASK_ID_1)
      .get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("tasks")
      .doc(TASK_ID_1)
      .update({
        title: "Hijacked",
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("tasks")
      .doc(TASK_ID_2)
      .set(validTaskPayload())
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("tasks")
      .doc(TASK_ID_1)
      .delete()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("journal_meta")
      .doc("state")
      .delete()
  );
});

// --- JOURNAL META RULES ---

test("Owner can create, update, and idempotently delete journal_meta/state, but cannot write invalid data or touch other docs", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const metaRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("journal_meta")
    .doc("state");

  const initialCreatedAt = new Date(Date.now() - 5000);
  await assertSucceeds(
    metaRef.set(
      validMetaPayload({
        createdAt: initialCreatedAt,
        updatedAt: initialCreatedAt,
      })
    )
  );
  await assertSucceeds(metaRef.get());

  // Valid daily reflection date update
  await assertSucceeds(
    metaRef.update({
      lastDailyReflectionDate: "2026-11-29",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Valid atomic monthly rollover update advancing activeYearMonth & lastDailyReflectionDate
  await assertSucceeds(
    metaRef.update({
      activeYearMonth: "2026-12",
      lastDailyReflectionDate: "2026-12-01",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Valid undo clearing optional lastDailyReflectionDate while preserving createdAt
  await assertSucceeds(
    metaRef.set({
      activeYearMonth: "2026-12",
      createdAt: initialCreatedAt,
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Reject backward activeYearMonth rollback (update and full-doc set)
  await assertFails(
    metaRef.update({
      activeYearMonth: "2026-11",
      updatedAt: new Date(Date.now() - 700),
    })
  );
  await assertFails(
    metaRef.set({
      activeYearMonth: "2026-11",
      createdAt: initialCreatedAt,
      updatedAt: new Date(Date.now() - 650),
    })
  );

  // Valid year-boundary forward advance, followed by rejecting cross-year rollback
  await assertSucceeds(
    metaRef.update({
      activeYearMonth: "2027-01",
      updatedAt: new Date(Date.now() - 600),
    })
  );
  await assertFails(
    metaRef.update({
      activeYearMonth: "2026-12",
      updatedAt: new Date(Date.now() - 550),
    })
  );

  // Reject invalid month format
  await assertFails(
    metaRef.update({
      activeYearMonth: "2027-13",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid lastDailyReflectionDate formats & null
  await assertFails(
    metaRef.update({
      lastDailyReflectionDate: "2026-13-40",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    metaRef.update({
      lastDailyReflectionDate: "2026-12",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    metaRef.update({
      lastDailyReflectionDate: null,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field on journal_meta
  await assertFails(
    metaRef.update({
      reflectionStreak: 5,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    metaRef.update({
      activeYearMonth: "2027-02",
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject non-'state' meta document ID
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("journal_meta")
      .doc("other")
      .set(validMetaPayload())
  );

  // Reject delete of non-'state' meta document ID
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("journal_meta")
      .doc("other")
      .delete()
  );

  // Allow owner to delete journal_meta/state idempotently (used for account deletion, even when already missing)
  await assertSucceeds(metaRef.delete());
  await assertSucceeds(metaRef.delete());
});

// --- TASK CREATE, VALIDATION, AND ACTION-BASED UPDATES ---

test("Owner can create valid Kotlin task payloads (with and without optional fields) and reject invalid payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tasksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks");

  // Minimal task payload matching Kotlin toCreateMap() (no id, no null optional keys)
  await assertSucceeds(tasksCol.doc(TASK_ID_1).set(validTaskPayload()));

  // Carried-over task payload with optional targetDate & originTaskId
  await assertSucceeds(
    tasksCol.doc(TASK_ID_2).set(
      validTaskPayload({
        activeMonth: "2026-12",
        targetDate: "2026-12-10",
        carryoverCount: 1,
        originTaskId: TASK_ID_1,
      })
    )
  );

  // Undo restore of deleted DONE and CROSSED_OUT tasks remains allowed on create
  await assertSucceeds(
    tasksCol.doc("task-undo-done").set(
      validTaskPayload({
        status: "DONE",
        resolvedAtEpochMillis: Date.now() - 1000,
      })
    )
  );
  await assertSucceeds(
    tasksCol.doc("task-undo-crossed").set(
      validTaskPayload({
        status: "CROSSED_OUT",
        resolvedAtEpochMillis: Date.now() - 1000,
      })
    )
  );

  // Reject creating tasks directly in MIGRATED status
  await assertFails(
    tasksCol.doc("task-create-migrated").set(
      validTaskPayload({
        status: "MIGRATED",
        resolvedAtEpochMillis: Date.now() - 1000,
      })
    )
  );

  // Reject carryoverCount > 0 without originTaskId
  await assertFails(
    tasksCol.doc("task-carryover-no-origin").set(
      validTaskPayload({
        carryoverCount: 1,
      })
    )
  );

  // Reject carryoverCount == 0 with unexpected originTaskId
  await assertFails(
    tasksCol.doc("task-fresh-with-origin").set(
      validTaskPayload({
        carryoverCount: 0,
        originTaskId: TASK_ID_1,
      })
    )
  );

  // Reject self-referential originTaskId == taskId
  await assertFails(
    tasksCol.doc("task-self-origin").set(
      validTaskPayload({
        carryoverCount: 1,
        originTaskId: "task-self-origin",
      })
    )
  );

  // Reject @DocumentId 'id' field inside body
  await assertFails(
    tasksCol
      .doc("task-with-id-field")
      .set(validTaskPayload({ id: "task-with-id-field" }))
  );

  // Reject ghost field (Shadow Update / Create test)
  await assertFails(
    tasksCol
      .doc("task-ghost-field")
      .set(validTaskPayload({ isVerified: true }))
  );

  // Reject blank, whitespace-only, or oversized title (> 500 chars)
  await assertFails(
    tasksCol.doc("task-blank-title").set(validTaskPayload({ title: "" }))
  );
  await assertFails(
    tasksCol.doc("task-spaces-title").set(validTaskPayload({ title: "   " }))
  );
  await assertFails(
    tasksCol
      .doc("task-tabs-newlines-title")
      .set(validTaskPayload({ title: " \t\n " }))
  );
  await assertFails(
    tasksCol
      .doc("task-long-title")
      .set(validTaskPayload({ title: "a".repeat(501) }))
  );

  // Reject future server timestamp spoofing
  await assertFails(
    tasksCol.doc("task-future-ts").set(
      validTaskPayload({
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
    )
  );

  // Reject invalid status enum
  await assertFails(
    tasksCol
      .doc("task-bad-status")
      .set(validTaskPayload({ status: "ARCHIVED" }))
  );
});

test("Owner can perform single-write atomic task updates (details, status, or combined), while terminal MIGRATED and immutable fields stay locked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tasksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks");
  const taskRef = tasksCol.doc(TASK_ID_1);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("journal_meta")
      .doc("state")
      .set(validMetaPayload())
  );
  await assertSucceeds(taskRef.set(validTaskPayload()));

  // Action 1: Edit title & targetDate
  await assertSucceeds(
    taskRef.update({
      title: "Refine Q4 goals",
      targetDate: "2026-12-03",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject updating title to whitespace-only
  await assertFails(
    taskRef.update({
      title: "   \t\n ",
      updatedAt: new Date(Date.now() - 950),
    })
  );

  // Carried-over task updates succeed while immutable carryover/origin stay intact
  const carriedRef = tasksCol.doc(TASK_ID_2);
  await assertSucceeds(
    carriedRef.set(
      validTaskPayload({
        activeMonth: "2026-12",
        carryoverCount: 1,
        originTaskId: TASK_ID_1,
      })
    )
  );
  await assertSucceeds(
    carriedRef.update({
      title: "Updated carried task",
      updatedAt: new Date(Date.now() - 920),
    })
  );

  // Action 2: Mark DONE with resolvedAtEpochMillis
  await assertSucceeds(
    taskRef.update({
      status: "DONE",
      resolvedAtEpochMillis: Date.now() - 900,
      updatedAt: new Date(Date.now() - 900),
    })
  );

  // Combined details + status update succeeds atomically in a single Firestore write
  await assertSucceeds(
    taskRef.update({
      title: "Reopened with refined title",
      targetDate: "2026-12-08",
      sortOrder: 3,
      status: "OPEN",
      resolvedAtEpochMillis: fieldValue(aliceDb).delete(),
      updatedAt: new Date(Date.now() - 800),
    })
  );
  const afterCombined = (await taskRef.get()).data();
  assert.equal(afterCombined.title, "Reopened with refined title");
  assert.equal(afterCombined.targetDate, "2026-12-08");
  assert.equal(afterCombined.sortOrder, 3);
  assert.equal(afterCombined.status, "OPEN");
  assert.equal("resolvedAtEpochMillis" in afterCombined, false);

  // Reject ghost field even when mixed with allowed mutable fields
  await assertFails(
    taskRef.update({
      title: "Sneaky ghost update",
      status: "DONE",
      isVerified: true,
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Reject mutating immutable activeMonth or createdAt
  await assertFails(
    taskRef.update({
      activeMonth: "2026-12",
      updatedAt: new Date(Date.now() - 800),
    })
  );
  await assertFails(
    taskRef.update({
      createdAt: new Date(Date.now() - 800),
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Action 2: Mark MIGRATED during monthly rollover (terminal state)
  await assertSucceeds(
    taskRef.update({
      status: "MIGRATED",
      resolvedAtEpochMillis: Date.now() - 700,
      updatedAt: new Date(Date.now() - 700),
    })
  );

  // Terminal state lock: MIGRATED tasks can never be modified or deleted while journal_meta/state exists
  await assertFails(
    taskRef.update({
      status: "OPEN",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    taskRef.update({
      title: "Mutate archived task",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(taskRef.delete());
});

test("Owner can delete non-migrated or missing tasks, cannot delete active MIGRATED tasks, and can run all Kotlin repository queries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const metaRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("journal_meta")
    .doc("state");
  const tasksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks");

  await assertSucceeds(metaRef.set(validMetaPayload()));

  await assertSucceeds(
    tasksCol.doc(TASK_ID_1).set(validTaskPayload({ activeMonth: "2026-10" }))
  );
  await assertSucceeds(
    tasksCol.doc(TASK_ID_2).set(validTaskPayload({ activeMonth: "2026-11" }))
  );
  await assertSucceeds(
    tasksCol.doc("task-done-del").set(
      validTaskPayload({
        status: "DONE",
        resolvedAtEpochMillis: Date.now() - 1000,
      })
    )
  );
  await assertSucceeds(
    tasksCol.doc("task-crossed-del").set(
      validTaskPayload({
        status: "CROSSED_OUT",
        resolvedAtEpochMillis: Date.now() - 1000,
      })
    )
  );

  // Mirror Kotlin FirestoreTaskRepository queries
  await assertSucceeds(
    tasksCol.where("activeMonth", ">=", "2026-11").get()
  );
  await assertSucceeds(
    tasksCol.where("status", "==", "OPEN").where("activeMonth", "<", "2026-11").get()
  );
  await assertSucceeds(
    tasksCol.where("activeMonth", "<", "2026-11").get()
  );
  await assertSucceeds(
    tasksCol.where("activeMonth", "==", "2026-10").get()
  );
  await assertSucceeds(tasksCol.get());

  // Delete OPEN, DONE, and CROSSED_OUT tasks
  await assertSucceeds(tasksCol.doc(TASK_ID_2).delete());
  await assertSucceeds(tasksCol.doc("task-done-del").delete());
  await assertSucceeds(tasksCol.doc("task-crossed-del").delete());

  // Idempotent delete of a non-existent document succeeds for the owner
  await assertSucceeds(tasksCol.doc("task-does-not-exist").delete());

  // Transition TASK_ID_1 to MIGRATED and verify delete is rejected
  await assertSucceeds(
    tasksCol.doc(TASK_ID_1).update({
      status: "MIGRATED",
      resolvedAtEpochMillis: Date.now() - 500,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(tasksCol.doc(TASK_ID_1).delete());
});

// --- FIELDVALUE.DELETE() VIA PARTIAL .UPDATE(...) ---

test("Owner can clear optional fields with FieldValue.delete() via .update() and cannot delete required fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const FieldValue = fieldValue(aliceDb);
  const metaRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("journal_meta")
    .doc("state");
  const taskRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks")
    .doc(TASK_ID_1);

  await assertSucceeds(
    metaRef.set(
      validMetaPayload({
        lastDailyReflectionDate: "2026-11-29",
      })
    )
  );
  await assertSucceeds(
    taskRef.set(
      validTaskPayload({
        status: "DONE",
        targetDate: "2026-12-05",
        resolvedAtEpochMillis: Date.now() - 1000,
      })
    )
  );

  // Action 1: Delete optional targetDate via FieldValue.delete()
  await assertSucceeds(
    taskRef.update({
      title: "Goal without deadline",
      sortOrder: 2,
      targetDate: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  const afterClearTarget = (await taskRef.get()).data();
  assert.equal(afterClearTarget.title, "Goal without deadline");
  assert.equal("targetDate" in afterClearTarget, false);

  // Action 2: Reopen DONE task and delete resolvedAtEpochMillis via FieldValue.delete()
  await assertSucceeds(
    taskRef.update({
      status: "OPEN",
      resolvedAtEpochMillis: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  const afterReopen = (await taskRef.get()).data();
  assert.equal(afterReopen.status, "OPEN");
  assert.equal("resolvedAtEpochMillis" in afterReopen, false);

  // journal_meta/state: Clear optional lastDailyReflectionDate via FieldValue.delete()
  await assertSucceeds(
    metaRef.update({
      lastDailyReflectionDate: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  const afterClearReflection = (await metaRef.get()).data();
  assert.equal("lastDailyReflectionDate" in afterClearReflection, false);

  // Reject FieldValue.delete() on required or immutable task/meta fields
  await assertFails(
    taskRef.update({
      title: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertFails(
    taskRef.update({
      status: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertFails(
    taskRef.update({
      createdAt: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertSucceeds(
    taskRef.update({
      targetDate: "2026-12-15",
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  // Clearing targetDate while transitioning status succeeds atomically in a single update
  await assertSucceeds(
    taskRef.update({
      targetDate: FieldValue.delete(),
      status: "DONE",
      resolvedAtEpochMillis: Date.now() - 500,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  const afterAtomicClearAndDone = (await taskRef.get()).data();
  assert.equal(afterAtomicClearAndDone.status, "DONE");
  assert.equal("targetDate" in afterAtomicClearAndDone, false);
  await assertFails(
    metaRef.update({
      activeYearMonth: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertFails(
    metaRef.update({
      createdAt: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
});

// --- NUMERIC, STRING, DATE & ID BOUNDARY LIMITS ---

test("Task and ID boundary limits are strictly enforced on create, read, and update", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const FieldValue = fieldValue(aliceDb);
  const tasksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks");

  // Minimum valid boundaries (1-char ID, 1-char title, 0 counters/timestamps)
  await assertSucceeds(
    tasksCol.doc("a").set(
      validTaskPayload({
        title: "x",
        carryoverCount: 0,
        sortOrder: 0,
        clientCreatedAtEpochMillis: 0,
        resolvedAtEpochMillis: 0,
      })
    )
  );

  // Maximum valid boundaries (128-char ID, 500-char title, carryoverCount 1000, sortOrder 1_000_000)
  const maxValidId = "a_-" + "b".repeat(125);
  const maxValidOriginId = "o_-" + "c".repeat(125);
  await assertSucceeds(
    tasksCol.doc(maxValidId).set(
      validTaskPayload({
        title: "t".repeat(500),
        carryoverCount: 1000,
        originTaskId: maxValidOriginId,
        sortOrder: 1000000,
      })
    )
  );

  // Action 1 update at max boundaries succeeds, while exceeding fails
  await assertSucceeds(
    tasksCol.doc("a").update({
      title: "m".repeat(500),
      sortOrder: 1000000,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertFails(
    tasksCol.doc("a").update({
      title: "m".repeat(501),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertFails(
    tasksCol.doc("a").update({
      sortOrder: -1,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertFails(
    tasksCol.doc("a").update({
      sortOrder: 1000001,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );

  // Numeric out-of-bounds and non-integer values rejected on create & Action 2 update
  await assertFails(
    tasksCol.doc("bad-carryover-neg").set(validTaskPayload({ carryoverCount: -1 }))
  );
  await assertFails(
    tasksCol.doc("bad-carryover-high").set(
      validTaskPayload({
        carryoverCount: 1001,
        originTaskId: TASK_ID_1,
      })
    )
  );
  await assertFails(
    tasksCol.doc("bad-carryover-float").set(
      validTaskPayload({
        carryoverCount: 1.5,
        originTaskId: TASK_ID_1,
      })
    )
  );
  await assertFails(
    tasksCol.doc("bad-sort-neg").set(validTaskPayload({ sortOrder: -1 }))
  );
  await assertFails(
    tasksCol.doc("bad-sort-high").set(validTaskPayload({ sortOrder: 1000001 }))
  );
  await assertFails(
    tasksCol.doc("bad-sort-float").set(validTaskPayload({ sortOrder: 1.5 }))
  );
  await assertFails(
    tasksCol
      .doc("bad-created-millis-neg")
      .set(validTaskPayload({ clientCreatedAtEpochMillis: -1 }))
  );
  await assertFails(
    tasksCol
      .doc("bad-resolved-millis-neg")
      .set(validTaskPayload({ resolvedAtEpochMillis: -1 }))
  );
  await assertFails(
    tasksCol.doc("a").update({
      status: "DONE",
      resolvedAtEpochMillis: -1,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );

  // ID length (> 128) and character-set violations rejected on taskId and originTaskId
  const tooLongId = "d".repeat(129);
  await assertFails(tasksCol.doc(tooLongId).set(validTaskPayload()));
  await assertFails(tasksCol.doc(tooLongId).get());
  await assertFails(tasksCol.doc("task.with.dot").set(validTaskPayload()));
  await assertFails(tasksCol.doc("task with space").set(validTaskPayload()));
  await assertFails(tasksCol.doc("task$invalid").set(validTaskPayload()));
  await assertFails(tasksCol.doc("task.with.dot").get());

  await assertFails(
    tasksCol.doc("bad-origin-len").set(
      validTaskPayload({
        carryoverCount: 1,
        originTaskId: tooLongId,
      })
    )
  );
  await assertFails(
    tasksCol.doc("bad-origin-chars").set(
      validTaskPayload({
        carryoverCount: 1,
        originTaskId: "origin.with.dot",
      })
    )
  );

  // Invalid date/month formats rejected
  await assertFails(
    tasksCol.doc("bad-logged-date").set(validTaskPayload({ loggedDate: "2026-00-10" }))
  );
  await assertFails(
    tasksCol.doc("bad-active-month").set(validTaskPayload({ activeMonth: "2026-00" }))
  );
  await assertFails(
    tasksCol.doc("bad-target-date").set(validTaskPayload({ targetDate: "2026-13-01" }))
  );
  await assertFails(
    tasksCol.doc("null-target-date").set(validTaskPayload({ targetDate: null }))
  );
});

// --- ATOMIC BATCH ROLLOVER WRITES ---

test("Monthly rollover batch writes succeed atomically for both existing and first-time journal_meta/state", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const FieldValue = fieldValue(aliceDb);
  const userDoc = aliceDb.collection("users").doc(ALICE_UID);
  const tasksCol = userDoc.collection("tasks");
  const metaRef = userDoc.collection("journal_meta").doc("state");

  // Scenario A: Existing journal_meta/state + multiple prior-month tasks triaged in one batch
  await assertSucceeds(metaRef.set(validMetaPayload({ activeYearMonth: "2026-11" })));
  await assertSucceeds(tasksCol.doc("nov-migrate").set(validTaskPayload({ activeMonth: "2026-11" })));
  await assertSucceeds(tasksCol.doc("nov-cross").set(validTaskPayload({ activeMonth: "2026-11" })));
  await assertSucceeds(tasksCol.doc("nov-done").set(validTaskPayload({ activeMonth: "2026-11" })));

  const resolvedAtMillis = Date.now() - 500;
  const rolloverBatch = aliceDb.batch();
  rolloverBatch.update(tasksCol.doc("nov-migrate"), {
    status: "MIGRATED",
    resolvedAtEpochMillis: resolvedAtMillis,
    updatedAt: FieldValue.serverTimestamp(),
  });
  rolloverBatch.update(tasksCol.doc("nov-cross"), {
    status: "CROSSED_OUT",
    resolvedAtEpochMillis: resolvedAtMillis,
    updatedAt: FieldValue.serverTimestamp(),
  });
  rolloverBatch.update(tasksCol.doc("nov-done"), {
    status: "DONE",
    resolvedAtEpochMillis: resolvedAtMillis,
    updatedAt: FieldValue.serverTimestamp(),
  });
  rolloverBatch.set(
    tasksCol.doc("dec-carried"),
    validTaskPayload({
      title: "Draft monthly goals",
      activeMonth: "2026-12",
      carryoverCount: 1,
      originTaskId: "nov-migrate",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  rolloverBatch.update(metaRef, {
    activeYearMonth: "2026-12",
    lastDailyReflectionDate: "2026-12-01",
    updatedAt: FieldValue.serverTimestamp(),
  });

  await assertSucceeds(rolloverBatch.commit());

  assert.equal((await tasksCol.doc("nov-migrate").get()).data().status, "MIGRATED");
  assert.equal((await tasksCol.doc("nov-cross").get()).data().status, "CROSSED_OUT");
  assert.equal((await tasksCol.doc("nov-done").get()).data().status, "DONE");
  const carriedData = (await tasksCol.doc("dec-carried").get()).data();
  assert.equal(carriedData.activeMonth, "2026-12");
  assert.equal(carriedData.carryoverCount, 1);
  assert.equal(carriedData.originTaskId, "nov-migrate");
  const metaData = (await metaRef.get()).data();
  assert.equal(metaData.activeYearMonth, "2026-12");
  assert.equal(metaData.lastDailyReflectionDate, "2026-12-01");

  // Scenario B: First-time rollover batch creating journal_meta/state when absent
  await testEnv.clearFirestore();
  await assertSucceeds(tasksCol.doc("oct-open").set(validTaskPayload({ activeMonth: "2026-10" })));

  const firstMetaBatch = aliceDb.batch();
  firstMetaBatch.update(tasksCol.doc("oct-open"), {
    status: "MIGRATED",
    resolvedAtEpochMillis: resolvedAtMillis,
    updatedAt: FieldValue.serverTimestamp(),
  });
  firstMetaBatch.set(
    tasksCol.doc("nov-carried"),
    validTaskPayload({
      activeMonth: "2026-11",
      carryoverCount: 1,
      originTaskId: "oct-open",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  firstMetaBatch.set(metaRef, {
    activeYearMonth: "2026-11",
    lastDailyReflectionDate: "2026-11-01",
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });

  await assertSucceeds(firstMetaBatch.commit());
  assert.equal((await metaRef.get()).data().activeYearMonth, "2026-11");
  assert.equal((await tasksCol.doc("oct-open").get()).data().status, "MIGRATED");
  assert.equal((await tasksCol.doc("nov-carried").get()).data().originTaskId, "oct-open");
});

test("Monthly rollover batch rejects atomically with zero partial writes when any operation violates rules", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const FieldValue = fieldValue(aliceDb);
  const userDoc = aliceDb.collection("users").doc(ALICE_UID);
  const tasksCol = userDoc.collection("tasks");
  const metaRef = userDoc.collection("journal_meta").doc("state");

  await assertSucceeds(metaRef.set(validMetaPayload({ activeYearMonth: "2026-11" })));
  await assertSucceeds(tasksCol.doc("nov-open").set(validTaskPayload({ activeMonth: "2026-11" })));

  // Failure 1: Backward activeYearMonth aborts sibling task migration and target creation
  const backwardBatch = aliceDb.batch();
  backwardBatch.update(tasksCol.doc("nov-open"), {
    status: "MIGRATED",
    resolvedAtEpochMillis: Date.now() - 500,
    updatedAt: FieldValue.serverTimestamp(),
  });
  backwardBatch.set(
    tasksCol.doc("should-not-exist"),
    validTaskPayload({
      activeMonth: "2026-12",
      carryoverCount: 1,
      originTaskId: "nov-open",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  backwardBatch.update(metaRef, {
    activeYearMonth: "2026-10",
    updatedAt: FieldValue.serverTimestamp(),
  });
  await assertFails(backwardBatch.commit());
  assert.equal((await tasksCol.doc("nov-open").get()).data().status, "OPEN");
  assert.equal((await tasksCol.doc("should-not-exist").get()).exists, false);
  assert.equal((await metaRef.get()).data().activeYearMonth, "2026-11");

  // Failure 2: Self-referential originTaskId aborts valid sibling meta advance
  const badOriginBatch = aliceDb.batch();
  badOriginBatch.set(
    tasksCol.doc("self-ref-target"),
    validTaskPayload({
      activeMonth: "2026-12",
      carryoverCount: 1,
      originTaskId: "self-ref-target",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  badOriginBatch.update(metaRef, {
    activeYearMonth: "2026-12",
    updatedAt: FieldValue.serverTimestamp(),
  });
  await assertFails(badOriginBatch.commit());
  assert.equal((await metaRef.get()).data().activeYearMonth, "2026-11");

  // Failure 3: Attempting to close an already-MIGRATED task aborts sibling meta advance
  await assertSucceeds(
    tasksCol.doc("nov-open").update({
      status: "MIGRATED",
      resolvedAtEpochMillis: Date.now() - 400,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  const terminalLockBatch = aliceDb.batch();
  terminalLockBatch.update(tasksCol.doc("nov-open"), {
    status: "CROSSED_OUT",
    resolvedAtEpochMillis: Date.now() - 300,
    updatedAt: FieldValue.serverTimestamp(),
  });
  terminalLockBatch.update(metaRef, {
    activeYearMonth: "2026-12",
    updatedAt: FieldValue.serverTimestamp(),
  });
  await assertFails(terminalLockBatch.commit());
  assert.equal((await tasksCol.doc("nov-open").get()).data().status, "MIGRATED");
  assert.equal((await metaRef.get()).data().activeYearMonth, "2026-11");

  // Failure 4: Transitioning DONE or CROSSED_OUT to MIGRATED is rejected (only OPEN -> MIGRATED is valid)
  await assertSucceeds(
    tasksCol.doc("nov-done").set(
      validTaskPayload({
        activeMonth: "2026-11",
        status: "DONE",
        resolvedAtEpochMillis: Date.now() - 500,
      })
    )
  );
  await assertSucceeds(
    tasksCol.doc("nov-crossed").set(
      validTaskPayload({
        activeMonth: "2026-11",
        status: "CROSSED_OUT",
        resolvedAtEpochMillis: Date.now() - 500,
      })
    )
  );
  await assertFails(
    tasksCol.doc("nov-done").update({
      status: "MIGRATED",
      resolvedAtEpochMillis: Date.now() - 200,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertFails(
    tasksCol.doc("nov-crossed").update({
      status: "MIGRATED",
      resolvedAtEpochMillis: Date.now() - 200,
      updatedAt: FieldValue.serverTimestamp(),
    })
  );
  assert.equal((await tasksCol.doc("nov-done").get()).data().status, "DONE");
  assert.equal((await tasksCol.doc("nov-crossed").get()).data().status, "CROSSED_OUT");
});

// --- ACCOUNT DELETION (STATE-GATED MIGRATED UNLOCK) ---

test("Account deletion: deleting journal_meta/state unlocks owner deletion of MIGRATED tasks while keeping updates and cross-user deletes blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const metaRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("journal_meta")
    .doc("state");
  const tasksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks");

  await assertSucceeds(metaRef.set(validMetaPayload({ activeYearMonth: "2026-12" })));
  await assertSucceeds(tasksCol.doc(TASK_ID_1).set(validTaskPayload({ activeMonth: "2026-11" })));
  await assertSucceeds(tasksCol.doc(TASK_ID_2).set(validTaskPayload({ activeMonth: "2026-12" })));
  await assertSucceeds(
    tasksCol.doc(TASK_ID_1).update({
      status: "MIGRATED",
      resolvedAtEpochMillis: Date.now() - 500,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // While journal_meta/state exists, MIGRATED task cannot be deleted
  await assertFails(tasksCol.doc(TASK_ID_1).delete());

  // Step 1 of account deletion: owner deletes journal_meta/state
  await assertSucceeds(metaRef.delete());

  // Even after journal_meta/state is deleted, MIGRATED tasks remain immutable on update
  await assertFails(
    tasksCol.doc(TASK_ID_1).update({
      title: "Still immutable",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // And another user still cannot delete Alice's MIGRATED task
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("tasks")
      .doc(TASK_ID_1)
      .delete()
  );

  // Step 2 of account deletion: owner batch-deletes all remaining tasks including MIGRATED
  const wipeBatch = aliceDb.batch();
  wipeBatch.delete(tasksCol.doc(TASK_ID_1));
  wipeBatch.delete(tasksCol.doc(TASK_ID_2));
  await assertSucceeds(wipeBatch.commit());

  assert.equal((await metaRef.get()).exists, false);
  assert.equal((await tasksCol.get()).empty, true);
});
});

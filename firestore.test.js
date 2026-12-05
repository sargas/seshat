const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { describe, test, before, after, beforeEach } = require("node:test");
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
});

// --- JOURNAL META RULES ---

test("Owner can create and update journal_meta/state including lastDailyReflectionDate, but cannot delete or write invalid data", async () => {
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

  // Reject delete
  await assertFails(metaRef.delete());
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

test("Owner can perform Action 1 (edit details) and Action 2 (status transitions), while terminal MIGRATED and immutable fields stay locked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tasksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks");
  const taskRef = tasksCol.doc(TASK_ID_1);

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

  // Reject mixing Action 1 + Action 2 fields in one update
  await assertFails(
    taskRef.update({
      title: "Sneaky mixed update",
      status: "OPEN",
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

  // Terminal state lock: MIGRATED tasks can never be modified or deleted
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

test("Owner can delete non-migrated tasks, cannot delete MIGRATED or missing tasks, and can run all Kotlin repository queries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const tasksCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("tasks");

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

  // Reject deleting a non-existent document
  await assertFails(tasksCol.doc("task-does-not-exist").delete());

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
});

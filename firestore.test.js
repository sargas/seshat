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

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

function userRefs(db, uid = ALICE_UID) {
  const userDoc = db.collection("users").doc(uid);
  const metaCol = userDoc.collection("journal_meta");
  const tasksCol = userDoc.collection("tasks");
  const archivedMonthsCol = userDoc.collection("archived_months");
  return {
    metaRef: metaCol.doc("state"),
    metaDoc: (id) => metaCol.doc(id),
    tasksCol,
    taskRef: (id) => tasksCol.doc(id),
    archivedMonthsCol,
    archivedMonthRef: (monthId) => archivedMonthsCol.doc(monthId),
  };
}

function validTaskPayload(overrides = {}) {
  const now = pastDate();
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
  const now = pastDate();
  return {
    activeYearMonth: "2026-11",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validArchivedMonthPayload(monthId = "2026-11", overrides = {}) {
  return {
    yearMonth: monthId,
    archivedAt: pastDate(),
    ...overrides,
  };
}

function fieldValue(db) {
  return db.app.firebase.firestore.FieldValue;
}

async function expectFails(promise, label) {
  try {
    await assertFails(promise);
  } catch (err) {
    assert.fail(`${label}: ${err.message}`);
  }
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
    const { metaRef, tasksCol, taskRef } = userRefs(
      testEnv.unauthenticatedContext().firestore()
    );
    for (const [label, op] of [
      ["list tasks", () => tasksCol.get()],
      ["create task", () => taskRef(TASK_ID_1).set(validTaskPayload())],
      ["read journal_meta", () => metaRef.get()],
      ["write journal_meta", () => metaRef.set(validMetaPayload())],
    ]) {
      await expectFails(op(), `unauthenticated ${label}`);
    }
  });

  test("Cross-user isolation: Alice cannot read, list, create, update, or delete Bob's data", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const bob = userRefs(context.firestore(), BOB_UID);
      await bob.metaRef.set(validMetaPayload());
      await bob.taskRef(TASK_ID_1).set(validTaskPayload());
    });

    const bobAsAlice = userRefs(
      testEnv.authenticatedContext(ALICE_UID).firestore(),
      BOB_UID
    );
    for (const [label, op] of [
      ["read meta", () => bobAsAlice.metaRef.get()],
      ["list tasks", () => bobAsAlice.tasksCol.get()],
      ["get task", () => bobAsAlice.taskRef(TASK_ID_1).get()],
      [
        "update task",
        () =>
          bobAsAlice
            .taskRef(TASK_ID_1)
            .update({ title: "Hijacked", updatedAt: pastDate(1000) }),
      ],
      [
        "create task",
        () => bobAsAlice.taskRef(TASK_ID_2).set(validTaskPayload()),
      ],
      ["delete task", () => bobAsAlice.taskRef(TASK_ID_1).delete()],
      ["delete meta", () => bobAsAlice.metaRef.delete()],
    ]) {
      await expectFails(op(), `cross-user ${label}`);
    }
  });

  // --- JOURNAL META RULES ---

  test("Owner can create, update, and idempotently delete journal_meta/state, but cannot write invalid data or touch other docs", async () => {
    const { metaRef, metaDoc } = userRefs(
      testEnv.authenticatedContext(ALICE_UID).firestore()
    );

    const initialCreatedAt = pastDate(5000);
    await assertSucceeds(
      metaRef.set(
        validMetaPayload({
          createdAt: initialCreatedAt,
          updatedAt: initialCreatedAt,
        })
      )
    );
    await assertSucceeds(metaRef.get());

    // Valid daily reflection date update & atomic monthly rollover advance
    await assertSucceeds(
      metaRef.update({
        lastDailyReflectionDate: "2026-11-29",
        updatedAt: pastDate(2000),
      })
    );
    await assertSucceeds(
      metaRef.update({
        activeYearMonth: "2026-12",
        lastDailyReflectionDate: "2026-12-01",
        updatedAt: pastDate(1000),
      })
    );

    // Valid undo clearing optional lastDailyReflectionDate while preserving createdAt
    await assertSucceeds(
      metaRef.set({
        activeYearMonth: "2026-12",
        createdAt: initialCreatedAt,
        updatedAt: pastDate(800),
      })
    );

    // Reject backward activeYearMonth rollback (update and full-doc set)
    await expectFails(
      metaRef.update({ activeYearMonth: "2026-11", updatedAt: pastDate(700) }),
      "backward activeYearMonth via update"
    );
    await expectFails(
      metaRef.set({
        activeYearMonth: "2026-11",
        createdAt: initialCreatedAt,
        updatedAt: pastDate(650),
      }),
      "backward activeYearMonth via set"
    );

    // Valid year-boundary forward advance, followed by invalid meta updates
    await assertSucceeds(
      metaRef.update({ activeYearMonth: "2027-01", updatedAt: pastDate(600) })
    );
    for (const [caseName, payload] of [
      ["cross-year rollback", { activeYearMonth: "2026-12" }],
      ["invalid month format", { activeYearMonth: "2027-13" }],
      ["invalid reflection date", { lastDailyReflectionDate: "2026-13-40" }],
      ["partial reflection date", { lastDailyReflectionDate: "2026-12" }],
      ["null reflection date", { lastDailyReflectionDate: null }],
      ["ghost field on meta", { reflectionStreak: 5 }],
      [
        "immutable createdAt mutation",
        { activeYearMonth: "2027-02", createdAt: pastDate(500) },
      ],
    ]) {
      await expectFails(
        metaRef.update({ ...payload, updatedAt: pastDate(500) }),
        `meta update: ${caseName}`
      );
    }

    // Reject writes/deletes to non-'state' meta document IDs
    await expectFails(
      metaDoc("other").set(validMetaPayload()),
      "create non-state meta doc"
    );
    await expectFails(metaDoc("other").delete(), "delete non-state meta doc");

    // Allow owner to delete journal_meta/state idempotently (even when already missing)
    await assertSucceeds(metaRef.delete());
    await assertSucceeds(metaRef.delete());
  });

  // --- TASK CREATE, VALIDATION, AND ACTION-BASED UPDATES ---

  test("Owner can create valid Kotlin task payloads (with and without optional fields) and reject invalid payloads", async () => {
    const { taskRef } = userRefs(
      testEnv.authenticatedContext(ALICE_UID).firestore()
    );

    // Valid creates: minimal, carried-over with targetDate/originTaskId, and undo restores
    for (const [id, overrides] of [
      [TASK_ID_1, {}],
      [
        TASK_ID_2,
        {
          activeMonth: "2026-12",
          targetDate: "2026-12-10",
          carryoverCount: 1,
          originTaskId: TASK_ID_1,
        },
      ],
      [
        "task-undo-done",
        { status: "DONE", resolvedAtEpochMillis: Date.now() - 1000 },
      ],
      [
        "task-undo-crossed",
        { status: "CROSSED_OUT", resolvedAtEpochMillis: Date.now() - 1000 },
      ],
    ]) {
      await assertSucceeds(taskRef(id).set(validTaskPayload(overrides)));
    }

    const futureTs = new Date(Date.now() + 60000);
    for (const [caseName, docId, overrides] of [
      [
        "direct MIGRATED create",
        "task-create-migrated",
        { status: "MIGRATED", resolvedAtEpochMillis: Date.now() - 1000 },
      ],
      ["carryover without origin", "task-carryover-no-origin", { carryoverCount: 1 }],
      [
        "fresh task with origin",
        "task-fresh-with-origin",
        { carryoverCount: 0, originTaskId: TASK_ID_1 },
      ],
      [
        "self-referential origin",
        "task-self-origin",
        { carryoverCount: 1, originTaskId: "task-self-origin" },
      ],
      ["@DocumentId id in body", "task-with-id-field", { id: "task-with-id-field" }],
      ["ghost field", "task-ghost-field", { isVerified: true }],
      ["blank title", "task-blank-title", { title: "" }],
      ["spaces-only title", "task-spaces-title", { title: "   " }],
      ["tabs/newlines title", "task-tabs-newlines-title", { title: " \t\n " }],
      ["501-char title", "task-long-title", { title: "a".repeat(501) }],
      [
        "future server timestamps",
        "task-future-ts",
        { createdAt: futureTs, updatedAt: futureTs },
      ],
      ["invalid status enum", "task-bad-status", { status: "ARCHIVED" }],
    ]) {
      await expectFails(
        taskRef(docId).set(validTaskPayload(overrides)),
        `task create: ${caseName}`
      );
    }
  });

  test("Owner can perform single-write atomic task updates (details, status, or combined), while terminal MIGRATED and immutable fields stay locked", async () => {
    const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
    const { metaRef, taskRef } = userRefs(aliceDb);
    const task = taskRef(TASK_ID_1);

    await assertSucceeds(metaRef.set(validMetaPayload()));
    await assertSucceeds(task.set(validTaskPayload()));

    // Edit title & targetDate, reject whitespace-only title
    await assertSucceeds(
      task.update({
        title: "Refine Q4 goals",
        targetDate: "2026-12-03",
        updatedAt: pastDate(1000),
      })
    );
    await expectFails(
      task.update({ title: "   \t\n ", updatedAt: pastDate(950) }),
      "whitespace-only title update"
    );

    // Carried-over task updates succeed while immutable carryover/origin stay intact
    const carried = taskRef(TASK_ID_2);
    await assertSucceeds(
      carried.set(
        validTaskPayload({
          activeMonth: "2026-12",
          carryoverCount: 1,
          originTaskId: TASK_ID_1,
        })
      )
    );
    await assertSucceeds(
      carried.update({ title: "Updated carried task", updatedAt: pastDate(920) })
    );

    // Mark DONE, then combined details + reopen update atomically in a single write
    await assertSucceeds(
      task.update({
        status: "DONE",
        resolvedAtEpochMillis: Date.now() - 900,
        updatedAt: pastDate(900),
      })
    );
    await assertSucceeds(
      task.update({
        title: "Reopened with refined title",
        targetDate: "2026-12-08",
        sortOrder: 3,
        status: "OPEN",
        resolvedAtEpochMillis: fieldValue(aliceDb).delete(),
        updatedAt: pastDate(800),
      })
    );
    const afterCombined = (await task.get()).data();
    assert.equal(afterCombined.title, "Reopened with refined title");
    assert.equal(afterCombined.targetDate, "2026-12-08");
    assert.equal(afterCombined.sortOrder, 3);
    assert.equal(afterCombined.status, "OPEN");
    assert.equal("resolvedAtEpochMillis" in afterCombined, false);

    for (const [caseName, payload] of [
      [
        "ghost field mixed with allowed fields",
        { title: "Sneaky ghost update", status: "DONE", isVerified: true },
      ],
      ["immutable activeMonth", { activeMonth: "2026-12" }],
      ["immutable createdAt", { createdAt: pastDate(800) }],
    ]) {
      await expectFails(
        task.update({ ...payload, updatedAt: pastDate(800) }),
        `active task update: ${caseName}`
      );
    }

    // Mark MIGRATED (terminal state) and verify updates & delete are locked while journal_meta/state exists
    await assertSucceeds(
      task.update({
        status: "MIGRATED",
        resolvedAtEpochMillis: Date.now() - 700,
        updatedAt: pastDate(700),
      })
    );
    for (const [caseName, payload] of [
      ["reopen MIGRATED task", { status: "OPEN" }],
      ["edit title of MIGRATED task", { title: "Mutate archived task" }],
    ]) {
      await expectFails(
        task.update({ ...payload, updatedAt: pastDate(500) }),
        caseName
      );
    }
    await expectFails(task.delete(), "delete active MIGRATED task");
  });

  test("Owner can delete non-migrated or missing tasks and run all Kotlin repository queries", async () => {
    const { metaRef, tasksCol, taskRef } = userRefs(
      testEnv.authenticatedContext(ALICE_UID).firestore()
    );

    await assertSucceeds(metaRef.set(validMetaPayload()));
    for (const [id, overrides] of [
      [TASK_ID_1, { activeMonth: "2026-10" }],
      [TASK_ID_2, { activeMonth: "2026-11" }],
      [
        "task-done-del",
        { status: "DONE", resolvedAtEpochMillis: Date.now() - 1000 },
      ],
      [
        "task-crossed-del",
        { status: "CROSSED_OUT", resolvedAtEpochMillis: Date.now() - 1000 },
      ],
    ]) {
      await assertSucceeds(taskRef(id).set(validTaskPayload(overrides)));
    }

    // Mirror Kotlin FirestoreTaskRepository queries
    await assertSucceeds(tasksCol.where("activeMonth", ">=", "2026-11").get());
    await assertSucceeds(
      tasksCol.where("status", "==", "OPEN").where("activeMonth", "<", "2026-11").get()
    );
    await assertSucceeds(tasksCol.where("activeMonth", "<", "2026-11").get());
    await assertSucceeds(tasksCol.where("activeMonth", "==", "2026-10").get());
    await assertSucceeds(tasksCol.get());

    // Delete OPEN, DONE, CROSSED_OUT, and missing (idempotent) task docs
    for (const id of [TASK_ID_2, "task-done-del", "task-crossed-del", "task-does-not-exist"]) {
      await assertSucceeds(taskRef(id).delete());
    }
  });

  // --- FIELDVALUE.DELETE() VIA PARTIAL .UPDATE(...) ---

  test("Owner can clear optional fields with FieldValue.delete() via .update() and cannot delete required fields", async () => {
    const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
    const FieldValue = fieldValue(aliceDb);
    const { metaRef, taskRef } = userRefs(aliceDb);
    const task = taskRef(TASK_ID_1);

    await assertSucceeds(
      metaRef.set(validMetaPayload({ lastDailyReflectionDate: "2026-11-29" }))
    );
    await assertSucceeds(
      task.set(
        validTaskPayload({
          status: "DONE",
          targetDate: "2026-12-05",
          resolvedAtEpochMillis: Date.now() - 1000,
        })
      )
    );

    // Delete optional targetDate, resolvedAtEpochMillis, and lastDailyReflectionDate
    await assertSucceeds(
      task.update({
        title: "Goal without deadline",
        sortOrder: 2,
        targetDate: FieldValue.delete(),
        updatedAt: FieldValue.serverTimestamp(),
      })
    );
    const afterClearTarget = (await task.get()).data();
    assert.equal(afterClearTarget.title, "Goal without deadline");
    assert.equal("targetDate" in afterClearTarget, false);

    await assertSucceeds(
      task.update({
        status: "OPEN",
        resolvedAtEpochMillis: FieldValue.delete(),
        updatedAt: FieldValue.serverTimestamp(),
      })
    );
    const afterReopen = (await task.get()).data();
    assert.equal(afterReopen.status, "OPEN");
    assert.equal("resolvedAtEpochMillis" in afterReopen, false);

    await assertSucceeds(
      metaRef.update({
        lastDailyReflectionDate: FieldValue.delete(),
        updatedAt: FieldValue.serverTimestamp(),
      })
    );
    assert.equal("lastDailyReflectionDate" in (await metaRef.get()).data(), false);

    // Clearing targetDate while transitioning status succeeds atomically in a single update
    await assertSucceeds(
      task.update({
        targetDate: "2026-12-15",
        updatedAt: FieldValue.serverTimestamp(),
      })
    );
    await assertSucceeds(
      task.update({
        targetDate: FieldValue.delete(),
        status: "DONE",
        resolvedAtEpochMillis: Date.now() - 500,
        updatedAt: FieldValue.serverTimestamp(),
      })
    );
    const afterAtomic = (await task.get()).data();
    assert.equal(afterAtomic.status, "DONE");
    assert.equal("targetDate" in afterAtomic, false);

    // Reject FieldValue.delete() on required or immutable task/meta fields
    for (const [caseName, ref, field] of [
      ["delete task title", task, "title"],
      ["delete task status", task, "status"],
      ["delete task createdAt", task, "createdAt"],
      ["delete meta activeYearMonth", metaRef, "activeYearMonth"],
      ["delete meta createdAt", metaRef, "createdAt"],
    ]) {
      await expectFails(
        ref.update({
          [field]: FieldValue.delete(),
          updatedAt: FieldValue.serverTimestamp(),
        }),
        caseName
      );
    }
  });

  // --- NUMERIC, STRING, DATE & ID BOUNDARY LIMITS ---

  test("Task and ID boundary limits are strictly enforced on create, read, and update", async () => {
    const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
    const FieldValue = fieldValue(aliceDb);
    const { taskRef } = userRefs(aliceDb);

    // Minimum valid boundaries (1-char ID, 1-char title, 0 counters/timestamps)
    await assertSucceeds(
      taskRef("a").set(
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
      taskRef(maxValidId).set(
        validTaskPayload({
          title: "t".repeat(500),
          carryoverCount: 1000,
          originTaskId: maxValidOriginId,
          sortOrder: 1000000,
        })
      )
    );

    // Update at max boundaries succeeds, while exceeding fails
    await assertSucceeds(
      taskRef("a").update({
        title: "m".repeat(500),
        sortOrder: 1000000,
        updatedAt: FieldValue.serverTimestamp(),
      })
    );
    for (const [caseName, payload] of [
      ["update title 501 chars", { title: "m".repeat(501) }],
      ["update negative sortOrder", { sortOrder: -1 }],
      ["update sortOrder > 1_000_000", { sortOrder: 1000001 }],
      [
        "update negative resolvedAtEpochMillis",
        { status: "DONE", resolvedAtEpochMillis: -1 },
      ],
    ]) {
      await expectFails(
        taskRef("a").update({
          ...payload,
          updatedAt: FieldValue.serverTimestamp(),
        }),
        caseName
      );
    }

    // Numeric, originTaskId, and date/month boundary rejections on create
    const tooLongId = "d".repeat(129);
    for (const [caseName, docId, overrides] of [
      ["negative carryoverCount", "bad-carryover-neg", { carryoverCount: -1 }],
      [
        "carryoverCount > 1000",
        "bad-carryover-high",
        { carryoverCount: 1001, originTaskId: TASK_ID_1 },
      ],
      [
        "float carryoverCount",
        "bad-carryover-float",
        { carryoverCount: 1.5, originTaskId: TASK_ID_1 },
      ],
      ["negative sortOrder", "bad-sort-neg", { sortOrder: -1 }],
      ["sortOrder > 1_000_000", "bad-sort-high", { sortOrder: 1000001 }],
      ["float sortOrder", "bad-sort-float", { sortOrder: 1.5 }],
      [
        "negative clientCreatedAtEpochMillis",
        "bad-created-millis-neg",
        { clientCreatedAtEpochMillis: -1 },
      ],
      [
        "negative resolvedAtEpochMillis",
        "bad-resolved-millis-neg",
        { resolvedAtEpochMillis: -1 },
      ],
      [
        "originTaskId > 128 chars",
        "bad-origin-len",
        { carryoverCount: 1, originTaskId: tooLongId },
      ],
      [
        "originTaskId invalid chars",
        "bad-origin-chars",
        { carryoverCount: 1, originTaskId: "origin.with.dot" },
      ],
      ["invalid loggedDate month 00", "bad-logged-date", { loggedDate: "2026-00-10" }],
      ["invalid activeMonth 00", "bad-active-month", { activeMonth: "2026-00" }],
      ["invalid targetDate month 13", "bad-target-date", { targetDate: "2026-13-01" }],
      ["null targetDate", "null-target-date", { targetDate: null }],
    ]) {
      await expectFails(
        taskRef(docId).set(validTaskPayload(overrides)),
        `boundary create: ${caseName}`
      );
    }

    // ID length (> 128) and character-set violations rejected on taskId
    for (const [caseName, badId, checkGet] of [
      ["129-char taskId", tooLongId, true],
      ["dotted taskId", "task.with.dot", true],
      ["spaced taskId", "task with space", false],
      ["dollar taskId", "task$invalid", false],
    ]) {
      await expectFails(
        taskRef(badId).set(validTaskPayload()),
        `set ${caseName}`
      );
      if (checkGet) {
        await expectFails(taskRef(badId).get(), `get ${caseName}`);
      }
    }
  });

  // --- ATOMIC BATCH ROLLOVER WRITES ---

  test("Monthly rollover batch writes succeed atomically for both existing and first-time journal_meta/state", async () => {
    const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
    const FieldValue = fieldValue(aliceDb);
    const { metaRef, taskRef } = userRefs(aliceDb);

    // Scenario A: Existing journal_meta/state + multiple prior-month tasks triaged in one batch
    await assertSucceeds(metaRef.set(validMetaPayload({ activeYearMonth: "2026-11" })));
    for (const id of ["nov-migrate", "nov-cross", "nov-done"]) {
      await assertSucceeds(taskRef(id).set(validTaskPayload({ activeMonth: "2026-11" })));
    }

    const resolvedAtMillis = Date.now() - 500;
    const rolloverBatch = aliceDb.batch();
    for (const [id, status] of [
      ["nov-migrate", "MIGRATED"],
      ["nov-cross", "CROSSED_OUT"],
      ["nov-done", "DONE"],
    ]) {
      rolloverBatch.update(taskRef(id), {
        status,
        resolvedAtEpochMillis: resolvedAtMillis,
        updatedAt: FieldValue.serverTimestamp(),
      });
    }
    rolloverBatch.set(
      taskRef("dec-carried"),
      validTaskPayload({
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

    assert.equal((await taskRef("nov-migrate").get()).data().status, "MIGRATED");
    assert.equal((await taskRef("nov-cross").get()).data().status, "CROSSED_OUT");
    assert.equal((await taskRef("nov-done").get()).data().status, "DONE");
    const carriedData = (await taskRef("dec-carried").get()).data();
    assert.equal(carriedData.activeMonth, "2026-12");
    assert.equal(carriedData.carryoverCount, 1);
    assert.equal(carriedData.originTaskId, "nov-migrate");
    const metaData = (await metaRef.get()).data();
    assert.equal(metaData.activeYearMonth, "2026-12");
    assert.equal(metaData.lastDailyReflectionDate, "2026-12-01");

    // Scenario B: First-time rollover batch creating journal_meta/state when absent
    await testEnv.clearFirestore();
    await assertSucceeds(taskRef("oct-open").set(validTaskPayload({ activeMonth: "2026-10" })));

    const firstMetaBatch = aliceDb.batch();
    firstMetaBatch.update(taskRef("oct-open"), {
      status: "MIGRATED",
      resolvedAtEpochMillis: resolvedAtMillis,
      updatedAt: FieldValue.serverTimestamp(),
    });
    firstMetaBatch.set(
      taskRef("nov-carried"),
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
    assert.equal((await taskRef("oct-open").get()).data().status, "MIGRATED");
    assert.equal((await taskRef("nov-carried").get()).data().originTaskId, "oct-open");
  });

  test("Monthly rollover batch rejects atomically with zero partial writes when any operation violates rules", async () => {
    const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
    const FieldValue = fieldValue(aliceDb);
    const { metaRef, taskRef } = userRefs(aliceDb);

    await assertSucceeds(metaRef.set(validMetaPayload({ activeYearMonth: "2026-11" })));
    await assertSucceeds(taskRef("nov-open").set(validTaskPayload({ activeMonth: "2026-11" })));

    // Failure 1: Backward activeYearMonth aborts sibling task migration and target creation
    const backwardBatch = aliceDb.batch();
    backwardBatch.update(taskRef("nov-open"), {
      status: "MIGRATED",
      resolvedAtEpochMillis: Date.now() - 500,
      updatedAt: FieldValue.serverTimestamp(),
    });
    backwardBatch.set(
      taskRef("should-not-exist"),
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
    await expectFails(backwardBatch.commit(), "rollover batch backward activeYearMonth");
    assert.equal((await taskRef("nov-open").get()).data().status, "OPEN");
    assert.equal((await taskRef("should-not-exist").get()).exists, false);
    assert.equal((await metaRef.get()).data().activeYearMonth, "2026-11");

    // Failure 2: Self-referential originTaskId aborts valid sibling meta advance
    const badOriginBatch = aliceDb.batch();
    badOriginBatch.set(
      taskRef("self-ref-target"),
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
    await expectFails(badOriginBatch.commit(), "rollover batch self-referential originTaskId");
    assert.equal((await metaRef.get()).data().activeYearMonth, "2026-11");

    // Failure 3: Attempting to close an already-MIGRATED task aborts sibling meta advance
    await assertSucceeds(
      taskRef("nov-open").update({
        status: "MIGRATED",
        resolvedAtEpochMillis: Date.now() - 400,
        updatedAt: FieldValue.serverTimestamp(),
      })
    );
    const terminalLockBatch = aliceDb.batch();
    terminalLockBatch.update(taskRef("nov-open"), {
      status: "CROSSED_OUT",
      resolvedAtEpochMillis: Date.now() - 300,
      updatedAt: FieldValue.serverTimestamp(),
    });
    terminalLockBatch.update(metaRef, {
      activeYearMonth: "2026-12",
      updatedAt: FieldValue.serverTimestamp(),
    });
    await expectFails(terminalLockBatch.commit(), "rollover batch on already-MIGRATED task");
    assert.equal((await taskRef("nov-open").get()).data().status, "MIGRATED");
    assert.equal((await metaRef.get()).data().activeYearMonth, "2026-11");

    // Failure 4: Transitioning DONE or CROSSED_OUT to MIGRATED is rejected (only OPEN -> MIGRATED is valid)
    for (const [id, status] of [
      ["nov-done", "DONE"],
      ["nov-crossed", "CROSSED_OUT"],
    ]) {
      await assertSucceeds(
        taskRef(id).set(
          validTaskPayload({
            activeMonth: "2026-11",
            status,
            resolvedAtEpochMillis: Date.now() - 500,
          })
        )
      );
      await expectFails(
        taskRef(id).update({
          status: "MIGRATED",
          resolvedAtEpochMillis: Date.now() - 200,
          updatedAt: FieldValue.serverTimestamp(),
        }),
        `transition ${status} -> MIGRATED`
      );
      assert.equal((await taskRef(id).get()).data().status, status);
    }
  });

  // --- ACCOUNT DELETION (STATE-GATED MIGRATED UNLOCK) ---

  test("Account deletion: deleting journal_meta/state unlocks owner deletion of MIGRATED tasks while keeping updates and cross-user deletes blocked", async () => {
    const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
    const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
    const { metaRef, tasksCol, taskRef } = userRefs(aliceDb);

    await assertSucceeds(metaRef.set(validMetaPayload({ activeYearMonth: "2026-12" })));
    await assertSucceeds(taskRef(TASK_ID_1).set(validTaskPayload({ activeMonth: "2026-11" })));
    await assertSucceeds(taskRef(TASK_ID_2).set(validTaskPayload({ activeMonth: "2026-12" })));
    await assertSucceeds(
      taskRef(TASK_ID_1).update({
        status: "MIGRATED",
        resolvedAtEpochMillis: Date.now() - 500,
        updatedAt: pastDate(500),
      })
    );

    // While journal_meta/state exists, MIGRATED task cannot be deleted
    await expectFails(taskRef(TASK_ID_1).delete(), "MIGRATED delete before meta delete");

    // Step 1 of account deletion: owner deletes journal_meta/state
    await assertSucceeds(metaRef.delete());

    // Even after journal_meta/state is deleted, MIGRATED tasks stay immutable and cross-user protected
    await expectFails(
      taskRef(TASK_ID_1).update({
        title: "Still immutable",
        updatedAt: pastDate(200),
      }),
      "MIGRATED update after meta delete"
    );
    await expectFails(
      userRefs(bobDb, ALICE_UID).taskRef(TASK_ID_1).delete(),
      "cross-user MIGRATED delete after meta delete"
    );

    // Step 2 of account deletion: owner batch-deletes all remaining tasks including MIGRATED
    const wipeBatch = aliceDb.batch();
    wipeBatch.delete(taskRef(TASK_ID_1));
    wipeBatch.delete(taskRef(TASK_ID_2));
    await assertSucceeds(wipeBatch.commit());

    assert.equal((await metaRef.get()).exists, false);
    assert.equal((await tasksCol.get()).empty, true);
  });

  // --- ARCHIVED MONTHS INDEX ---

  test("Archived months: unauthenticated and cross-user access are denied across all operations", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const bob = userRefs(context.firestore(), BOB_UID);
      await bob.archivedMonthRef("2026-11").set(validArchivedMonthPayload("2026-11"));
    });

    const unauth = userRefs(testEnv.unauthenticatedContext().firestore(), ALICE_UID);
    for (const [label, op] of [
      ["unauth get", () => unauth.archivedMonthRef("2026-11").get()],
      ["unauth list", () => unauth.archivedMonthsCol.get()],
      ["unauth create", () => unauth.archivedMonthRef("2026-11").set(validArchivedMonthPayload("2026-11"))],
      ["unauth delete", () => unauth.archivedMonthRef("2026-11").delete()],
    ]) {
      await expectFails(op(), label);
    }

    const aliceOnBob = userRefs(testEnv.authenticatedContext(ALICE_UID).firestore(), BOB_UID);
    for (const [label, op] of [
      ["cross-user get", () => aliceOnBob.archivedMonthRef("2026-11").get()],
      ["cross-user list", () => aliceOnBob.archivedMonthsCol.get()],
      ["cross-user create", () => aliceOnBob.archivedMonthRef("2026-10").set(validArchivedMonthPayload("2026-10"))],
      ["cross-user update", () => aliceOnBob.archivedMonthRef("2026-11").update({ archivedAt: pastDate(500) })],
      ["cross-user delete", () => aliceOnBob.archivedMonthRef("2026-11").delete()],
    ]) {
      await expectFails(op(), label);
    }
  });

  test("Archived months: owner can create valid records, paginate descending, and delete, while updates and malformed payloads fail", async () => {
    const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
    const FieldValue = fieldValue(aliceDb);
    const { archivedMonthsCol, archivedMonthRef } = userRefs(aliceDb);

    // Valid creates (including serverTimestamp)
    await assertSucceeds(
      archivedMonthRef("2026-10").set({
        yearMonth: "2026-10",
        archivedAt: FieldValue.serverTimestamp(),
      })
    );
    await assertSucceeds(archivedMonthRef("2026-11").set(validArchivedMonthPayload("2026-11")));

    // Owner get & reverse-chronological paginated list
    assert.equal((await assertSucceeds(archivedMonthRef("2026-11").get())).data().yearMonth, "2026-11");
    const pageSnap = await assertSucceeds(
      archivedMonthsCol
        .where("yearMonth", "<", "2026-12")
        .orderBy("yearMonth", "desc")
        .limit(1)
        .get()
    );
    assert.deepEqual(
      pageSnap.docs.map((d) => d.id),
      ["2026-11"]
    );

    // Immutable: update is denied
    await expectFails(
      archivedMonthRef("2026-11").update({ archivedAt: pastDate(200) }),
      "archived_months update denied"
    );

    // Malformed IDs, mismatched yearMonth, extra/missing fields, and future timestamps fail
    const futureDate = new Date(Date.now() + 60_000);
    for (const [label, monthId, payload] of [
      ["invalid monthId", "2026-13", validArchivedMonthPayload("2026-13")],
      ["non-monthId", "bad-id", validArchivedMonthPayload("bad-id")],
      ["mismatched yearMonth", "2026-09", validArchivedMonthPayload("2026-08")],
      ["missing archivedAt", "2026-09", { yearMonth: "2026-09" }],
      ["missing yearMonth", "2026-09", { archivedAt: pastDate() }],
      ["extra field", "2026-09", { ...validArchivedMonthPayload("2026-09"), taskCount: 5 }],
      ["future archivedAt", "2026-09", validArchivedMonthPayload("2026-09", { archivedAt: futureDate })],
      ["non-timestamp archivedAt", "2026-09", validArchivedMonthPayload("2026-09", { archivedAt: "2026-09-01" })],
    ]) {
      await expectFails(archivedMonthRef(monthId).set(payload), label);
    }

    // Invalid doc ID rejected on get & delete
    await expectFails(archivedMonthRef("invalid").get(), "invalid monthId get");
    await expectFails(archivedMonthRef("invalid").delete(), "invalid monthId delete");

    // Owner delete succeeds (self-service account deletion)
    await assertSucceeds(archivedMonthRef("2026-10").delete());
    await assertSucceeds(archivedMonthRef("2026-11").delete());
    assert.equal((await archivedMonthsCol.get()).empty, true);
  });
});

import assert from "node:assert/strict";
import test from "node:test";
import {
  buildExportFilename,
  buildExportPayload,
  compareTasksForExport,
  normalizeArchivedMonthRecord,
  normalizeJournalMeta,
  normalizeTaskRecord,
  serializeExportPayload,
} from "./public/journal-export-format.js";

test("buildExportFilename formats local calendar date as seshat-journal-YYYY-MM-DD.json", () => {
  const date = new Date(2026, 0, 5, 14, 30, 0);
  assert.equal(buildExportFilename(date), "seshat-journal-2026-01-05.json");
});

test("normalizeJournalMeta returns null when missing or invalid and extracts known fields", () => {
  assert.equal(normalizeJournalMeta(null), null);
  assert.equal(normalizeJournalMeta(undefined), null);
  assert.equal(normalizeJournalMeta({}), null);
  assert.deepEqual(
    normalizeJournalMeta({
      activeYearMonth: "2026-12",
      lastDailyReflectionDate: "2026-12-24",
    }),
    {
      activeYearMonth: "2026-12",
      lastDailyReflectionDate: "2026-12-24",
    }
  );
  assert.deepEqual(
    normalizeJournalMeta({ activeYearMonth: "2026-12" }),
    {
      activeYearMonth: "2026-12",
      lastDailyReflectionDate: null,
    }
  );
});

test("normalizeArchivedMonthRecord validates YYYY-MM ids and matching yearMonth field", () => {
  assert.equal(normalizeArchivedMonthRecord("2026-11", { yearMonth: "2026-11" }), "2026-11");
  assert.equal(normalizeArchivedMonthRecord("2026-01", {}), "2026-01");
  assert.equal(normalizeArchivedMonthRecord("2026-13", { yearMonth: "2026-13" }), null);
  assert.equal(normalizeArchivedMonthRecord("bad-id", { yearMonth: "bad-id" }), null);
  assert.equal(normalizeArchivedMonthRecord("2026-11", { yearMonth: "2026-10" }), null);
  assert.equal(normalizeArchivedMonthRecord(null, {}), null);
});

test("normalizeTaskRecord maps Firestore fields, timestamps, explicit nulls, and special characters", () => {
  const createdMs = Date.parse("2026-10-12T08:30:00.000Z");
  const resolvedMs = Date.parse("2026-11-01T10:00:00.000Z");

  const record = normalizeTaskRecord("task-1", {
    title: 'Review "Q4" notes\nwith Café ☕ & <tags>',
    status: "MIGRATED",
    loggedDate: "2026-10-12",
    activeMonth: "2026-10",
    targetDate: "2026-10-20",
    carryoverCount: 0,
    resolvedAtEpochMillis: resolvedMs,
    sortOrder: 2,
    clientCreatedAtEpochMillis: createdMs,
  });

  assert.deepEqual(record, {
    id: "task-1",
    title: 'Review "Q4" notes\nwith Café ☕ & <tags>',
    status: "MIGRATED",
    loggedDate: "2026-10-12",
    activeMonth: "2026-10",
    targetDate: "2026-10-20",
    carryoverCount: 0,
    originTaskId: null,
    createdAt: "2026-10-12T08:30:00.000Z",
    resolvedAt: "2026-11-01T10:00:00.000Z",
    sortOrder: 2,
  });

  const fallbackRecord = normalizeTaskRecord("task-2", {
    title: "Timestamp fallback",
    status: "OPEN",
    loggedDate: "2026-12-01",
    activeMonth: "2026-12",
    carryoverCount: 1,
    originTaskId: "task-1",
    sortOrder: 0,
    createdAt: { toDate: () => new Date("2026-12-01T09:00:00.000Z") },
  });

  assert.equal(fallbackRecord.createdAt, "2026-12-01T09:00:00.000Z");
  assert.equal(fallbackRecord.originTaskId, "task-1");
  assert.equal(fallbackRecord.targetDate, null);
  assert.equal(fallbackRecord.resolvedAt, null);
});

test("compareTasksForExport sorts deterministically by activeMonth, loggedDate, createdAt, sortOrder, id", () => {
  const tasks = [
    {
      id: "task-dec-b",
      activeMonth: "2026-12",
      loggedDate: "2026-12-05",
      createdAt: "2026-12-05T12:00:00.000Z",
      sortOrder: 1,
    },
    {
      id: "task-dec-a",
      activeMonth: "2026-12",
      loggedDate: "2026-12-05",
      createdAt: "2026-12-05T12:00:00.000Z",
      sortOrder: 1,
    },
    {
      id: "task-dec-0",
      activeMonth: "2026-12",
      loggedDate: "2026-12-05",
      createdAt: "2026-12-05T12:00:00.000Z",
      sortOrder: 0,
    },
    {
      id: "task-oct",
      activeMonth: "2026-10",
      loggedDate: "2026-10-12",
      createdAt: "2026-10-12T08:00:00.000Z",
      sortOrder: 5,
    },
  ];

  const sorted = [...tasks].sort(compareTasksForExport);
  assert.deepEqual(
    sorted.map((t) => t.id),
    ["task-oct", "task-dec-0", "task-dec-a", "task-dec-b"]
  );
});

test("buildExportPayload and serializeExportPayload produce valid pretty-printed JSON with trailing newline", () => {
  const payload = buildExportPayload({
    user: {
      uid: "alice_uid_123",
      email: "example@example.com",
      displayName: "Example User",
    },
    journalMeta: {
      activeYearMonth: "2026-12",
      lastDailyReflectionDate: "2026-12-24",
    },
    archivedMonths: ["2026-11", "2026-10", "2026-11"],
    tasks: [
      normalizeTaskRecord("task-2", {
        title: "Second",
        status: "OPEN",
        loggedDate: "2026-12-02",
        activeMonth: "2026-12",
        carryoverCount: 0,
        sortOrder: 0,
        clientCreatedAtEpochMillis: Date.parse("2026-12-02T10:00:00.000Z"),
      }),
      normalizeTaskRecord("task-1", {
        title: "First",
        status: "DONE",
        loggedDate: "2026-12-01",
        activeMonth: "2026-12",
        carryoverCount: 0,
        sortOrder: 0,
        clientCreatedAtEpochMillis: Date.parse("2026-12-01T10:00:00.000Z"),
        resolvedAtEpochMillis: Date.parse("2026-12-01T15:00:00.000Z"),
      }),
    ],
    exportedAt: new Date("2026-12-25T16:15:00.000Z"),
  });

  const text = serializeExportPayload(payload);
  assert.ok(text.endsWith("\n"));
  assert.ok(text.includes('\n  "schemaVersion": 1'));

  const parsed = JSON.parse(text);
  assert.equal(parsed.schemaVersion, 1);
  assert.equal(parsed.exportedAt, "2026-12-25T16:15:00.000Z");
  assert.deepEqual(parsed.account, {
    uid: "alice_uid_123",
    email: "example@example.com",
    displayName: "Example User",
  });
  assert.deepEqual(parsed.journalMeta, {
    activeYearMonth: "2026-12",
    lastDailyReflectionDate: "2026-12-24",
  });
  assert.deepEqual(parsed.archivedMonths, ["2026-10", "2026-11"]);
  assert.deepEqual(
    parsed.tasks.map((t) => t.id),
    ["task-1", "task-2"]
  );
});

test("buildExportPayload handles empty account metadata and null journalMeta cleanly", () => {
  const payload = buildExportPayload({
    user: { uid: "uid-empty" },
    journalMeta: null,
    tasks: [],
    exportedAt: new Date("2026-12-25T16:15:00.000Z"),
  });

  assert.deepEqual(payload.account, {
    uid: "uid-empty",
    email: null,
    displayName: null,
  });
  assert.equal(payload.journalMeta, null);
  assert.deepEqual(payload.archivedMonths, []);
  assert.deepEqual(payload.tasks, []);
});

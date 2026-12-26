const SCHEMA_VERSION = 1;
const YEAR_MONTH_PATTERN = /^[0-9]{4}-(0[1-9]|1[0-2])$/;

function padTwo(value) {
  return String(value).padStart(2, "0");
}

function toIsoStringOrNull(epochMillis, firestoreTimestamp = null) {
  if (typeof epochMillis === "number" && Number.isFinite(epochMillis) && epochMillis >= 0) {
    return new Date(epochMillis).toISOString();
  }
  if (firestoreTimestamp && typeof firestoreTimestamp.toDate === "function") {
    const parsed = firestoreTimestamp.toDate();
    if (parsed instanceof Date && Number.isFinite(parsed.getTime())) {
      return parsed.toISOString();
    }
  }
  return null;
}

function compareStrings(a, b) {
  const left = typeof a === "string" ? a : "";
  const right = typeof b === "string" ? b : "";
  if (left < right) return -1;
  if (left > right) return 1;
  return 0;
}

export function buildExportFilename(date = new Date()) {
  const year = date.getFullYear();
  const month = padTwo(date.getMonth() + 1);
  const day = padTwo(date.getDate());
  return `seshat-journal-${year}-${month}-${day}.json`;
}

export function normalizeJournalMeta(data) {
  if (!data || typeof data.activeYearMonth !== "string" || !data.activeYearMonth.trim()) {
    return null;
  }
  return {
    activeYearMonth: data.activeYearMonth,
    lastDailyReflectionDate:
      typeof data.lastDailyReflectionDate === "string" && data.lastDailyReflectionDate.trim()
        ? data.lastDailyReflectionDate
        : null,
  };
}

export function normalizeArchivedMonthRecord(id, data = {}) {
  if (typeof id !== "string" || !YEAR_MONTH_PATTERN.test(id)) {
    return null;
  }
  if (data && typeof data.yearMonth === "string" && data.yearMonth !== id) {
    return null;
  }
  return id;
}

export function normalizeTaskRecord(id, data = {}) {
  return {
    id,
    title: typeof data.title === "string" ? data.title : "",
    status: typeof data.status === "string" ? data.status : "",
    loggedDate: typeof data.loggedDate === "string" ? data.loggedDate : "",
    activeMonth: typeof data.activeMonth === "string" ? data.activeMonth : "",
    targetDate:
      typeof data.targetDate === "string" && data.targetDate.trim() ? data.targetDate : null,
    carryoverCount: Number.isInteger(data.carryoverCount) ? data.carryoverCount : 0,
    originTaskId:
      typeof data.originTaskId === "string" && data.originTaskId.trim() ? data.originTaskId : null,
    createdAt: toIsoStringOrNull(data.clientCreatedAtEpochMillis, data.createdAt),
    resolvedAt: toIsoStringOrNull(data.resolvedAtEpochMillis),
    sortOrder: Number.isInteger(data.sortOrder) ? data.sortOrder : 0,
  };
}

export function compareTasksForExport(a, b) {
  return (
    compareStrings(a.activeMonth, b.activeMonth) ||
    compareStrings(a.loggedDate, b.loggedDate) ||
    compareStrings(a.createdAt, b.createdAt) ||
    (a.sortOrder ?? 0) - (b.sortOrder ?? 0) ||
    compareStrings(a.id, b.id)
  );
}

export function buildExportPayload({
  user,
  journalMeta,
  archivedMonths = [],
  tasks,
  exportedAt = new Date(),
}) {
  const sortedArchivedMonths = [
    ...new Set((archivedMonths || []).filter((month) => typeof month === "string" && YEAR_MONTH_PATTERN.test(month))),
  ].sort(compareStrings);
  const sortedTasks = [...(tasks || [])].sort(compareTasksForExport);
  return {
    schemaVersion: SCHEMA_VERSION,
    exportedAt: exportedAt.toISOString(),
    account: {
      uid: user?.uid ?? "",
      email: user?.email ?? null,
      displayName: user?.displayName ?? null,
    },
    journalMeta: journalMeta ?? null,
    archivedMonths: sortedArchivedMonths,
    tasks: sortedTasks,
  };
}

export function serializeExportPayload(payload) {
  return `${JSON.stringify(payload, null, 2)}\n`;
}

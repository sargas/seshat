import { initializeApp } from "https://www.gstatic.com/firebasejs/13.4.0/firebase-app.js";
import {
  GoogleAuthProvider,
  browserPopupRedirectResolver,
  deleteUser,
  inMemoryPersistence,
  initializeAuth,
  reauthenticateWithPopup,
  signInWithPopup,
  signOut,
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-auth.js";
import {
  collection,
  deleteDoc,
  doc,
  documentId,
  getDoc,
  getDocs,
  getFirestore,
  limit,
  orderBy,
  query,
  startAfter,
  writeBatch,
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-firestore.js";
import {
  buildExportFilename,
  buildExportPayload,
  normalizeArchivedMonthRecord,
  normalizeJournalMeta,
  normalizeTaskRecord,
  serializeExportPayload,
} from "./journal-export-format.js";
import { createSelfServicePage } from "./self-service-page.js";

export const FIRESTORE_DATABASE_ID = "(default)";

const EXPORT_PAGE_SIZE = 500;
const DELETE_BATCH_SIZE = 450;
const RECENT_LOGIN_MAX_AGE_MS = 4 * 60 * 1000;
const BLOB_REVOKE_DELAY_MS = 10_000;

function getUserRefs(db, uid) {
  return {
    metaRef: doc(db, "users", uid, "journal_meta", "state"),
    archivedMonthsCol: collection(db, "users", uid, "archived_months"),
    tasksCol: collection(db, "users", uid, "tasks"),
  };
}

export async function initSeshatFirebase() {
  const response = await fetch("/__/firebase/init.json", { cache: "no-store" });
  if (!response.ok) {
    throw new Error(`Firebase init failed (${response.status})`);
  }
  const config = await response.json();
  const app = initializeApp(config);
  const auth = initializeAuth(app, {
    persistence: inMemoryPersistence,
    popupRedirectResolver: browserPopupRedirectResolver,
  });
  const db = getFirestore(app, FIRESTORE_DATABASE_ID);
  return { app, auth, db };
}

export function createGoogleAccountProvider() {
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  return provider;
}

export async function signInWithGooglePopup(auth) {
  return signInWithPopup(auth, createGoogleAccountProvider());
}

export async function signOutSession(auth) {
  return signOut(auth);
}

export function describeFirebaseError(error, fallbackMessage) {
  const code = error && typeof error.code === "string" ? error.code : "";
  switch (code) {
    case "auth/popup-closed-by-user":
    case "auth/cancelled-popup-request":
      return null;
    case "auth/popup-blocked":
      return "Your browser blocked the Google sign-in popup. Please allow popups for this page and try again.";
    case "auth/user-mismatch":
      return "Please choose the same Google account you are currently signed into.";
    case "auth/requires-recent-login":
      return "For your security, please sign in again so Google can confirm your identity, then retry.";
    case "auth/network-request-failed":
    case "unavailable":
    case "deadline-exceeded":
      return "Network error while contacting Google. Check your internet connection and try again.";
    case "permission-denied":
      return "Permission denied while accessing your journal data. Please sign out, sign in again, and try again.";
    default:
      return fallbackMessage;
  }
}

export function isRecentLogin(user, nowMs = Date.now()) {
  const lastSignInTime = user?.metadata?.lastSignInTime;
  if (!lastSignInTime) return false;
  const parsedMs = Date.parse(lastSignInTime);
  if (!Number.isFinite(parsedMs)) return false;
  return nowMs - parsedMs < RECENT_LOGIN_MAX_AGE_MS;
}

async function fetchPaginatedCollection(colRef, mapDoc) {
  const results = [];
  let lastDoc = null;

  while (true) {
    const pageQuery = lastDoc
      ? query(colRef, orderBy(documentId()), startAfter(lastDoc), limit(EXPORT_PAGE_SIZE))
      : query(colRef, orderBy(documentId()), limit(EXPORT_PAGE_SIZE));
    const pageSnap = await getDocs(pageQuery);
    if (pageSnap.empty) break;

    pageSnap.forEach((docSnap) => {
      const mapped = mapDoc(docSnap);
      if (mapped !== null) results.push(mapped);
    });

    if (pageSnap.size < EXPORT_PAGE_SIZE) break;
    lastDoc = pageSnap.docs[pageSnap.docs.length - 1];
  }

  return results;
}

export async function fetchAllJournalExportData(db, uid, onStatus = () => {}) {
  const { metaRef, archivedMonthsCol, tasksCol } = getUserRefs(db, uid);

  onStatus("Loading journal metadata…");
  const metaSnap = await getDoc(metaRef);
  const journalMeta = metaSnap.exists() ? normalizeJournalMeta(metaSnap.data()) : null;

  onStatus("Loading archived months index…");
  const archivedMonths = await fetchPaginatedCollection(archivedMonthsCol, (docSnap) =>
    normalizeArchivedMonthRecord(docSnap.id, docSnap.data())
  );

  onStatus("Loading journal tasks and archives…");
  const tasks = await fetchPaginatedCollection(tasksCol, (docSnap) =>
    normalizeTaskRecord(docSnap.id, docSnap.data())
  );

  return { journalMeta, archivedMonths, tasks };
}

export function triggerJsonDownload(filename, jsonContent) {
  const blob = new Blob([jsonContent], { type: "application/json;charset=utf-8" });
  const objectUrl = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = objectUrl;
  link.download = filename;
  link.rel = "noopener";
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(objectUrl), BLOB_REVOKE_DELAY_MS);
}

export async function fetchAndDownloadJournalExport(db, user, onStatus = () => {}) {
  const { journalMeta, archivedMonths, tasks } = await fetchAllJournalExportData(db, user.uid, onStatus);
  onStatus("Preparing JSON file…");
  const now = new Date();
  const payload = buildExportPayload({
    user,
    journalMeta,
    archivedMonths,
    tasks,
    exportedAt: now,
  });
  const filename = buildExportFilename(now);
  const jsonContent = serializeExportPayload(payload);
  triggerJsonDownload(filename, jsonContent);
  return { filename };
}

async function deleteCollectionInBatches(db, colRef, formatStatus, onStatus) {
  let deletedCount = 0;
  while (true) {
    const pageSnap = await getDocs(query(colRef, limit(DELETE_BATCH_SIZE)));
    if (pageSnap.empty) break;

    onStatus(formatStatus(deletedCount));

    const batch = writeBatch(db);
    pageSnap.forEach((docSnap) => batch.delete(docSnap.ref));
    await batch.commit();
    deletedCount += pageSnap.size;
  }
}

export async function deleteAllFirestoreUserData(db, uid, onStatus = () => {}) {
  const { metaRef, archivedMonthsCol, tasksCol } = getUserRefs(db, uid);

  // Delete journal_meta/state first so Firestore rules allow deleting MIGRATED tasks.
  onStatus("Deleting journal metadata…");
  await deleteDoc(metaRef);

  await deleteCollectionInBatches(
    db,
    archivedMonthsCol,
    (deletedCount) =>
      deletedCount === 0
        ? "Deleting archived months index…"
        : `Deleting archived months index (${deletedCount} removed)…`,
    onStatus
  );

  await deleteCollectionInBatches(
    db,
    tasksCol,
    (deletedCount) =>
      deletedCount === 0
        ? "Deleting journal tasks and archives…"
        : `Deleting journal tasks and archives (${deletedCount} removed)…`,
    onStatus
  );
}

export async function deleteUserAccountAndData(db, user, onStatus = () => {}) {
  if (!isRecentLogin(user)) {
    onStatus("Confirming your Google account…");
    await reauthenticateWithPopup(user, createGoogleAccountProvider());
  }

  await deleteAllFirestoreUserData(db, user.uid, onStatus);
  onStatus("Deleting authentication account…");
  await deleteUser(user);
}

export function initSelfServicePage(config) {
  return createSelfServicePage(config, {
    initFirebase: initSeshatFirebase,
    signIn: signInWithGooglePopup,
    signOut: signOutSession,
    exportJournal: fetchAndDownloadJournalExport,
    describeError: describeFirebaseError,
  });
}

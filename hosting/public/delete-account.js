import {
  deleteUser,
  reauthenticateWithPopup,
  signOut,
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-auth.js";
import {
  collection,
  deleteDoc,
  doc,
  getDocs,
  limit,
  query,
  writeBatch,
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-firestore.js";
import {
  createGoogleAccountProvider,
  describeFirebaseError,
  fetchAndDownloadJournalExport,
  initSeshatFirebase,
  signInWithGooglePopup,
} from "./firebase-web.js";

const DELETE_BATCH_SIZE = 450;
const RECENT_LOGIN_MAX_AGE_MS = 4 * 60 * 1000;
const FALLBACK_DELETE_ERROR =
  "Could not complete this request. Please try again, or email joe@neoturbine.net for manual deletion.";
const FALLBACK_EXPORT_ERROR =
  "Could not export your journal data. Please try again, or visit /export before deleting your account.";

const elLoading = document.getElementById("state-loading");
const elSignedOut = document.getElementById("state-signed-out");
const elSignedIn = document.getElementById("state-signed-in");
const elSignedInEmail = document.getElementById("signed-in-email");
const elConfirmCheckbox = document.getElementById("confirm-checkbox");
const elSignInButton = document.getElementById("btn-sign-in");
const elExportButton = document.getElementById("btn-export");
const elExportSuccessNote = document.getElementById("export-success-note");
const elDeleteButton = document.getElementById("btn-delete");
const elCancelButton = document.getElementById("btn-cancel");
const elStatusBanner = document.getElementById("status-banner");
const elErrorBanner = document.getElementById("error-banner");
const elSuccessBanner = document.getElementById("success-banner");

let auth = null;
let db = null;
let isBusy = false;

function showStatus(message) {
  elStatusBanner.textContent = message;
  elStatusBanner.hidden = false;
}

function clearStatus() {
  elStatusBanner.textContent = "";
  elStatusBanner.hidden = true;
}

function showError(message) {
  elErrorBanner.textContent = message;
  elErrorBanner.hidden = false;
}

function clearError() {
  elErrorBanner.textContent = "";
  elErrorBanner.hidden = true;
}

function clearExportSuccessNote() {
  elExportSuccessNote.textContent = "";
  elExportSuccessNote.hidden = true;
}

function setSignedOutView() {
  elLoading.hidden = true;
  elSignedIn.hidden = true;
  elSignedOut.hidden = false;
  elSignedInEmail.textContent = "";
  elConfirmCheckbox.checked = false;
  elDeleteButton.disabled = true;
  elSignInButton.disabled = false;
  clearExportSuccessNote();
}

function setSignedInView(user) {
  elLoading.hidden = true;
  elSignedOut.hidden = true;
  elSuccessBanner.hidden = true;
  elSignedIn.hidden = false;
  elSignedInEmail.textContent = user.email || user.displayName || "Signed-in Google account";
  elConfirmCheckbox.checked = false;
  elConfirmCheckbox.disabled = false;
  elExportButton.disabled = false;
  elDeleteButton.disabled = true;
  elCancelButton.disabled = false;
  clearExportSuccessNote();
}

function setSignedInControlsDisabled(disabled) {
  elExportButton.disabled = disabled;
  elConfirmCheckbox.disabled = disabled;
  elDeleteButton.disabled = disabled || !elConfirmCheckbox.checked;
  elCancelButton.disabled = disabled;
}

function isRecentLogin(user) {
  const lastSignInTime = user?.metadata?.lastSignInTime;
  if (!lastSignInTime) return false;
  const parsedMs = Date.parse(lastSignInTime);
  if (!Number.isFinite(parsedMs)) return false;
  return Date.now() - parsedMs < RECENT_LOGIN_MAX_AGE_MS;
}

async function deleteCollectionInBatches(colRef, formatStatus) {
  let deletedCount = 0;
  while (true) {
    const pageSnap = await getDocs(query(colRef, limit(DELETE_BATCH_SIZE)));
    if (pageSnap.empty) break;

    showStatus(formatStatus(deletedCount));

    const batch = writeBatch(db);
    pageSnap.forEach((docSnap) => batch.delete(docSnap.ref));
    await batch.commit();
    deletedCount += pageSnap.size;
  }
}

async function deleteAllFirestoreUserData(uid) {
  showStatus("Deleting journal metadata…");
  const metaRef = doc(db, "users", uid, "journal_meta", "state");
  await deleteDoc(metaRef);

  const archivedMonthsCol = collection(db, "users", uid, "archived_months");
  await deleteCollectionInBatches(archivedMonthsCol, (deletedCount) =>
    deletedCount === 0
      ? "Deleting archived months index…"
      : `Deleting archived months index (${deletedCount} removed)…`
  );

  const tasksCol = collection(db, "users", uid, "tasks");
  await deleteCollectionInBatches(tasksCol, (deletedCount) =>
    deletedCount === 0
      ? "Deleting journal tasks and archives…"
      : `Deleting journal tasks and archives (${deletedCount} removed)…`
  );
}

async function handleSignIn() {
  if (isBusy || !auth) return;
  isBusy = true;
  clearError();
  clearStatus();
  elSuccessBanner.hidden = true;
  elSignInButton.disabled = true;

  try {
    const result = await signInWithGooglePopup(auth);
    setSignedInView(result.user);
  } catch (error) {
    const message = describeFirebaseError(error, FALLBACK_DELETE_ERROR);
    if (message) showError(message);
    elSignInButton.disabled = false;
  } finally {
    isBusy = false;
  }
}

async function handleExportBeforeDelete() {
  if (isBusy || !auth || !db) return;
  const user = auth.currentUser;
  if (!user) {
    setSignedOutView();
    return;
  }

  isBusy = true;
  clearError();
  clearExportSuccessNote();
  setSignedInControlsDisabled(true);

  try {
    const { filename } = await fetchAndDownloadJournalExport(db, user, showStatus);
    clearStatus();
    elExportSuccessNote.textContent = `Download started (${filename}). You can now safely proceed with deletion or sign out.`;
    elExportSuccessNote.hidden = false;
  } catch (error) {
    clearStatus();
    const message = describeFirebaseError(error, FALLBACK_EXPORT_ERROR);
    if (message) showError(message);
  } finally {
    setSignedInControlsDisabled(false);
    isBusy = false;
  }
}

async function handleCancel() {
  if (isBusy || !auth) return;
  isBusy = true;
  clearError();
  clearStatus();
  try {
    await signOut(auth);
  } finally {
    setSignedOutView();
    isBusy = false;
  }
}

async function handleDelete() {
  if (isBusy || !auth || !db || !elConfirmCheckbox.checked) return;
  const user = auth.currentUser;
  if (!user) {
    setSignedOutView();
    return;
  }

  isBusy = true;
  clearError();
  setSignedInControlsDisabled(true);

  try {
    if (!isRecentLogin(user)) {
      showStatus("Confirming your Google account…");
      await reauthenticateWithPopup(user, createGoogleAccountProvider());
    }

    await deleteAllFirestoreUserData(user.uid);
    showStatus("Deleting authentication account…");
    await deleteUser(user);

    clearStatus();
    clearExportSuccessNote();
    elSignedIn.hidden = true;
    elSignedOut.hidden = true;
    elSuccessBanner.hidden = false;
  } catch (error) {
    clearStatus();
    const message = describeFirebaseError(error, FALLBACK_DELETE_ERROR);
    if (message) showError(message);
    if (error && error.code === "auth/requires-recent-login") {
      try {
        await signOut(auth);
      } catch (_) {
        // Ignore cleanup sign-out failure.
      }
      setSignedOutView();
    } else {
      setSignedInControlsDisabled(false);
    }
  } finally {
    isBusy = false;
  }
}

async function bootstrap() {
  try {
    const firebase = await initSeshatFirebase();
    auth = firebase.auth;
    db = firebase.db;

    elConfirmCheckbox.addEventListener("change", () => {
      if (!isBusy) {
        elDeleteButton.disabled = !elConfirmCheckbox.checked;
      }
    });
    elSignInButton.addEventListener("click", handleSignIn);
    elExportButton.addEventListener("click", handleExportBeforeDelete);
    elCancelButton.addEventListener("click", handleCancel);
    elDeleteButton.addEventListener("click", handleDelete);

    setSignedOutView();
  } catch (_) {
    elLoading.hidden = true;
    showError(
      "Self-service deletion is temporarily unavailable. You can delete your account inside the Seshat app (Settings → Delete account) or email joe@neoturbine.net."
    );
  }
}

bootstrap();

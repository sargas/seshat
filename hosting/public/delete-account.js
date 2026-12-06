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
  getDoc,
  getDocs,
  getFirestore,
  limit,
  query,
  writeBatch,
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-firestore.js";

const FIRESTORE_DATABASE_ID = "(default)";
const DELETE_BATCH_SIZE = 450;
const RECENT_LOGIN_MAX_AGE_MS = 4 * 60 * 1000;

const elLoading = document.getElementById("state-loading");
const elSignedOut = document.getElementById("state-signed-out");
const elSignedIn = document.getElementById("state-signed-in");
const elSignedInEmail = document.getElementById("signed-in-email");
const elConfirmCheckbox = document.getElementById("confirm-checkbox");
const elSignInButton = document.getElementById("btn-sign-in");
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

function setSignedOutView() {
  elLoading.hidden = true;
  elSignedIn.hidden = true;
  elSignedOut.hidden = false;
  elSignedInEmail.textContent = "";
  elConfirmCheckbox.checked = false;
  elDeleteButton.disabled = true;
  elSignInButton.disabled = false;
}

function setSignedInView(user) {
  elLoading.hidden = true;
  elSignedOut.hidden = true;
  elSuccessBanner.hidden = true;
  elSignedIn.hidden = false;
  elSignedInEmail.textContent = user.email || user.displayName || "Signed-in Google account";
  elConfirmCheckbox.checked = false;
  elConfirmCheckbox.disabled = false;
  elDeleteButton.disabled = true;
  elCancelButton.disabled = false;
}

function setDeletingControlsDisabled(disabled) {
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

function describeError(error) {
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
      return "For your security, please sign in again so Google can confirm your identity, then retry deletion.";
    case "auth/network-request-failed":
    case "unavailable":
    case "deadline-exceeded":
      return "Network error while contacting Google. Check your internet connection and try again.";
    case "permission-denied":
      return "Permission denied while deleting your journal data. Please cancel, sign in again, and try again.";
    default:
      return "Could not complete this request. Please try again, or email joe@neoturbine.net for manual deletion.";
  }
}

async function deleteAllFirestoreUserData(uid) {
  showStatus("Deleting journal metadata…");
  const metaRef = doc(db, "users", uid, "journal_meta", "state");
  const metaSnap = await getDoc(metaRef);
  if (metaSnap.exists()) {
    await deleteDoc(metaRef);
  }

  const tasksCol = collection(db, "users", uid, "tasks");
  let deletedCount = 0;
  while (true) {
    const pageSnap = await getDocs(query(tasksCol, limit(DELETE_BATCH_SIZE)));
    if (pageSnap.empty) break;

    showStatus(
      deletedCount === 0
        ? "Deleting journal tasks and archives…"
        : `Deleting journal tasks and archives (${deletedCount} removed)…`
    );

    const batch = writeBatch(db);
    pageSnap.forEach((docSnap) => batch.delete(docSnap.ref));
    await batch.commit();
    deletedCount += pageSnap.size;
  }
}

async function handleSignIn() {
  if (isBusy || !auth) return;
  isBusy = true;
  clearError();
  clearStatus();
  elSuccessBanner.hidden = true;
  elSignInButton.disabled = true;

  try {
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });
    const result = await signInWithPopup(auth, provider);
    setSignedInView(result.user);
  } catch (error) {
    const message = describeError(error);
    if (message) showError(message);
    elSignInButton.disabled = false;
  } finally {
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
  setDeletingControlsDisabled(true);

  try {
    if (!isRecentLogin(user)) {
      showStatus("Confirming your Google account…");
      const provider = new GoogleAuthProvider();
      provider.setCustomParameters({ prompt: "select_account" });
      await reauthenticateWithPopup(user, provider);
    }

    await deleteAllFirestoreUserData(user.uid);
    showStatus("Deleting authentication account…");
    await deleteUser(user);

    clearStatus();
    elSignedIn.hidden = true;
    elSignedOut.hidden = true;
    elSuccessBanner.hidden = false;
  } catch (error) {
    clearStatus();
    const message = describeError(error);
    if (message) showError(message);
    if (error && error.code === "auth/requires-recent-login") {
      try {
        await signOut(auth);
      } catch (_) {
        // Ignore cleanup sign-out failure.
      }
      setSignedOutView();
    } else {
      setDeletingControlsDisabled(false);
    }
  } finally {
    isBusy = false;
  }
}

async function bootstrap() {
  try {
    const response = await fetch("/__/firebase/init.json", { cache: "no-store" });
    if (!response.ok) {
      throw new Error(`Firebase init failed (${response.status})`);
    }
    const config = await response.json();
    const app = initializeApp(config);
    auth = initializeAuth(app, {
      persistence: inMemoryPersistence,
      popupRedirectResolver: browserPopupRedirectResolver,
    });
    db = getFirestore(app, FIRESTORE_DATABASE_ID);

    elConfirmCheckbox.addEventListener("change", () => {
      if (!isBusy) {
        elDeleteButton.disabled = !elConfirmCheckbox.checked;
      }
    });
    elSignInButton.addEventListener("click", handleSignIn);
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

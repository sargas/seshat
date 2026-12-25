import { signOut } from "https://www.gstatic.com/firebasejs/13.4.0/firebase-auth.js";
import {
  describeFirebaseError,
  fetchAndDownloadJournalExport,
  initSeshatFirebase,
  signInWithGooglePopup,
} from "./firebase-web.js";

const FALLBACK_EXPORT_ERROR =
  "Could not export your journal data. Please try again, or email joe@neoturbine.net to request a copy.";

const elLoading = document.getElementById("state-loading");
const elSignedOut = document.getElementById("state-signed-out");
const elSignedIn = document.getElementById("state-signed-in");
const elSignedInEmail = document.getElementById("signed-in-email");
const elSignInButton = document.getElementById("btn-sign-in");
const elExportButton = document.getElementById("btn-export");
const elSignOutButton = document.getElementById("btn-sign-out");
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

function showSuccess(message) {
  elSuccessBanner.textContent = message;
  elSuccessBanner.hidden = false;
}

function clearSuccess() {
  elSuccessBanner.textContent = "";
  elSuccessBanner.hidden = true;
}

function setSignedOutView() {
  elLoading.hidden = true;
  elSignedIn.hidden = true;
  elSignedOut.hidden = false;
  elSignedInEmail.textContent = "";
  elSignInButton.disabled = false;
}

function setSignedInView(user) {
  elLoading.hidden = true;
  elSignedOut.hidden = true;
  elSignedIn.hidden = false;
  elSignedInEmail.textContent = user.email || user.displayName || "Signed-in Google account";
  elExportButton.disabled = false;
  elSignOutButton.disabled = false;
}

function setSignedInControlsDisabled(disabled) {
  elExportButton.disabled = disabled;
  elSignOutButton.disabled = disabled;
}

async function handleSignIn() {
  if (isBusy || !auth) return;
  isBusy = true;
  clearError();
  clearStatus();
  clearSuccess();
  elSignInButton.disabled = true;

  try {
    const result = await signInWithGooglePopup(auth);
    setSignedInView(result.user);
  } catch (error) {
    const message = describeFirebaseError(error, FALLBACK_EXPORT_ERROR);
    if (message) showError(message);
    elSignInButton.disabled = false;
  } finally {
    isBusy = false;
  }
}

async function handleSignOut() {
  if (isBusy || !auth) return;
  isBusy = true;
  clearError();
  clearStatus();
  clearSuccess();
  try {
    await signOut(auth);
  } finally {
    setSignedOutView();
    isBusy = false;
  }
}

async function handleExport() {
  if (isBusy || !auth || !db) return;
  const user = auth.currentUser;
  if (!user) {
    setSignedOutView();
    return;
  }

  isBusy = true;
  clearError();
  clearSuccess();
  setSignedInControlsDisabled(true);

  try {
    const { filename } = await fetchAndDownloadJournalExport(db, user, showStatus);
    clearStatus();
    showSuccess(`Your journal export (${filename}) has started downloading.`);
  } catch (error) {
    clearStatus();
    const message = describeFirebaseError(error, FALLBACK_EXPORT_ERROR);
    if (message) showError(message);
  } finally {
    setSignedInControlsDisabled(false);
    isBusy = false;
  }
}

async function bootstrap() {
  try {
    const firebase = await initSeshatFirebase();
    auth = firebase.auth;
    db = firebase.db;

    elSignInButton.addEventListener("click", handleSignIn);
    elExportButton.addEventListener("click", handleExport);
    elSignOutButton.addEventListener("click", handleSignOut);

    setSignedOutView();
  } catch (_) {
    elLoading.hidden = true;
    showError(
      "Self-service export is temporarily unavailable. You can export your journal inside the Seshat app (Settings → Export journal data) or email joe@neoturbine.net."
    );
  }
}

bootstrap();

export function createSelfServicePage(config, deps) {
  const doc = deps.doc ?? document;
  const exportFallbackError = config.exportFallbackError ?? config.signInFallbackError;

  const elLoading = doc.getElementById("state-loading");
  const elSignedOut = doc.getElementById("state-signed-out");
  const elSignedIn = doc.getElementById("state-signed-in");
  const elSignedInEmail = doc.getElementById("signed-in-email");
  const elSignInButton = doc.getElementById("btn-sign-in");
  const elExportButton = doc.getElementById("btn-export");
  const elSignOutButton = doc.getElementById(config.signOutButtonId || "btn-sign-out");
  const elStatusBanner = doc.getElementById("status-banner");
  const elErrorBanner = doc.getElementById("error-banner");
  const elSuccessBanner = doc.getElementById("success-banner");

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

  function resetSuccess() {
    if (!config.preserveStaticSuccessBanner) {
      elSuccessBanner.textContent = "";
    }
    elSuccessBanner.hidden = true;
  }

  function setSignedOutView() {
    elLoading.hidden = true;
    elSignedIn.hidden = true;
    elSignedOut.hidden = false;
    elSignedInEmail.textContent = "";
    elSignInButton.disabled = false;
    config.onSignedOut?.();
  }

  function setSignedInView(user) {
    elLoading.hidden = true;
    elSignedOut.hidden = true;
    resetSuccess();
    elSignedIn.hidden = false;
    elSignedInEmail.textContent = user.email || user.displayName || "Signed-in Google account";
    elExportButton.disabled = false;
    elSignOutButton.disabled = false;
    config.onSignedIn?.(user);
  }

  function setSignedInControlsDisabled(disabled) {
    elExportButton.disabled = disabled;
    elSignOutButton.disabled = disabled;
    config.onControlsDisabledChange?.(disabled);
  }

  function showTerminalSuccess() {
    elSignedIn.hidden = true;
    elSignedOut.hidden = true;
    elSuccessBanner.hidden = false;
  }

  async function signOutSilently() {
    if (!auth) return;
    try {
      await deps.signOut(auth);
    } catch (_) {
      // Ignore cleanup sign-out failure.
    }
  }

  async function runSignedInAction(action) {
    if (isBusy || !auth || !db) return;
    const user = auth.currentUser;
    if (!user) {
      setSignedOutView();
      return;
    }

    isBusy = true;
    clearError();
    setSignedInControlsDisabled(true);
    try {
      await action({ auth, db, user });
    } finally {
      isBusy = false;
    }
  }

  const ctx = {
    isBusy: () => isBusy,
    showStatus,
    clearStatus,
    showError,
    clearError,
    showSuccess,
    setSignedOutView,
    setSignedInControlsDisabled,
    showTerminalSuccess,
    signOutSilently,
    runSignedInAction,
  };

  async function handleSignIn() {
    if (isBusy || !auth) return;
    isBusy = true;
    clearError();
    clearStatus();
    resetSuccess();
    elSignInButton.disabled = true;

    try {
      const result = await deps.signIn(auth);
      setSignedInView(result.user);
    } catch (error) {
      const message = deps.describeError(error, config.signInFallbackError);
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
    resetSuccess();
    try {
      await deps.signOut(auth);
    } catch (_) {
      // Best-effort sign-out; always reset local UI state.
    } finally {
      setSignedOutView();
      isBusy = false;
    }
  }

  async function handleExport() {
    await runSignedInAction(async ({ db: activeDb, user }) => {
      if (config.onExportStart) {
        config.onExportStart();
      } else {
        resetSuccess();
      }

      try {
        const { filename } = await deps.exportJournal(activeDb, user, showStatus);
        clearStatus();
        if (config.onExportSuccess) {
          config.onExportSuccess(filename, ctx);
        } else if (config.formatExportSuccess) {
          showSuccess(config.formatExportSuccess(filename));
        }
      } catch (error) {
        clearStatus();
        const message = deps.describeError(error, exportFallbackError);
        if (message) showError(message);
      } finally {
        setSignedInControlsDisabled(false);
      }
    });
  }

  async function bootstrap() {
    try {
      const firebase = await deps.initFirebase();
      auth = firebase.auth;
      db = firebase.db;

      elSignInButton.addEventListener("click", handleSignIn);
      elExportButton.addEventListener("click", handleExport);
      elSignOutButton.addEventListener("click", handleSignOut);

      config.onReady?.(ctx);
      setSignedOutView();
    } catch (_) {
      elLoading.hidden = true;
      showError(config.unavailableError);
    }
  }

  return bootstrap();
}

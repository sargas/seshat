import {
  deleteUserAccountAndData,
  describeFirebaseError,
  initSelfServicePage,
} from "./firebase-web.js";

const FALLBACK_DELETE_ERROR =
  "Could not complete this request. Please try again, or email joe@neoturbine.net for manual deletion.";
const FALLBACK_EXPORT_ERROR =
  "Could not export your journal data. Please try again, or visit /export before deleting your account.";

const elConfirmCheckbox = document.getElementById("confirm-checkbox");
const elDeleteButton = document.getElementById("btn-delete");
const elExportSuccessNote = document.getElementById("export-success-note");

function clearExportSuccessNote() {
  elExportSuccessNote.textContent = "";
  elExportSuccessNote.hidden = true;
}

function resetDeleteControls({ enableCheckbox }) {
  elConfirmCheckbox.checked = false;
  if (enableCheckbox) {
    elConfirmCheckbox.disabled = false;
  }
  elDeleteButton.disabled = true;
  clearExportSuccessNote();
}

initSelfServicePage({
  signOutButtonId: "btn-cancel",
  signInFallbackError: FALLBACK_DELETE_ERROR,
  exportFallbackError: FALLBACK_EXPORT_ERROR,
  unavailableError:
    "Self-service deletion is temporarily unavailable. You can delete your account inside the Seshat app (Settings → Delete account) or email joe@neoturbine.net.",
  preserveStaticSuccessBanner: true,
  onSignedOut: () => resetDeleteControls({ enableCheckbox: false }),
  onSignedIn: () => resetDeleteControls({ enableCheckbox: true }),
  onControlsDisabledChange: (disabled) => {
    elConfirmCheckbox.disabled = disabled;
    elDeleteButton.disabled = disabled || !elConfirmCheckbox.checked;
  },
  onExportStart: clearExportSuccessNote,
  onExportSuccess: (filename) => {
    elExportSuccessNote.textContent = `Download started (${filename}). You can now safely proceed with deletion or sign out.`;
    elExportSuccessNote.hidden = false;
  },
  onReady: (ctx) => {
    elConfirmCheckbox.addEventListener("change", () => {
      if (!ctx.isBusy()) {
        elDeleteButton.disabled = !elConfirmCheckbox.checked;
      }
    });

    elDeleteButton.addEventListener("click", async () => {
      if (!elConfirmCheckbox.checked) return;

      await ctx.runSignedInAction(async ({ db, user }) => {
        try {
          await deleteUserAccountAndData(db, user, ctx.showStatus);
          ctx.clearStatus();
          clearExportSuccessNote();
          ctx.showTerminalSuccess();
        } catch (error) {
          ctx.clearStatus();
          const message = describeFirebaseError(error, FALLBACK_DELETE_ERROR);
          if (message) ctx.showError(message);
          if (error && error.code === "auth/requires-recent-login") {
            await ctx.signOutSilently();
            ctx.setSignedOutView();
          } else {
            ctx.setSignedInControlsDisabled(false);
          }
        }
      });
    });
  },
});

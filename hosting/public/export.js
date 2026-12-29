import { initSelfServicePage } from "./firebase-web.js";

const FALLBACK_EXPORT_ERROR =
  "Could not export your journal data. Please try again, or email joe@neoturbine.net to request a copy.";

initSelfServicePage({
  signOutButtonId: "btn-sign-out",
  signInFallbackError: FALLBACK_EXPORT_ERROR,
  exportFallbackError: FALLBACK_EXPORT_ERROR,
  unavailableError:
    "Self-service export is temporarily unavailable. You can export your journal inside the Seshat app (Settings → Export journal data) or email joe@neoturbine.net.",
  formatExportSuccess: (filename) =>
    `Your journal export (${filename}) has started downloading.`,
});

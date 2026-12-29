package net.neoturbine.seshat.domain.port

/**
 * Outbound port for recording PII-free non-fatal diagnostic errors (such as unexpected
 * Firestore rejections, widget refresh failures, export errors, or auth flow errors).
 * Debug builds route reports to Logcat; release builds route them to opt-in Firebase Crashlytics.
 *
 * Callers and implementations must never attach user-authored task text, email addresses,
 * display names, or raw user IDs to diagnostic reports.
 */
fun interface DiagnosticReporter {
    fun recordNonFatal(
        category: String,
        message: String,
        error: Throwable,
        attributes: Map<String, String>,
    )

    companion object {
        val NoOp: DiagnosticReporter = DiagnosticReporter { _, _, _, _ -> }
    }
}

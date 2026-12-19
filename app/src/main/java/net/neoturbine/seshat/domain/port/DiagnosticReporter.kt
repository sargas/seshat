package net.neoturbine.seshat.domain.port

/**
 * Outbound port for recording PII-free non-fatal diagnostic errors (such as unexpected
 * Firestore rejections, widget refresh failures, or auth flow errors) to crash-reporting
 * telemetry (e.g., Firebase Crashlytics in release builds).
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

    fun recordNonFatal(
        category: String,
        message: String,
        error: Throwable,
    ) = recordNonFatal(
        category = category,
        message = message,
        error = error,
        attributes = emptyMap(),
    )

    companion object {
        val NoOp: DiagnosticReporter = DiagnosticReporter { _, _, _, _ -> }
    }
}

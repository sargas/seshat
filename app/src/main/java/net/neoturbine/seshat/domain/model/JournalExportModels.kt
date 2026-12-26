package net.neoturbine.seshat.domain.model

import java.time.Instant
import java.time.YearMonth

/**
 * Raw server-confirmed journal data fetched for self-service export.
 *
 * [journalMeta] is `null` when the user has not yet initialized `users/{uid}/journal_meta/state`.
 */
data class JournalExportData(
    val journalMeta: JournalMeta?,
    val tasks: List<Task>,
    val archivedMonths: List<YearMonth> = emptyList(),
)

/**
 * Complete, sorted point-in-time snapshot of a user's cloud journal prepared for export.
 */
data class JournalExportSnapshot(
    val exportedAt: Instant,
    val account: UserAccount,
    val journalMeta: JournalMeta?,
    val tasks: List<Task>,
    val archivedMonths: List<YearMonth> = emptyList(),
)

/**
 * Outcome of preparing a self-service journal export.
 */
sealed interface JournalExportResult {
    data class Success(
        val suggestedFileName: String,
        val jsonContent: String,
    ) : JournalExportResult

    data object Offline : JournalExportResult

    data object Failure : JournalExportResult
}

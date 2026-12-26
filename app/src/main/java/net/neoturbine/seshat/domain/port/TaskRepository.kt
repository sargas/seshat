package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.domain.model.ArchivedMonthsPage
import net.neoturbine.seshat.domain.model.JournalExportData
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionSnapshot
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import java.time.LocalDate
import java.time.YearMonth

/**
 * Outbound port for persisting and observing journal tasks and synced metadata.
 */
interface TaskRepository {
    /**
     * Observes synced journal metadata (`activeYearMonth` and `lastDailyReflectionDate`) from a
     * single underlying metadata snapshot stream.
     */
    fun observeJournalMeta(): Flow<JournalMeta>

    /**
     * Records (or clears, for Undo) the most recent calendar day marked reflected.
     */
    suspend fun setLastDailyReflectionDate(date: LocalDate?)

    /**
     * Observes all non-migrated tasks belonging to [activeMonth] or any newer calendar month
     * (`activeMonth >= activeMonth`), keeping pre-rollover captures immediately visible.
     */
    fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>>

    /**
     * Observes all OPEN tasks from months strictly before [beforeMonth] so late-synced tasks
     * from previously offline devices surface immediately after a rollover has already completed.
     */
    fun observeOpenTasksBeforeMonth(beforeMonth: YearMonth): Flow<List<Task>>

    /**
     * Returns all OPEN tasks from months strictly before [beforeMonth] for Monthly Reflection triage.
     */
    suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task>

    /**
     * Fetches a server-confirmed [ReflectionSnapshot] (`journal_meta`, active-month non-migrated
     * tasks, and prior-month open tasks) without falling back to local cache, so background
     * reflection checks do not render stale cross-device state as fresh.
     */
    suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot

    suspend fun getTaskById(id: String): Task?

    /**
     * Creates a brand-new task document without reading the task document first.
     */
    suspend fun createTask(task: Task)

    /**
     * Applies an action-scoped partial update to an existing task document without re-reading it.
     */
    suspend fun updateTask(
        existing: Task,
        updated: Task,
    )

    /**
     * Creates or updates a task when prior document existence is uncertain (e.g., Undo restores).
     */
    suspend fun upsertTask(task: Task)

    suspend fun deleteTask(id: String)

    /**
     * Atomically applies Monthly Reflection closing updates, carried-over target tasks, and newly
     * archived month index entries. When [advanceActiveMonth] is true, also advances
     * `activeYearMonth` to [targetMonth] and records [dailyReflectionDate] as covered in the same
     * transaction.
     */
    suspend fun applyRollover(
        targetMonth: YearMonth,
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>,
        dailyReflectionDate: LocalDate?,
        advanceActiveMonth: Boolean = true,
        archivedMonths: Set<YearMonth> = emptySet(),
    ): RolloverCommitResult

    /**
     * Returns distinct months in `[startInclusive, endExclusive)` that contain at least one task
     * of any status, skipping months already present in [knownNonEmptyMonths].
     */
    suspend fun getNonEmptyMonthsInRange(
        startInclusive: YearMonth,
        endExclusive: YearMonth,
        knownNonEmptyMonths: Set<YearMonth> = emptySet(),
    ): Set<YearMonth>

    /**
     * Fetches one bounded, reverse-chronological page of closed months strictly earlier than
     * [beforeMonth] from the synced `archived_months` index.
     */
    suspend fun getArchivedMonthsPage(
        beforeMonth: YearMonth,
        pageSize: Int = DEFAULT_ARCHIVED_MONTHS_PAGE_SIZE,
    ): ArchivedMonthsPage

    fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>>

    /**
     * Fetches a server-confirmed snapshot of the user's cloud journal metadata and all tasks
     * (active, archived, and migrated) for self-service data export. Requires online connectivity.
     */
    suspend fun fetchJournalExportData(): JournalExportData

    /**
     * Permanently deletes all cloud journal data (`journal_meta/state`, `archived_months`, and all
     * tasks, including archived `MIGRATED` snapshots) for the currently signed-in user. Requires
     * online connectivity and server acknowledgment before returning.
     */
    suspend fun deleteAllUserData()

    companion object {
        const val DEFAULT_ARCHIVED_MONTHS_PAGE_SIZE: Int = 12
    }
}

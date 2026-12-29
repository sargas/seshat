package net.neoturbine.seshat.testutil

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import net.neoturbine.seshat.domain.model.ArchivedMonthsPage
import net.neoturbine.seshat.domain.model.JournalExportData
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionSnapshot
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.TaskRepository
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth

/**
 * Shared in-memory [TaskRepository] fake for unit, ViewModel, Robolectric UI, and screenshot tests.
 */
class FakeTaskRepository(
    initialMonth: YearMonth,
    initialTasks: List<Task> = emptyList(),
    initialArchivedMonths: Set<YearMonth>? = null,
) : TaskRepository {
    val store = MutableStateFlow(initialTasks.associateBy { it.id })
    val activeMonth = MutableStateFlow(initialMonth)
    val lastDailyReflectionDate = MutableStateFlow<LocalDate?>(null)
    val archivedMonths =
        MutableStateFlow(
            initialArchivedMonths
                ?: initialTasks
                    .asSequence()
                    .map { it.activeMonth }
                    .filter { it.isBefore(initialMonth) }
                    .toSet(),
        )

    enum class Op {
        WRITE,
        LOAD_OPEN_BEFORE_MONTH,
        COMMIT_ROLLOVER,
        META_STREAM,
        ACTIVE_MONTH_STREAM,
        PRIOR_OPEN_TASKS_STREAM,
        ARCHIVED_MONTHS_PAGE,
        MONTH_DETAIL_STREAM,
        JOURNAL_EXPORT,
        SERVER_REFLECTION_SNAPSHOT,
    }

    private val nextFailures = mutableMapOf<Op, Throwable>()
    var journalMetaExists: Boolean = true
    var nextRolloverCommitResult: RolloverCommitResult? = null
    var rolloverCalls: Int = 0
    var lastRecordedArchivedMonths: Set<YearMonth> = emptySet()
    var archivedMonthsPageCalls: Int = 0
    var metaSubscriptionCount: Int = 0
    var activeMonthDetailSubscriptions: Int = 0
    var createTaskCalls: Int = 0
    var updateTaskCalls: Int = 0
    var upsertTaskCalls: Int = 0

    val currentMonth: YearMonth get() = activeMonth.value
    val lastDailyReflectionDateValue: LocalDate? get() = lastDailyReflectionDate.value

    fun failNext(
        op: Op,
        error: Throwable = IOException("Simulated ${op.name.lowercase()} failure"),
    ) {
        nextFailures[op] = error
    }

    private fun checkFailure(op: Op) {
        nextFailures.remove(op)?.let { throw it }
    }

    fun setActiveMonth(month: YearMonth) {
        activeMonth.value = month
    }

    fun allTasksFor(month: YearMonth): List<Task> = store.value.values.filter { it.activeMonth == month }

    override fun observeJournalMeta(): Flow<JournalMeta> =
        flow {
            metaSubscriptionCount++
            checkFailure(Op.META_STREAM)
            emitAll(
                combine(activeMonth, lastDailyReflectionDate) { month, reflectionDate ->
                    JournalMeta(
                        activeYearMonth = month,
                        lastDailyReflectionDate = reflectionDate,
                    )
                },
            )
        }

    override suspend fun setLastDailyReflectionDate(date: LocalDate?) {
        checkFailure(Op.WRITE)
        lastDailyReflectionDate.value = date
    }

    override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
        flow {
            checkFailure(Op.ACTIVE_MONTH_STREAM)
            emitAll(
                store.map { map ->
                    map.values.filter { !it.activeMonth.isBefore(activeMonth) && it.status != TaskStatus.MIGRATED }
                },
            )
        }

    override fun observeOpenTasksBeforeMonth(beforeMonth: YearMonth): Flow<List<Task>> =
        flow {
            checkFailure(Op.PRIOR_OPEN_TASKS_STREAM)
            emitAll(
                store.map { map ->
                    map.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }
                },
            )
        }

    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
        checkFailure(Op.LOAD_OPEN_BEFORE_MONTH)
        return store.value.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }
    }

    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
        checkFailure(Op.SERVER_REFLECTION_SNAPSHOT)
        val currentActiveMonth = activeMonth.value
        val allTasks = store.value.values
        return ReflectionSnapshot(
            meta =
                JournalMeta(
                    activeYearMonth = currentActiveMonth,
                    lastDailyReflectionDate = lastDailyReflectionDate.value,
                ),
            activeTasks =
                allTasks.filter { !it.activeMonth.isBefore(currentActiveMonth) && it.status != TaskStatus.MIGRATED },
            priorOpenTasks =
                allTasks.filter { it.activeMonth.isBefore(currentActiveMonth) && it.status == TaskStatus.OPEN },
        )
    }

    override suspend fun getTaskById(id: String): Task? {
        require(Task.isValidId(id)) { "Invalid task ID: $id" }
        return store.value[id]
    }

    override suspend fun createTask(task: Task) {
        require(task.status != TaskStatus.MIGRATED) { "Cannot create a task directly in MIGRATED status" }
        checkFailure(Op.WRITE)
        createTaskCalls++
        store.value = store.value + (task.id to task)
    }

    override suspend fun updateTask(
        existing: Task,
        updated: Task,
    ) {
        require(updated.id == existing.id) { "Updated task ID must match the existing task ID" }
        require(existing.status != TaskStatus.MIGRATED) { "Cannot update a terminal MIGRATED task" }
        checkFailure(Op.WRITE)
        updateTaskCalls++
        store.value = store.value + (updated.id to updated)
    }

    override suspend fun upsertTask(task: Task) {
        val existing = store.value[task.id]
        if (existing == null) {
            require(task.status != TaskStatus.MIGRATED) { "Cannot create a task directly in MIGRATED status" }
        } else {
            require(existing.status != TaskStatus.MIGRATED) { "Cannot update a terminal MIGRATED task" }
        }
        checkFailure(Op.WRITE)
        upsertTaskCalls++
        store.value = store.value + (task.id to task)
    }

    override suspend fun deleteTask(id: String) {
        require(Task.isValidId(id)) { "Invalid task ID: $id" }
        checkFailure(Op.WRITE)
        store.value = store.value - id
    }

    override suspend fun applyRollover(
        targetMonth: YearMonth,
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>,
        dailyReflectionDate: LocalDate?,
        advanceActiveMonth: Boolean,
        archivedMonths: Set<YearMonth>,
    ): RolloverCommitResult {
        insertedTargetTasks.forEach { task ->
            require(task.status != TaskStatus.MIGRATED) { "Cannot create a task directly in MIGRATED status" }
        }
        checkFailure(Op.COMMIT_ROLLOVER)
        nextRolloverCommitResult?.also { nextRolloverCommitResult = null }?.let { return it }

        val currentActive = activeMonth.value
        val alreadyUpToDate =
            if (advanceActiveMonth) {
                !targetMonth.isAfter(currentActive)
            } else {
                targetMonth.isBefore(currentActive)
            }
        if (alreadyUpToDate) return RolloverCommitResult.AlreadyUpToDate(currentActive)

        val currentStore = store.value
        val allClosingStillOpen =
            updatedClosingTasks.all { closing ->
                currentStore[closing.id]?.status == TaskStatus.OPEN
            }
        if (!allClosingStillOpen) return RolloverCommitResult.TasksChanged

        rolloverCalls++
        lastRecordedArchivedMonths = archivedMonths
        val next = currentStore.toMutableMap()
        updatedClosingTasks.forEach { next[it.id] = it }
        insertedTargetTasks.forEach { target ->
            if (target.id !in next) {
                next[target.id] = target
            }
        }
        store.value = next
        if (archivedMonths.isNotEmpty()) {
            this.archivedMonths.value = this.archivedMonths.value + archivedMonths
        }
        if (advanceActiveMonth) {
            activeMonth.value = targetMonth
            if (dailyReflectionDate != null) {
                lastDailyReflectionDate.value = dailyReflectionDate
            }
        }
        return RolloverCommitResult.Committed
    }

    override suspend fun getNonEmptyMonthsInRange(
        startInclusive: YearMonth,
        endExclusive: YearMonth,
        knownNonEmptyMonths: Set<YearMonth>,
    ): Set<YearMonth> {
        if (!startInclusive.isBefore(endExclusive)) return emptySet()
        return store.value.values
            .asSequence()
            .map { it.activeMonth }
            .filter { !it.isBefore(startInclusive) && it.isBefore(endExclusive) }
            .filterNot { it in knownNonEmptyMonths }
            .toSet()
    }

    override suspend fun getArchivedMonthsPage(
        beforeMonth: YearMonth,
        pageSize: Int,
    ): ArchivedMonthsPage {
        require(pageSize > 0) { "pageSize must be positive, was $pageSize" }
        archivedMonthsPageCalls++
        checkFailure(Op.ARCHIVED_MONTHS_PAGE)
        val matching =
            archivedMonths.value
                .filter { it.isBefore(beforeMonth) }
                .sortedDescending()
        return ArchivedMonthsPage(
            months = matching.take(pageSize),
            hasMore = matching.size > pageSize,
        )
    }

    override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
        flow {
            checkFailure(Op.MONTH_DETAIL_STREAM)
            emitAll(store.map { map -> map.values.filter { it.activeMonth == yearMonth } })
        }.onStart { activeMonthDetailSubscriptions++ }
            .onCompletion { activeMonthDetailSubscriptions-- }

    override suspend fun fetchJournalExportData(): JournalExportData {
        checkFailure(Op.JOURNAL_EXPORT)
        val meta =
            if (journalMetaExists) {
                JournalMeta(
                    activeYearMonth = activeMonth.value,
                    lastDailyReflectionDate = lastDailyReflectionDate.value,
                )
            } else {
                null
            }
        return JournalExportData(
            journalMeta = meta,
            tasks = store.value.values.toList(),
            archivedMonths = archivedMonths.value.sorted(),
        )
    }

    override suspend fun deleteAllUserData() {
        store.value = emptyMap()
        archivedMonths.value = emptySet()
        lastDailyReflectionDate.value = null
    }
}

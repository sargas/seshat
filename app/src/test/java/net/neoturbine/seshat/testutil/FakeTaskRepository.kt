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

    var failNextWrite: Boolean = false
    var failNextLoad: Boolean = false
    var failNextCommit: Boolean = false
    var failNextMetaStream: Boolean = false
    var failNextActiveMonthStream: Boolean = false
    var failNextPriorOpenTasksStream: Boolean = false
    var failNextArchivedMonthsPage: Boolean = false
    var failNextMonthDetailStream: Boolean = false
    var failNextDeleteAllUserData: Boolean = false
    var failNextJournalExport: Boolean = false
    var journalMetaExists: Boolean = true
    var failNextServerReflectionSnapshot: Boolean = false
    var nextRolloverCommitResult: RolloverCommitResult? = null
    var deleteAllUserDataCalls: Int = 0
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

    fun setActiveMonth(month: YearMonth) {
        activeMonth.value = month
    }

    fun allTasksFor(month: YearMonth): List<Task> = store.value.values.filter { it.activeMonth == month }

    override fun observeJournalMeta(): Flow<JournalMeta> =
        flow {
            metaSubscriptionCount++
            if (failNextMetaStream) {
                failNextMetaStream = false
                throw IOException("Simulated metadata stream failure")
            }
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
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Simulated disk failure")
        }
        lastDailyReflectionDate.value = date
    }

    override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
        flow {
            if (failNextActiveMonthStream) {
                failNextActiveMonthStream = false
                throw IOException("Simulated active month stream failure")
            }
            emitAll(
                store.map { map ->
                    map.values.filter { !it.activeMonth.isBefore(activeMonth) && it.status != TaskStatus.MIGRATED }
                },
            )
        }

    override fun observeOpenTasksBeforeMonth(beforeMonth: YearMonth): Flow<List<Task>> =
        flow {
            if (failNextPriorOpenTasksStream) {
                failNextPriorOpenTasksStream = false
                throw IOException("Simulated prior open tasks stream failure")
            }
            emitAll(
                store.map { map ->
                    map.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }
                },
            )
        }

    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
        if (failNextLoad) {
            failNextLoad = false
            throw IOException("Simulated load error")
        }
        return store.value.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }
    }

    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
        if (failNextServerReflectionSnapshot) {
            failNextServerReflectionSnapshot = false
            throw IOException("Simulated server reflection snapshot failure")
        }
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
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Simulated disk failure")
        }
        createTaskCalls++
        store.value = store.value + (task.id to task)
    }

    override suspend fun updateTask(
        existing: Task,
        updated: Task,
    ) {
        require(updated.id == existing.id) { "Updated task ID must match the existing task ID" }
        require(existing.status != TaskStatus.MIGRATED) { "Cannot update a terminal MIGRATED task" }
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Simulated disk failure")
        }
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
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Simulated disk failure")
        }
        upsertTaskCalls++
        store.value = store.value + (task.id to task)
    }

    override suspend fun deleteTask(id: String) {
        require(Task.isValidId(id)) { "Invalid task ID: $id" }
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("Simulated disk failure")
        }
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
        if (failNextCommit) {
            failNextCommit = false
            throw IOException("Simulated transaction error")
        }
        val forced = nextRolloverCommitResult?.also { nextRolloverCommitResult = null }
        val currentActive = activeMonth.value
        val currentStore = store.value
        val alreadyUpToDate =
            if (advanceActiveMonth) {
                !targetMonth.isAfter(currentActive)
            } else {
                targetMonth.isBefore(currentActive)
            }
        val allClosingStillOpen =
            updatedClosingTasks.all { closing ->
                currentStore[closing.id]?.status == TaskStatus.OPEN
            }
        return when {
            forced != null -> {
                forced
            }

            alreadyUpToDate -> {
                RolloverCommitResult.AlreadyUpToDate(currentActive)
            }

            !allClosingStillOpen -> {
                RolloverCommitResult.TasksChanged
            }

            else -> {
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
                RolloverCommitResult.Committed
            }
        }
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
        if (failNextArchivedMonthsPage) {
            failNextArchivedMonthsPage = false
            throw IOException("Simulated archived months page failure")
        }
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
            if (failNextMonthDetailStream) {
                failNextMonthDetailStream = false
                throw IOException("Simulated archive month detail stream failure")
            }
            emitAll(store.map { map -> map.values.filter { it.activeMonth == yearMonth } })
        }.onStart { activeMonthDetailSubscriptions++ }
            .onCompletion { activeMonthDetailSubscriptions-- }

    override suspend fun fetchJournalExportData(): JournalExportData {
        if (failNextJournalExport) {
            failNextJournalExport = false
            throw IOException("Simulated journal export fetch error")
        }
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
        if (failNextDeleteAllUserData) {
            failNextDeleteAllUserData = false
            throw IOException("Simulated account data wipe error")
        }
        deleteAllUserDataCalls++
        store.value = emptyMap()
        archivedMonths.value = emptySet()
        lastDailyReflectionDate.value = null
    }
}

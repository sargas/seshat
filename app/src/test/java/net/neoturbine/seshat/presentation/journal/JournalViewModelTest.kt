package net.neoturbine.seshat.presentation.journal

import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class JournalViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val fakeClock = FakeClockProvider(
        today = LocalDate.of(2026, 11, 27),
        now = Instant.parse("2026-11-27T18:00:00Z")
    )
    private lateinit var fakeTaskRepo: FakeTaskRepository
    private lateinit var fakePrefsRepo: FakePreferencesRepository
    private lateinit var viewModel: JournalViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeTaskRepo = FakeTaskRepository()
        fakePrefsRepo = FakePreferencesRepository(YearMonth.of(2026, 11))
        var nextId = 1
        viewModel = JournalViewModel(
            taskRepository = fakeTaskRepo,
            preferencesRepository = fakePrefsRepo,
            buildMonthFeedUseCase = BuildMonthFeedUseCase(),
            clockProvider = fakeClock,
            idGenerator = { "task-${nextId++}" }
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.collectUiState() = backgroundScope.launch {
        viewModel.uiState.collect {}
    }

    @Test
    fun `capturing plain text creates open task for today and clears input`() = runTest {
        collectUiState()
        advanceUntilIdle()

        viewModel.onIntent(JournalIntent.CaptureTextChanged("   "))
        viewModel.onIntent(JournalIntent.SubmitCapture)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.feed.isEmpty)

        viewModel.onIntent(JournalIntent.CaptureTextChanged("  Replace water filter  "))
        viewModel.onIntent(JournalIntent.SubmitCapture)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("", state.captureText)
        assertEquals(1, state.feed.openTaskCount)
        val created = state.feed.dailyLogs.single().tasks.single()
        assertEquals("Replace water filter", created.title)
        assertEquals(TaskStatus.OPEN, created.status)
        assertEquals(LocalDate.of(2026, 11, 27), created.loggedDate)
        assertEquals(0, created.carryoverCount)
    }

    @Test
    fun `toggling done emits undo effect and undo restores original open snapshot`() = runTest {
        collectUiState()
        val effects = mutableListOf<JournalEffect>()
        backgroundScope.launch { viewModel.effects.collect { effects += it } }
        advanceUntilIdle()

        viewModel.onIntent(JournalIntent.CaptureTextChanged("Schedule emissions test"))
        viewModel.onIntent(JournalIntent.SubmitCapture)
        advanceUntilIdle()

        viewModel.onIntent(JournalIntent.ToggleTaskDone("task-1"))
        advanceUntilIdle()

        val doneTask = viewModel.uiState.value.feed.dailyLogs.single().tasks.single()
        assertEquals(TaskStatus.DONE, doneTask.status)
        assertNotNull(doneTask.resolvedAt)
        assertEquals(0, viewModel.uiState.value.feed.openTaskCount)

        val undoEffect = effects.last() as JournalEffect.ShowUndoSnackbar
        assertEquals(SnackbarKind.TASK_DONE, undoEffect.kind)

        viewModel.onIntent(JournalIntent.PerformUndo(undoEffect.undoAction))
        advanceUntilIdle()

        val restored = viewModel.uiState.value.feed.dailyLogs.single().tasks.single()
        assertEquals(TaskStatus.OPEN, restored.status)
        assertNull(restored.resolvedAt)
        assertEquals(1, viewModel.uiState.value.feed.openTaskCount)
    }

    @Test
    fun `editing title and target date persists cleanly`() = runTest {
        collectUiState()
        advanceUntilIdle()

        viewModel.onIntent(JournalIntent.CaptureTextChanged("Renew registration"))
        viewModel.onIntent(JournalIntent.SubmitCapture)
        advanceUntilIdle()

        viewModel.onIntent(JournalIntent.OpenTaskEditor("task-1"))
        advanceUntilIdle()
        assertEquals("task-1", viewModel.uiState.value.editingTask?.id)

        val target = LocalDate.of(2026, 12, 28)
        viewModel.onIntent(
            JournalIntent.SaveTaskEdits(
                taskId = "task-1",
                newTitle = "Renew car registration online",
                targetDate = target
            )
        )
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.editingTask)
        val updated = viewModel.uiState.value.feed.dailyLogs.single().tasks.single()
        assertEquals("Renew car registration online", updated.title)
        assertEquals(target, updated.targetDate)
    }

    @Test
    fun `crossing out and deleting support undo restoration`() = runTest {
        collectUiState()
        val effects = mutableListOf<JournalEffect>()
        backgroundScope.launch { viewModel.effects.collect { effects += it } }
        advanceUntilIdle()

        viewModel.onIntent(JournalIntent.CaptureTextChanged("Call plumber"))
        viewModel.onIntent(JournalIntent.SubmitCapture)
        advanceUntilIdle()

        viewModel.onIntent(JournalIntent.ToggleTaskCrossedOut("task-1"))
        advanceUntilIdle()
        assertEquals(
            TaskStatus.CROSSED_OUT,
            viewModel.uiState.value.feed.dailyLogs.single().tasks.single().status
        )

        viewModel.onIntent(JournalIntent.DeleteTask("task-1"))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.feed.isEmpty)

        val deleteEffect = effects.last() as JournalEffect.ShowUndoSnackbar
        assertEquals(SnackbarKind.TASK_DELETED, deleteEffect.kind)

        viewModel.onIntent(JournalIntent.PerformUndo(deleteEffect.undoAction))
        advanceUntilIdle()

        val restored = viewModel.uiState.value.feed.dailyLogs.single().tasks.single()
        assertEquals("Call plumber", restored.title)
        assertEquals(TaskStatus.CROSSED_OUT, restored.status)
    }

    @Test
    fun `detects pending rollover when clock advances into a new calendar month`() = runTest {
        collectUiState()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingRolloverTarget)

        fakeClock.today = LocalDate.of(2026, 12, 2)
        viewModel.onIntent(JournalIntent.RefreshClock)
        advanceUntilIdle()

        assertEquals(YearMonth.of(2026, 12), viewModel.uiState.value.pendingRolloverTarget)
        assertTrue(viewModel.uiState.value.hasPendingRollover)
    }

    private class FakeClockProvider(
        var today: LocalDate,
        private val now: Instant
    ) : ClockProvider {
        override fun today(): LocalDate = today
        override fun currentYearMonth(): YearMonth = YearMonth.from(today)
        override fun now(): Instant = now
    }

    private class FakeTaskRepository : TaskRepository {
        private val store = MutableStateFlow<Map<String, Task>>(emptyMap())

        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map { map ->
                map.values.filter { it.activeMonth == activeMonth && it.status != TaskStatus.MIGRATED }
            }

        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { it.activeMonth == activeMonth && it.status != TaskStatus.MIGRATED }

        override suspend fun getTaskById(id: String): Task? = store.value[id]

        override suspend fun upsertTask(task: Task) {
            store.value = store.value + (task.id to task)
        }

        override suspend fun deleteTask(id: String) {
            store.value = store.value - id
        }

        override suspend fun applyRollover(
            updatedClosingTasks: List<Task>,
            insertedTargetTasks: List<Task>
        ) {
            val next = store.value.toMutableMap()
            updatedClosingTasks.forEach { next[it.id] = it }
            insertedTargetTasks.forEach { next[it.id] = it }
            store.value = next
        }

        override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
            store.map { map -> map.values.filter { it.activeMonth.isBefore(beforeMonth) } }

        override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
            store.map { map -> map.values.filter { it.activeMonth == yearMonth } }

        override fun observeTotalTaskCount(): Flow<Int> = store.map { it.size }

        override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
            store.map { map ->
                map.values.filter { it.activeMonth.isBefore(beforeMonth) }.map { it.activeMonth }.distinct().size
            }
    }

    private class FakePreferencesRepository(
        initialMonth: YearMonth
    ) : JournalPreferencesRepository {
        private val monthFlow = MutableStateFlow(initialMonth)
        private val displayFlow = MutableStateFlow(DisplayPreferences())

        override fun observeActiveYearMonth(): Flow<YearMonth> = monthFlow

        override suspend fun setActiveYearMonth(yearMonth: YearMonth) {
            monthFlow.value = yearMonth
        }

        override fun observeDisplayPreferences(): Flow<DisplayPreferences> = displayFlow

        override suspend fun setThemePreference(preference: ThemePreference) {
            displayFlow.value = displayFlow.value.copy(themePreference = preference)
        }

        override suspend fun setDynamicColor(enabled: Boolean) {
            displayFlow.value = displayFlow.value.copy(dynamicColor = enabled)
        }
    }
}

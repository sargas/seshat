package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `lists closed months reverse-chronologically and loads read-only month detail`() = runTest {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)

        val tasks = listOf(
            Task(
                id = "oct-1",
                title = "October finished item",
                status = TaskStatus.DONE,
                loggedDate = LocalDate.of(2026, 10, 8),
                activeMonth = oct,
                createdAt = Instant.ofEpochMilli(100L)
            ),
            Task(
                id = "nov-1",
                title = "November migrated item",
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 11, 4),
                activeMonth = nov,
                createdAt = Instant.ofEpochMilli(200L)
            ),
            Task(
                id = "dec-1",
                title = "December active item",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 12, 1),
                activeMonth = dec,
                createdAt = Instant.ofEpochMilli(300L)
            )
        )

        val repo = FakeArchiveTaskRepo(tasks)
        val prefs = object : JournalPreferencesRepository {
            private val state = MutableStateFlow(dec)
            private val display = MutableStateFlow(DisplayPreferences())
            override fun observeActiveYearMonth(): Flow<YearMonth> = state
            override suspend fun setActiveYearMonth(yearMonth: YearMonth) { state.value = yearMonth }
            override fun observeDisplayPreferences(): Flow<DisplayPreferences> = display
            override suspend fun setThemePreference(preference: ThemePreference) {
                display.value = display.value.copy(themePreference = preference)
            }
            override suspend fun setDynamicColor(enabled: Boolean) {
                display.value = display.value.copy(dynamicColor = enabled)
            }
        }
        val clock = object : ClockProvider {
            override fun today(): LocalDate = LocalDate.of(2026, 12, 3)
            override fun currentYearMonth(): YearMonth = dec
            override fun now(): Instant = Instant.parse("2026-12-03T12:00:00Z")
        }

        val viewModel = ArchiveViewModel(
            taskRepository = repo,
            preferencesRepository = prefs,
            buildArchiveUseCase = BuildArchiveUseCase(),
            clockProvider = clock
        )

        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(listOf(nov, oct), viewModel.uiState.value.closedMonths.map { it.yearMonth })

        viewModel.onIntent(ArchiveIntent.SelectMonth(nov))
        advanceUntilIdle()

        val detail = viewModel.uiState.value.selectedMonthDetail
        assertNotNull(detail)
        assertEquals(nov, detail!!.yearMonth)
        assertEquals(listOf("nov-1"), detail.dailyLogs.single().tasks.map { it.id })
    }

    private class FakeArchiveTaskRepo(initial: List<Task>) : TaskRepository {
        private val store = MutableStateFlow(initial.associateBy { it.id })
        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth == activeMonth && t.status != TaskStatus.MIGRATED } }
        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { it.activeMonth == activeMonth && it.status != TaskStatus.MIGRATED }
        override suspend fun getTaskById(id: String): Task? = store.value[id]
        override suspend fun upsertTask(task: Task) { store.value = store.value + (task.id to task) }
        override suspend fun deleteTask(id: String) { store.value = store.value - id }
        override suspend fun applyRollover(updatedClosingTasks: List<Task>, insertedTargetTasks: List<Task>) = Unit
        override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth.isBefore(beforeMonth) } }
        override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth == yearMonth } }
        override fun observeTotalTaskCount(): Flow<Int> = store.map { it.size }
        override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
            store.map { map ->
                map.values.filter { it.activeMonth.isBefore(beforeMonth) }.map { it.activeMonth }.distinct().size
            }
    }
}

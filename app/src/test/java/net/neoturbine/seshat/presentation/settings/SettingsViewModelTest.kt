package net.neoturbine.seshat.presentation.settings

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
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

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
    fun `observes display preferences journal stats and updates theme and dynamic color`() = runTest {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)

        val prefs = FakeSettingsPrefsRepo()
        val tasks = FakeSettingsTaskRepo(
            initialMonth = dec,
            initial = listOf(
                Task(
                    id = "oct-1",
                    title = "Old oct task",
                    status = TaskStatus.DONE,
                    loggedDate = LocalDate.of(2026, 10, 3),
                    activeMonth = oct,
                    createdAt = Instant.ofEpochMilli(100L)
                ),
                Task(
                    id = "nov-1",
                    title = "Old nov task",
                    status = TaskStatus.MIGRATED,
                    loggedDate = LocalDate.of(2026, 11, 5),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(200L)
                ),
                Task(
                    id = "dec-1",
                    title = "Active dec task",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 12, 1),
                    activeMonth = dec,
                    createdAt = Instant.ofEpochMilli(300L)
                )
            )
        )

        val viewModel = SettingsViewModel(
            preferencesRepository = prefs,
            taskRepository = tasks
        )

        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        val initial = viewModel.uiState.value
        assertFalse(initial.isLoading)
        assertEquals(ThemePreference.SYSTEM, initial.displayPreferences.themePreference)
        assertFalse(initial.displayPreferences.dynamicColor)
        assertEquals(3, initial.stats.totalEntries)
        assertEquals(2, initial.stats.archivedMonthsCount)
        assertEquals(dec, initial.activeYearMonth)

        viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.DARK))
        viewModel.onIntent(SettingsIntent.SetDynamicColor(true))
        advanceUntilIdle()

        val updated = viewModel.uiState.value
        assertEquals(ThemePreference.DARK, updated.displayPreferences.themePreference)
        assertTrue(updated.displayPreferences.dynamicColor)

        viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.LIGHT))
        viewModel.onIntent(SettingsIntent.SetDynamicColor(false))
        advanceUntilIdle()

        assertEquals(ThemePreference.LIGHT, viewModel.uiState.value.displayPreferences.themePreference)
        assertFalse(viewModel.uiState.value.displayPreferences.dynamicColor)
    }

    private class FakeSettingsPrefsRepo : JournalPreferencesRepository {
        private val displayFlow = MutableStateFlow(DisplayPreferences())

        override fun observeDisplayPreferences(): Flow<DisplayPreferences> = displayFlow
        override suspend fun setThemePreference(preference: ThemePreference) {
            displayFlow.value = displayFlow.value.copy(themePreference = preference)
        }

        override suspend fun setDynamicColor(enabled: Boolean) {
            displayFlow.value = displayFlow.value.copy(dynamicColor = enabled)
        }
    }

    private class FakeSettingsTaskRepo(
        initialMonth: YearMonth,
        initial: List<Task>
    ) : TaskRepository {
        private val activeMonthFlow = MutableStateFlow(initialMonth)
        private val store = MutableStateFlow(initial.associateBy { it.id })

        override fun observeActiveYearMonth(): Flow<YearMonth> = activeMonthFlow
        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> !t.activeMonth.isBefore(activeMonth) && t.status != TaskStatus.MIGRATED } }
        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { !it.activeMonth.isBefore(activeMonth) && it.status != TaskStatus.MIGRATED }
        override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> =
            store.value.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }
        override suspend fun getTaskById(id: String): Task? = store.value[id]
        override suspend fun upsertTask(task: Task) { store.value = store.value + (task.id to task) }
        override suspend fun deleteTask(id: String) { store.value = store.value - id }
        override suspend fun applyRollover(
            targetMonth: YearMonth,
            updatedClosingTasks: List<Task>,
            insertedTargetTasks: List<Task>
        ) {
            activeMonthFlow.value = targetMonth
        }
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

package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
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
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.coroutines.CoroutineContext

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
    fun `lists closed months reverse-chronologically and loads read-only month detail`() =
        runTest {
            val oct = YearMonth.of(2026, 10)
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)

            val tasks =
                listOf(
                    Task(
                        id = "oct-1",
                        title = "October finished item",
                        status = TaskStatus.DONE,
                        loggedDate = LocalDate.of(2026, 10, 8),
                        activeMonth = oct,
                        createdAt = Instant.ofEpochMilli(100L),
                    ),
                    Task(
                        id = "nov-1",
                        title = "November migrated item",
                        status = TaskStatus.MIGRATED,
                        loggedDate = LocalDate.of(2026, 11, 4),
                        activeMonth = nov,
                        createdAt = Instant.ofEpochMilli(200L),
                    ),
                    Task(
                        id = "dec-1",
                        title = "December active item",
                        status = TaskStatus.OPEN,
                        loggedDate = LocalDate.of(2026, 12, 1),
                        activeMonth = dec,
                        createdAt = Instant.ofEpochMilli(300L),
                    ),
                )

            val repo = FakeArchiveTaskRepo(initialMonth = dec, initial = tasks)
            val clock =
                object : ClockProvider {
                    override fun today(): LocalDate = LocalDate.of(2026, 12, 3)

                    override fun currentYearMonth(): YearMonth = dec

                    override fun now(): Instant = Instant.parse("2026-12-03T12:00:00Z")
                }

            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = clock,
                    dispatcherProvider =
                        object : DispatcherProvider {
                            override val default: CoroutineDispatcher = testDispatcher
                            override val io: CoroutineDispatcher = testDispatcher
                        },
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(
                listOf(nov, oct),
                viewModel.uiState.value.closedMonths
                    .map { it.yearMonth },
            )

            viewModel.onIntent(ArchiveIntent.SelectMonth(nov))
            advanceUntilIdle()

            val detail = viewModel.uiState.value.selectedMonthDetail
            assertNotNull(detail)
            assertEquals(nov, detail!!.yearMonth)
            assertEquals(
                listOf("nov-1"),
                detail.dailyLogs
                    .single()
                    .tasks
                    .map { it.id },
            )
        }

    @Test
    fun `offloads archive summary and month detail projections onto injected default dispatcher`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val repo =
                FakeArchiveTaskRepo(
                    initialMonth = dec,
                    initial =
                        listOf(
                            Task(
                                id = "nov-1",
                                title = "Archived November task",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 11, 10),
                                activeMonth = nov,
                                createdAt = Instant.ofEpochMilli(100L),
                            ),
                        ),
                )
            val clock =
                object : ClockProvider {
                    override fun today(): LocalDate = LocalDate.of(2026, 12, 3)

                    override fun currentYearMonth(): YearMonth = dec

                    override fun now(): Instant = Instant.parse("2026-12-03T12:00:00Z")
                }
            val trackingDefault =
                object : CoroutineDispatcher() {
                    var dispatchCount: Int = 0
                        private set

                    override fun dispatch(
                        context: CoroutineContext,
                        block: Runnable,
                    ) {
                        dispatchCount += 1
                        testDispatcher.dispatch(context, block)
                    }
                }
            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = clock,
                    dispatcherProvider =
                        object : DispatcherProvider {
                            override val default: CoroutineDispatcher = trackingDefault
                            override val io: CoroutineDispatcher = testDispatcher
                        },
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            val dispatchesAfterSummary = trackingDefault.dispatchCount
            assertTrue(dispatchesAfterSummary > 0)
            assertEquals(
                listOf(nov),
                viewModel.uiState.value.closedMonths
                    .map { it.yearMonth },
            )

            viewModel.onIntent(ArchiveIntent.SelectMonth(nov))
            advanceUntilIdle()
            assertTrue(trackingDefault.dispatchCount > dispatchesAfterSummary)
            assertEquals(
                nov,
                viewModel.uiState.value.selectedMonthDetail
                    ?.yearMonth,
            )
        }

    private class FakeArchiveTaskRepo(
        initialMonth: YearMonth,
        initial: List<Task>,
    ) : TaskRepository {
        private val activeMonthFlow = MutableStateFlow(initialMonth)
        private val lastDailyReflectionDateFlow = MutableStateFlow<LocalDate?>(null)
        private val store = MutableStateFlow(initial.associateBy { it.id })

        override fun observeActiveYearMonth(): Flow<YearMonth> = activeMonthFlow

        override fun observeLastDailyReflectionDate(): Flow<LocalDate?> = lastDailyReflectionDateFlow

        override suspend fun setLastDailyReflectionDate(date: LocalDate?) {
            lastDailyReflectionDateFlow.value = date
        }

        override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
            store.map {
                it.values.filter { t ->
                    !t.activeMonth.isBefore(activeMonth) && t.status != TaskStatus.MIGRATED
                }
            }

        override suspend fun getActiveMonthTasks(activeMonth: YearMonth): List<Task> =
            store.value.values.filter { !it.activeMonth.isBefore(activeMonth) && it.status != TaskStatus.MIGRATED }

        override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> =
            store.value.values.filter { it.activeMonth.isBefore(beforeMonth) && it.status == TaskStatus.OPEN }

        override suspend fun getTaskById(id: String): Task? = store.value[id]

        override suspend fun upsertTask(task: Task) {
            store.value = store.value + (task.id to task)
        }

        override suspend fun deleteTask(id: String) {
            store.value = store.value - id
        }

        override suspend fun applyRollover(
            targetMonth: YearMonth,
            updatedClosingTasks: List<Task>,
            insertedTargetTasks: List<Task>,
            dailyReflectionDate: LocalDate,
        ) {
            activeMonthFlow.value = targetMonth
            lastDailyReflectionDateFlow.value = dailyReflectionDate
        }

        override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth.isBefore(beforeMonth) } }

        override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
            store.map { it.values.filter { t -> t.activeMonth == yearMonth } }

        override fun observeTotalTaskCount(): Flow<Int> = store.map { it.size }

        override fun observeArchivedMonthCount(beforeMonth: YearMonth): Flow<Int> =
            store.map { map ->
                map.values
                    .filter { it.activeMonth.isBefore(beforeMonth) }
                    .map { it.activeMonth }
                    .distinct()
                    .size
            }
    }
}

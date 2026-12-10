package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveMonthViewModelTest {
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
    fun `loads read-only month detail for target yearMonth`() =
        runTest {
            val oct = YearMonth.of(2026, 10)
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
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
                        ),
                )

            val viewModel =
                ArchiveMonthViewModel(
                    yearMonth = nov,
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(nov, state.yearMonth)
            assertFalse(state.isLoading)
            assertFalse(state.hasLoadError)
            val detail = state.detail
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
    fun `detail stream error surfaces hasLoadError and recovers on RetryLoad`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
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
                ).apply {
                    failNextMonthDetailStream = true
                }

            val viewModel =
                ArchiveMonthViewModel(
                    yearMonth = nov,
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.hasLoadError)
            assertFalse(viewModel.uiState.value.isLoading)
            assertNull(viewModel.uiState.value.detail)

            viewModel.onIntent(ArchiveMonthIntent.RetryLoad)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.hasLoadError)
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(
                nov,
                viewModel.uiState.value.detail
                    ?.yearMonth,
            )
        }

    @Test
    fun `cancelling uiState collection stops active month detail subscription`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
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

            val viewModel =
                ArchiveMonthViewModel(
                    yearMonth = nov,
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                )

            val collectorJob = backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(1, repo.activeMonthDetailSubscriptions)
            assertNotNull(viewModel.uiState.value.detail)

            collectorJob.cancel()
            advanceTimeBy(5_001L)
            advanceUntilIdle()
            assertEquals(0, repo.activeMonthDetailSubscriptions)
        }

    @Test
    fun `exposes hasOpenTasks when a closed archive month contains a late-synced OPEN task`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            Task(
                                id = "nov-done",
                                title = "Completed in November",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 11, 10),
                                activeMonth = nov,
                                createdAt = Instant.ofEpochMilli(100L),
                            ),
                        ),
                )
            val viewModel =
                ArchiveMonthViewModel(
                    yearMonth = nov,
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                )
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.hasOpenTasks)

            repo.createTask(
                Task(
                    id = "nov-late-open",
                    title = "Late synced offline task",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 28),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(200L),
                ),
            )
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.hasOpenTasks)
        }
}

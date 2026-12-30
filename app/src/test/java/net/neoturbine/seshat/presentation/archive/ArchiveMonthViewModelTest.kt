package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveMonthViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    @Test
    fun `loads read-only month detail for target yearMonth`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "oct-1",
                                title = "October finished item",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 10, 8),
                            ),
                            testTask(
                                id = "nov-1",
                                title = "November migrated item",
                                status = TaskStatus.MIGRATED,
                                loggedDate = LocalDate.of(2026, 11, 4),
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
            assertEquals(nov, detail!!.activeMonth)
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
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "nov-1",
                                title = "Archived November task",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 11, 10),
                            ),
                        ),
                ).apply { failNext(FakeTaskRepository.Op.MONTH_DETAIL_STREAM) }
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
                    ?.activeMonth,
            )
        }

    @Test
    fun `cancelling uiState collection stops active month detail subscription`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "nov-1",
                                title = "Archived November task",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 11, 10),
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
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialTasks =
                        listOf(
                            testTask(
                                id = "nov-done",
                                title = "Completed in November",
                                status = TaskStatus.DONE,
                                loggedDate = LocalDate.of(2026, 11, 10),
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
                testTask(
                    id = "nov-late-open",
                    title = "Late synced offline task",
                    loggedDate = LocalDate.of(2026, 11, 28),
                    createdAt = Instant.ofEpochMilli(200L),
                ),
            )
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.hasOpenTasks)
        }
}

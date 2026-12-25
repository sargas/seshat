package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    @Test
    fun `lists closed months reverse-chronologically`() =
        runTest {
            val tasks =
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
                    testTask(
                        id = "dec-1",
                        title = "December active item",
                        loggedDate = LocalDate.of(2026, 12, 1),
                        createdAt = Instant.ofEpochMilli(300L),
                    ),
                )
            val viewModel =
                ArchiveViewModel(
                    taskRepository = FakeTaskRepository(initialMonth = dec, initialTasks = tasks),
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(listOf(nov, oct), viewModel.uiState.value.closedMonths)
            assertFalse(viewModel.uiState.value.isLoadingList)
            assertFalse(viewModel.uiState.value.hasListLoadError)
        }

    @Test
    fun `list stream error surfaces hasListLoadError and recovers on RetryLoad`() =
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
                ).apply { failNextClosedMonthsStream = true }
            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.hasListLoadError)
            assertFalse(viewModel.uiState.value.isLoadingList)

            viewModel.onIntent(ArchiveIntent.RetryLoad)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.hasListLoadError)
            assertEquals(listOf(nov), viewModel.uiState.value.closedMonths)
        }

    @Test
    fun `metadata stream error surfaces hasListLoadError and recovers on RetryLoad`() =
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
                ).apply { failNextMetaStream = true }
            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.hasListLoadError)
            assertFalse(viewModel.uiState.value.isLoadingList)

            viewModel.onIntent(ArchiveIntent.RetryLoad)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.hasListLoadError)
            assertEquals(listOf(nov), viewModel.uiState.value.closedMonths)
        }
}

package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeTaskRepository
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
    fun `lists closed months reverse-chronologically`() =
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

            val repo = FakeTaskRepository(initialMonth = dec, initialTasks = tasks)
            val clock = FakeClockProvider(LocalDate.of(2026, 12, 3))

            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = clock,
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(
                listOf(nov, oct),
                viewModel.uiState.value.closedMonths
                    .map { it.yearMonth },
            )
            assertFalse(viewModel.uiState.value.isLoadingList)
            assertFalse(viewModel.uiState.value.hasListLoadError)
        }

    @Test
    fun `list stream error surfaces hasListLoadError and recovers on RetryLoad`() =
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
                    failNextClosedMonthsStream = true
                }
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
            assertEquals(
                listOf(nov),
                viewModel.uiState.value.closedMonths
                    .map { it.yearMonth },
            )
        }

    @Test
    fun `metadata stream error surfaces hasListLoadError and recovers on RetryLoad`() =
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
                    failNextMetaStream = true
                }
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
            assertEquals(
                listOf(nov),
                viewModel.uiState.value.closedMonths
                    .map { it.yearMonth },
            )
        }
}

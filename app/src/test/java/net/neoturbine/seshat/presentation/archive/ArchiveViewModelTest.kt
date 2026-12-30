package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    private val aug = YearMonth.of(2026, 8)
    private val sep = YearMonth.of(2026, 9)
    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    private fun createViewModel(
        repo: FakeTaskRepository,
        pageSize: Int = ArchiveViewModel.DEFAULT_PAGE_SIZE,
    ): ArchiveViewModel =
        ArchiveViewModel(
            taskRepository = repo,
            buildArchiveUseCase = BuildArchiveUseCase(),
            clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
            pageSize = pageSize,
        )

    @Test
    fun `lists closed months reverse-chronologically in a single page when within page size`() =
        runTest {
            val viewModel =
                createViewModel(
                    FakeTaskRepository(
                        initialMonth = dec,
                        initialArchivedMonths = setOf(oct, nov, dec),
                    ),
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(listOf(nov, oct), viewModel.uiState.value.closedMonths)
            assertFalse(viewModel.uiState.value.isLoadingList)
            assertFalse(viewModel.uiState.value.hasListLoadError)
            assertFalse(viewModel.uiState.value.hasMoreMonths)
            assertFalse(viewModel.uiState.value.isLoadingMore)
            assertFalse(viewModel.uiState.value.hasLoadMoreError)
        }

    @Test
    fun `paginates archived months across multiple LoadMore requests until exhausted`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialArchivedMonths = setOf(aug, sep, oct, nov),
                )
            val viewModel = createViewModel(repo = repo, pageSize = 2)

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(listOf(nov, oct), viewModel.uiState.value.closedMonths)
            assertTrue(viewModel.uiState.value.hasMoreMonths)
            assertEquals(1, repo.archivedMonthsPageCalls)

            viewModel.onIntent(ArchiveIntent.LoadMore)
            advanceUntilIdle()

            assertEquals(listOf(nov, oct, sep, aug), viewModel.uiState.value.closedMonths)
            assertFalse(viewModel.uiState.value.hasMoreMonths)
            assertFalse(viewModel.uiState.value.isLoadingMore)
            assertEquals(2, repo.archivedMonthsPageCalls)

            // Further LoadMore calls are ignored once exhausted
            viewModel.onIntent(ArchiveIntent.LoadMore)
            advanceUntilIdle()
            assertEquals(2, repo.archivedMonthsPageCalls)
        }

    @Test
    fun `page 2 error preserves already-loaded months and recovers on LoadMore retry`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialArchivedMonths = setOf(sep, oct, nov),
                )
            val viewModel = createViewModel(repo = repo, pageSize = 2)

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            assertEquals(listOf(nov, oct), viewModel.uiState.value.closedMonths)
            assertTrue(viewModel.uiState.value.hasMoreMonths)

            repo.failNext(FakeTaskRepository.Op.ARCHIVED_MONTHS_PAGE)
            viewModel.onIntent(ArchiveIntent.LoadMore)
            advanceUntilIdle()

            assertEquals(listOf(nov, oct), viewModel.uiState.value.closedMonths)
            assertTrue(viewModel.uiState.value.hasMoreMonths)
            assertTrue(viewModel.uiState.value.hasLoadMoreError)
            assertFalse(viewModel.uiState.value.isLoadingMore)

            viewModel.onIntent(ArchiveIntent.LoadMore)
            advanceUntilIdle()

            assertEquals(listOf(nov, oct, sep), viewModel.uiState.value.closedMonths)
            assertFalse(viewModel.uiState.value.hasMoreMonths)
            assertFalse(viewModel.uiState.value.hasLoadMoreError)
            assertFalse(viewModel.uiState.value.isLoadingMore)
        }

    @Test
    fun `first page error surfaces hasListLoadError and recovers on RetryLoad`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialArchivedMonths = setOf(nov),
                ).apply { failNext(FakeTaskRepository.Op.ARCHIVED_MONTHS_PAGE) }
            val viewModel = createViewModel(repo)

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
                    initialArchivedMonths = setOf(nov),
                ).apply { failNext(FakeTaskRepository.Op.META_STREAM) }
            val viewModel = createViewModel(repo)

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
    fun `reloads first page cleanly when activeYearMonth advances`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialArchivedMonths = setOf(nov),
                )
            val viewModel = createViewModel(repo)

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(listOf(nov), viewModel.uiState.value.closedMonths)

            val jan2027 = YearMonth.of(2027, 1)
            repo.archivedMonths.value = setOf(nov, dec)
            repo.setActiveMonth(jan2027)
            advanceUntilIdle()

            assertEquals(jan2027, viewModel.uiState.value.activeYearMonth)
            assertEquals(listOf(dec, nov), viewModel.uiState.value.closedMonths)
        }

    @Test
    fun `selecting a month loads read-only detail switching cancels prior listener and clearing stops subscription`() =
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
            val viewModel = createViewModel(repo)

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.selectedMonthDetail)
            assertEquals(0, repo.activeMonthDetailSubscriptions)

            viewModel.onIntent(ArchiveIntent.SelectMonth(nov))
            advanceUntilIdle()

            val novState = viewModel.uiState.value.selectedMonthDetail
            assertNotNull(novState)
            assertEquals(nov, novState!!.yearMonth)
            assertFalse(novState.isLoading)
            assertFalse(novState.hasLoadError)
            assertEquals(nov, novState.detail!!.activeMonth)
            assertEquals(
                listOf("nov-1"),
                novState.detail
                    .dailyLogs
                    .single()
                    .tasks
                    .map { it.id },
            )
            assertEquals(1, repo.activeMonthDetailSubscriptions)

            viewModel.onIntent(ArchiveIntent.SelectMonth(oct))
            advanceUntilIdle()

            val octState = viewModel.uiState.value.selectedMonthDetail
            assertNotNull(octState)
            assertEquals(oct, octState!!.yearMonth)
            assertEquals(oct, octState.detail!!.activeMonth)
            assertEquals(
                listOf("oct-1"),
                octState.detail
                    .dailyLogs
                    .single()
                    .tasks
                    .map { it.id },
            )
            assertEquals(1, repo.activeMonthDetailSubscriptions)

            viewModel.onIntent(ArchiveIntent.SelectMonth(null))
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.selectedMonthDetail)
            assertEquals(0, repo.activeMonthDetailSubscriptions)
        }

    @Test
    fun `detail stream error surfaces selectedMonthDetail hasLoadError and recovers on RetryMonthDetail`() =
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
            val viewModel = createViewModel(repo)

            backgroundScope.launch { viewModel.uiState.collect {} }
            viewModel.onIntent(ArchiveIntent.SelectMonth(nov))
            advanceUntilIdle()

            val errorState = viewModel.uiState.value.selectedMonthDetail
            assertNotNull(errorState)
            assertTrue(errorState!!.hasLoadError)
            assertFalse(errorState.isLoading)
            assertNull(errorState.detail)

            viewModel.onIntent(ArchiveIntent.RetryMonthDetail)
            advanceUntilIdle()

            val recoveredState = viewModel.uiState.value.selectedMonthDetail
            assertNotNull(recoveredState)
            assertFalse(recoveredState!!.hasLoadError)
            assertFalse(recoveredState.isLoading)
            assertEquals(nov, recoveredState.detail?.activeMonth)
        }

    @Test
    fun `cancelling uiState collection stops active month detail subscription after timeout`() =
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
            val viewModel = createViewModel(repo)

            val collectorJob = backgroundScope.launch { viewModel.uiState.collect {} }
            viewModel.onIntent(ArchiveIntent.SelectMonth(nov))
            advanceUntilIdle()
            assertEquals(1, repo.activeMonthDetailSubscriptions)
            assertNotNull(
                viewModel.uiState.value.selectedMonthDetail
                    ?.detail,
            )

            collectorJob.cancel()
            advanceTimeBy(5_001L)
            advanceUntilIdle()
            assertEquals(0, repo.activeMonthDetailSubscriptions)
        }

    @Test
    fun `selectedMonthDetail exposes hasOpenTasks when a closed archive month receives a late-synced OPEN task`() =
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
            val viewModel = createViewModel(repo)

            backgroundScope.launch { viewModel.uiState.collect {} }
            viewModel.onIntent(ArchiveIntent.SelectMonth(nov))
            advanceUntilIdle()

            assertFalse(
                viewModel.uiState.value.selectedMonthDetail!!
                    .hasOpenTasks,
            )

            repo.createTask(
                testTask(
                    id = "nov-late-open",
                    title = "Late synced offline task",
                    loggedDate = LocalDate.of(2026, 11, 28),
                    createdAt = Instant.ofEpochMilli(200L),
                ),
            )
            advanceUntilIdle()

            assertTrue(
                viewModel.uiState.value.selectedMonthDetail!!
                    .hasOpenTasks,
            )
        }
}

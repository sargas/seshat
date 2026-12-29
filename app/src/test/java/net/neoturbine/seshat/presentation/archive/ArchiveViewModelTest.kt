package net.neoturbine.seshat.presentation.archive

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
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

    @Test
    fun `lists closed months reverse-chronologically in a single page when within page size`() =
        runTest {
            val viewModel =
                ArchiveViewModel(
                    taskRepository =
                        FakeTaskRepository(
                            initialMonth = dec,
                            initialArchivedMonths = setOf(oct, nov, dec),
                        ),
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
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
            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
                    pageSize = 2,
                )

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
            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
                    pageSize = 2,
                )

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
                    initialArchivedMonths = setOf(nov),
                ).apply { failNext(FakeTaskRepository.Op.META_STREAM) }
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
    fun `reloads first page cleanly when activeYearMonth advances`() =
        runTest {
            val repo =
                FakeTaskRepository(
                    initialMonth = dec,
                    initialArchivedMonths = setOf(nov),
                )
            val viewModel =
                ArchiveViewModel(
                    taskRepository = repo,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = FakeClockProvider(LocalDate.of(2026, 12, 3)),
                )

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
}

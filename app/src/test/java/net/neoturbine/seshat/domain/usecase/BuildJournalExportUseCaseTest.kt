package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import net.neoturbine.seshat.domain.model.JournalExportData
import net.neoturbine.seshat.domain.model.JournalExportResult
import net.neoturbine.seshat.domain.model.JournalExportSnapshot
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.JournalExportSerializer
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class BuildJournalExportUseCaseTest {
    private val sampleAccount =
        UserAccount(
            uid = "alice_uid_123",
            displayName = "Example User",
            email = "example@example.com",
        )

    private val clock =
        FakeClockProvider(
            today = LocalDate.of(2026, 12, 25),
            now = Instant.parse("2026-12-25T16:15:00Z"),
        )

    private data class ExportGuardCase(
        val name: String,
        val initialOffline: Boolean = false,
        val account: UserAccount? = null,
        val failNextDefault: Boolean = false,
        val failNextError: Throwable? = null,
        val dropConnectivityMidFetch: Boolean = false,
        val triggerTimeout: Boolean = false,
        val expectedResult: JournalExportResult? = null,
        val expectCancellation: Boolean = false,
        val expectedFetchCalls: Int = 1,
    )

    private fun TestScope.createUseCase(
        repo: TaskRepository = FakeTaskRepository(YearMonth.of(2026, 12)),
        account: UserAccount? = sampleAccount,
        connectivity: FakeConnectivityRepository = FakeConnectivityRepository(initialOffline = false),
        serializer: JournalExportSerializer = JournalExportSerializer { "{}" },
    ): BuildJournalExportUseCase =
        BuildJournalExportUseCase(
            taskRepository = repo,
            authSessionRepository = FakeAuthSessionRepository(account),
            connectivityRepository = connectivity,
            clockProvider = clock,
            serializer = serializer,
            encodeDispatcher = StandardTestDispatcher(testScheduler),
        )

    @Test
    fun `sorts tasks chronologically across months and statuses and produces dated filename`() =
        runTest {
            val decTaskLater =
                testTask(
                    id = "task-dec-2",
                    activeMonth = YearMonth.of(2026, 12),
                    loggedDate = LocalDate.of(2026, 12, 5),
                    createdAt = Instant.parse("2026-12-05T12:00:00Z"),
                    sortOrder = 2,
                )
            val decTaskEarlier =
                testTask(
                    id = "task-dec-1",
                    activeMonth = YearMonth.of(2026, 12),
                    loggedDate = LocalDate.of(2026, 12, 5),
                    createdAt = Instant.parse("2026-12-05T12:00:00Z"),
                    sortOrder = 1,
                )
            val octMigrated =
                testTask(
                    id = "task-oct-1",
                    status = TaskStatus.MIGRATED,
                    activeMonth = YearMonth.of(2026, 10),
                    loggedDate = LocalDate.of(2026, 10, 12),
                    createdAt = Instant.parse("2026-10-12T08:00:00Z"),
                )
            val novCarryover =
                testTask(
                    id = "task-nov-1",
                    status = TaskStatus.DONE,
                    activeMonth = YearMonth.of(2026, 11),
                    loggedDate = LocalDate.of(2026, 10, 12),
                    carryoverCount = 1,
                    originTaskId = "task-oct-1",
                    createdAt = Instant.parse("2026-11-01T09:00:00Z"),
                    resolvedAt = Instant.parse("2026-11-10T10:00:00Z"),
                )

            val repo =
                FakeTaskRepository(
                    initialMonth = YearMonth.of(2026, 12),
                    initialTasks = listOf(decTaskLater, novCarryover, decTaskEarlier, octMigrated),
                ).apply {
                    lastDailyReflectionDate.value = LocalDate.of(2026, 12, 24)
                }

            var capturedSnapshot: JournalExportSnapshot? = null
            val useCase =
                createUseCase(
                    repo = repo,
                    serializer =
                        JournalExportSerializer { snapshot ->
                            capturedSnapshot = snapshot
                            "{\"ok\":true}"
                        },
                )

            val result = useCase()

            assertEquals(
                JournalExportResult.Success(
                    suggestedFileName = "seshat-journal-2026-12-25.json",
                    jsonContent = "{\"ok\":true}",
                ),
                result,
            )
            val snapshot = requireNotNull(capturedSnapshot)
            assertEquals(Instant.parse("2026-12-25T16:15:00Z"), snapshot.exportedAt)
            assertEquals(sampleAccount, snapshot.account)
            assertEquals(
                JournalMeta(
                    activeYearMonth = YearMonth.of(2026, 12),
                    lastDailyReflectionDate = LocalDate.of(2026, 12, 24),
                ),
                snapshot.journalMeta,
            )
            assertEquals(
                listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
                snapshot.archivedMonths,
            )
            assertEquals(
                listOf("task-oct-1", "task-nov-1", "task-dec-1", "task-dec-2"),
                snapshot.tasks.map { it.id },
            )
        }

    @Test
    fun `preserves null journalMeta and empty tasks for a brand-new account`() =
        runTest {
            val repo = FakeTaskRepository(YearMonth.of(2026, 12)).apply { journalMetaExists = false }
            var capturedSnapshot: JournalExportSnapshot? = null
            val useCase =
                createUseCase(
                    repo = repo,
                    serializer =
                        JournalExportSerializer { snapshot ->
                            capturedSnapshot = snapshot
                            "{\"empty\":true}"
                        },
                )

            val result = useCase()

            assertTrue(result is JournalExportResult.Success)
            assertNull(capturedSnapshot?.journalMeta)
            assertTrue(capturedSnapshot?.archivedMonths?.isEmpty() == true)
            assertTrue(capturedSnapshot?.tasks?.isEmpty() == true)
        }

    @Test
    fun `handles offline, signed-out, mid-fetch failures, and cancellation`() =
        runTest {
            val cases =
                listOf(
                    ExportGuardCase(
                        name = "pre-fetch offline skips repository fetch",
                        initialOffline = true,
                        account = sampleAccount,
                        expectedResult = JournalExportResult.Offline,
                        expectedFetchCalls = 0,
                    ),
                    ExportGuardCase(
                        name = "signed-out returns Failure without fetching",
                        account = null,
                        expectedResult = JournalExportResult.Failure,
                        expectedFetchCalls = 0,
                    ),
                    ExportGuardCase(
                        name = "online IOException returns Failure",
                        account = sampleAccount,
                        failNextDefault = true,
                        expectedResult = JournalExportResult.Failure,
                    ),
                    ExportGuardCase(
                        name = "mid-fetch connectivity drop before IOException returns Offline",
                        account = sampleAccount,
                        failNextDefault = true,
                        dropConnectivityMidFetch = true,
                        expectedResult = JournalExportResult.Offline,
                    ),
                    ExportGuardCase(
                        name = "online TimeoutCancellationException returns Failure",
                        account = sampleAccount,
                        triggerTimeout = true,
                        expectedResult = JournalExportResult.Failure,
                    ),
                    ExportGuardCase(
                        name = "mid-fetch connectivity drop before TimeoutCancellationException returns Offline",
                        account = sampleAccount,
                        dropConnectivityMidFetch = true,
                        triggerTimeout = true,
                        expectedResult = JournalExportResult.Offline,
                    ),
                    ExportGuardCase(
                        name = "plain CancellationException is rethrown",
                        account = sampleAccount,
                        failNextError = CancellationException("caller cancelled"),
                        expectCancellation = true,
                    ),
                )

            cases.forEach { case ->
                val baseRepo = FakeTaskRepository(YearMonth.of(2026, 12))
                if (case.failNextDefault) {
                    baseRepo.failNext(FakeTaskRepository.Op.JOURNAL_EXPORT)
                } else if (case.failNextError != null) {
                    baseRepo.failNext(FakeTaskRepository.Op.JOURNAL_EXPORT, case.failNextError)
                }
                val connectivity = FakeConnectivityRepository(initialOffline = case.initialOffline)
                var fetchCalls = 0
                val repo =
                    object : TaskRepository by baseRepo {
                        override suspend fun fetchJournalExportData(): JournalExportData {
                            fetchCalls++
                            if (case.dropConnectivityMidFetch) {
                                connectivity.setOffline(true)
                            }
                            if (case.triggerTimeout) {
                                withTimeout(1L) {
                                    delay(10_000L)
                                }
                            }
                            return baseRepo.fetchJournalExportData()
                        }
                    }
                val useCase = createUseCase(repo = repo, account = case.account, connectivity = connectivity)

                if (case.expectCancellation) {
                    assertThrows(case.name, CancellationException::class.java) {
                        runBlocking { useCase() }
                    }
                } else {
                    assertEquals(case.name, case.expectedResult, useCase())
                }
                assertEquals(case.name, case.expectedFetchCalls, fetchCalls)
            }
        }
}

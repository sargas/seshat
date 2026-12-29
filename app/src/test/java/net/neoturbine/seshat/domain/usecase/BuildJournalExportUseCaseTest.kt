package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.StandardTestDispatcher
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

    @Test
    fun `returns Offline immediately without calling repository when offline`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var fetchCalled = false
            val baseRepo = FakeTaskRepository(YearMonth.of(2026, 12))
            val repo =
                object : TaskRepository by baseRepo {
                    override suspend fun fetchJournalExportData(): JournalExportData {
                        fetchCalled = true
                        return baseRepo.fetchJournalExportData()
                    }
                }
            val useCase =
                BuildJournalExportUseCase(
                    taskRepository = repo,
                    authSessionRepository = FakeAuthSessionRepository(sampleAccount),
                    connectivityRepository = FakeConnectivityRepository(initialOffline = true),
                    clockProvider = clock,
                    serializer = JournalExportSerializer { "{}" },
                    encodeDispatcher = dispatcher,
                )

            val result = useCase()

            assertEquals(JournalExportResult.Offline, result)
            assertEquals(false, fetchCalled)
        }

    @Test
    fun `returns Failure when no account is signed in`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val useCase =
                BuildJournalExportUseCase(
                    taskRepository = FakeTaskRepository(YearMonth.of(2026, 12)),
                    authSessionRepository = FakeAuthSessionRepository(null),
                    connectivityRepository = FakeConnectivityRepository(initialOffline = false),
                    clockProvider = clock,
                    serializer = JournalExportSerializer { "{}" },
                    encodeDispatcher = dispatcher,
                )

            assertEquals(JournalExportResult.Failure, useCase())
        }

    @Test
    fun `sorts tasks chronologically across months and statuses and produces dated filename`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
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
                BuildJournalExportUseCase(
                    taskRepository = repo,
                    authSessionRepository = FakeAuthSessionRepository(sampleAccount),
                    connectivityRepository = FakeConnectivityRepository(initialOffline = false),
                    clockProvider = clock,
                    serializer =
                        JournalExportSerializer { snapshot ->
                            capturedSnapshot = snapshot
                            "{\"ok\":true}"
                        },
                    encodeDispatcher = dispatcher,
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
            val dispatcher = StandardTestDispatcher(testScheduler)
            val repo = FakeTaskRepository(YearMonth.of(2026, 12)).apply { journalMetaExists = false }
            var capturedSnapshot: JournalExportSnapshot? = null
            val useCase =
                BuildJournalExportUseCase(
                    taskRepository = repo,
                    authSessionRepository = FakeAuthSessionRepository(sampleAccount),
                    connectivityRepository = FakeConnectivityRepository(initialOffline = false),
                    clockProvider = clock,
                    serializer =
                        JournalExportSerializer { snapshot ->
                            capturedSnapshot = snapshot
                            "{\"empty\":true}"
                        },
                    encodeDispatcher = dispatcher,
                )

            val result = useCase()

            assertTrue(result is JournalExportResult.Success)
            assertNull(capturedSnapshot?.journalMeta)
            assertTrue(capturedSnapshot?.archivedMonths?.isEmpty() == true)
            assertTrue(capturedSnapshot?.tasks?.isEmpty() == true)
        }

    @Test
    fun `maps repository failure to Failure or Offline and rethrows plain CancellationException`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val connectivity = FakeConnectivityRepository(initialOffline = false)
            val repo =
                FakeTaskRepository(YearMonth.of(2026, 12)).apply {
                    failNext(FakeTaskRepository.Op.JOURNAL_EXPORT)
                }
            val useCase =
                BuildJournalExportUseCase(
                    taskRepository = repo,
                    authSessionRepository = FakeAuthSessionRepository(sampleAccount),
                    connectivityRepository = connectivity,
                    clockProvider = clock,
                    serializer = JournalExportSerializer { "{}" },
                    encodeDispatcher = dispatcher,
                )

            assertEquals(JournalExportResult.Failure, useCase())

            val timeoutRepo =
                object : TaskRepository by FakeTaskRepository(YearMonth.of(2026, 12)) {
                    override suspend fun fetchJournalExportData(): JournalExportData =
                        withTimeout(1L) {
                            kotlinx.coroutines.delay(10_000L)
                            JournalExportData(null, emptyList())
                        }
                }
            val timeoutUseCase =
                BuildJournalExportUseCase(
                    taskRepository = timeoutRepo,
                    authSessionRepository = FakeAuthSessionRepository(sampleAccount),
                    connectivityRepository = connectivity,
                    clockProvider = clock,
                    serializer = JournalExportSerializer { "{}" },
                    encodeDispatcher = dispatcher,
                )
            assertEquals(JournalExportResult.Failure, timeoutUseCase())

            val cancelledRepo =
                object : TaskRepository by FakeTaskRepository(YearMonth.of(2026, 12)) {
                    override suspend fun fetchJournalExportData(): JournalExportData =
                        throw CancellationException("caller cancelled")
                }
            val cancelUseCase =
                BuildJournalExportUseCase(
                    taskRepository = cancelledRepo,
                    authSessionRepository = FakeAuthSessionRepository(sampleAccount),
                    connectivityRepository = connectivity,
                    clockProvider = clock,
                    serializer = JournalExportSerializer { "{}" },
                    encodeDispatcher = dispatcher,
                )
            assertThrows(CancellationException::class.java) {
                kotlinx.coroutines.runBlocking { cancelUseCase() }
            }
        }
}

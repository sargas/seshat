package net.neoturbine.seshat.widget

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionSnapshot
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ReflectionWidgetCoordinatorTest {
    private val november = YearMonth.of(2026, 11)
    private val alice = UserAccount(uid = "alice_uid_123", displayName = "Alice", email = "alice@example.com")
    private val bob = UserAccount(uid = "bob_uid_456", displayName = "Bob", email = "bob@example.com")

    @Test
    fun `onWidgetUpdated schedules signed-in work, skips signed-out work, and ignores empty ids`() {
        val authRepo = FakeAuthSessionRepository(alice)
        val surface = FakeWidgetSurface(installed = true)
        val scheduler = FakeWorkScheduler()
        val coordinator = createCoordinator(authSessionRepository = authRepo, surface = surface, scheduler = scheduler)

        // Empty ids are a no-op
        coordinator.onWidgetUpdated(intArrayOf())
        assertTrue(surface.idRenders.isEmpty())
        assertTrue(scheduler.events.isEmpty())

        // Prior foreground status is NOT cached as stale state for newly added widgets
        coordinator.observerForUser(alice.uid).onReflectionStatusChanged(ReflectionStatus.DAILY_PENDING)
        surface.renders.clear()
        scheduler.events.clear()

        coordinator.onWidgetUpdated(intArrayOf(10, 11))
        assertEquals(listOf(listOf(10, 11) to ReflectionWidgetState.UNAVAILABLE), surface.idRenders)
        assertEquals(listOf("periodic", "immediate"), scheduler.events)

        // Signed out renders SIGNED_OUT and schedules zero WorkManager work
        authRepo.setAccount(null)
        scheduler.events.clear()
        coordinator.onWidgetUpdated(intArrayOf(12))
        assertEquals(listOf(12) to ReflectionWidgetState.SIGNED_OUT, surface.idRenders.last())
        assertTrue(scheduler.events.isEmpty())

        // Removing all widgets cancels all scheduled work
        coordinator.onAllWidgetsRemoved()
        assertEquals(listOf("cancelAll"), scheduler.events)
    }

    @Test
    fun `onAuthTransition skips WorkManager completely when no widgets are installed`() {
        val authRepo = FakeAuthSessionRepository(alice)
        val surface = FakeWidgetSurface(installed = false)
        val scheduler = FakeWorkScheduler()
        val coordinator = createCoordinator(authSessionRepository = authRepo, surface = surface, scheduler = scheduler)

        authRepo.setAccount(null)
        coordinator.onAuthTransition(null)
        assertTrue(surface.renders.isEmpty())
        assertTrue(scheduler.events.isEmpty())

        authRepo.setAccount(bob)
        coordinator.onAuthTransition(bob.uid)
        assertTrue(surface.renders.isEmpty())
        assertTrue(scheduler.events.isEmpty())
    }

    @Test
    fun `refreshNow cancels work and skips repository reads when no widgets are installed`() =
        runTest {
            val surface = FakeWidgetSurface(installed = false)
            val scheduler = FakeWorkScheduler()
            var repoRequested = false
            val coordinator =
                createCoordinator(
                    account = alice,
                    surface = surface,
                    scheduler = scheduler,
                    taskRepositoryForUser = {
                        repoRequested = true
                        FakeTaskRepository(november)
                    },
                )

            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(listOf("cancelAll"), scheduler.events)
            assertTrue(surface.renders.isEmpty())
            assertFalse(repoRequested)
        }

    @Test
    fun `refreshNow renders signed out and cancels all work when no account is active`() =
        runTest {
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val coordinator = createCoordinator(account = null, surface = surface, scheduler = scheduler)

            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.SIGNED_OUT), surface.renders)
            assertEquals(listOf("cancelAll"), scheduler.events)
        }

    @Test
    fun `refreshNow when offline renders UNAVAILABLE and retries, or returns SUCCESS if superseded`() =
        runTest {
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val coordinator =
                createCoordinator(account = alice, isOffline = true, surface = surface, scheduler = scheduler)

            assertEquals(WidgetRefreshOutcome.RETRY, coordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), surface.renders)
            assertTrue(scheduler.events.isEmpty())

            // When sign-out supersedes an offline refresh mid-flight, SIGNED_OUT is preserved and outcome is SUCCESS
            val authRepo = FakeAuthSessionRepository(alice)
            val supersededSurface = FakeWidgetSurface(installed = true)
            val supersededScheduler = FakeWorkScheduler()
            lateinit var supersededCoordinator: ReflectionWidgetCoordinator
            val racingConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(true)

                    override fun isCurrentlyOffline(): Boolean {
                        authRepo.setAccount(null)
                        supersededCoordinator.onAuthTransition(null)
                        return true
                    }
                }
            supersededCoordinator =
                createCoordinator(
                    authSessionRepository = authRepo,
                    connectivityRepository = racingConnectivity,
                    surface = supersededSurface,
                    scheduler = supersededScheduler,
                )

            assertEquals(WidgetRefreshOutcome.SUCCESS, supersededCoordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.SIGNED_OUT), supersededSurface.renders)
            assertEquals(listOf("cancelAll"), supersededScheduler.events)
        }

    @Test
    fun `refreshNow renders unavailable and reports diagnostics on repository failure or snapshot timeout`() =
        runTest {
            val recordedErrors = mutableListOf<Pair<String, Map<String, String>>>()
            val reporter = DiagnosticReporter { category, _, _, attributes -> recordedErrors += category to attributes }
            val failingRepo =
                FakeTaskRepository(november).apply {
                    failNext(FakeTaskRepository.Op.SERVER_REFLECTION_SNAPSHOT)
                }
            val surface = FakeWidgetSurface(installed = true)
            val failingCoordinator =
                createCoordinator(
                    account = alice,
                    surface = surface,
                    taskRepositoryForUser = { failingRepo },
                    diagnosticReporter = reporter,
                )
            assertEquals(WidgetRefreshOutcome.RETRY, failingCoordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), surface.renders)
            assertEquals(1, recordedErrors.size)
            assertEquals("widget_refresh", recordedErrors.single().first)
            assertEquals(mapOf("is_timeout" to "false"), recordedErrors.single().second)

            val hangingRepo =
                object : TaskRepository by FakeTaskRepository(november) {
                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
                        CompletableDeferred<Unit>().await()
                        error("unreachable")
                    }
                }
            val timeoutSurface = FakeWidgetSurface(installed = true)
            val timeoutCoordinator =
                createCoordinator(
                    account = alice,
                    surface = timeoutSurface,
                    taskRepositoryForUser = { hangingRepo },
                    snapshotTimeoutMillis = 500L,
                    diagnosticReporter = reporter,
                )
            var outcome: WidgetRefreshOutcome? = null
            val job = launch { outcome = timeoutCoordinator.refreshNow() }
            advanceTimeBy(600L)
            advanceUntilIdle()
            job.join()

            assertEquals(WidgetRefreshOutcome.RETRY, outcome)
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), timeoutSurface.renders)
            assertEquals(2, recordedErrors.size)
            assertEquals("widget_refresh", recordedErrors.last().first)
            assertEquals(mapOf("is_timeout" to "true"), recordedErrors.last().second)
        }

    @Test
    fun `refreshNow reads server reflection snapshot instead of cached observation flows`() =
        runTest {
            val staleCachedRepo =
                object : TaskRepository by FakeTaskRepository(initialMonth = november) {
                    override fun observeJournalMeta(): Flow<JournalMeta> =
                        flow { error("refreshNow must not read cache-first observation flows") }

                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot =
                        dailyPendingSnapshot(
                            testTask(
                                id = "server-yesterday",
                                title = "Fresh task from another device",
                                loggedDate = LocalDate.of(2026, 11, 26),
                            ),
                        )
                }
            val surface = FakeWidgetSurface(installed = true)
            val coordinator =
                createCoordinator(account = alice, surface = surface, taskRepositoryForUser = { staleCachedRepo })

            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)
        }

    @Test
    fun `refreshNow evaluates clear, daily, monthly rollover, and late-synced monthly states`() =
        runTest {
            val surface = FakeWidgetSurface(installed = true)
            val clock = FakeClockProvider(today = LocalDate.of(2026, 11, 27))
            val repo = FakeTaskRepository(initialMonth = november)
            val coordinator =
                createCoordinator(account = alice, clock = clock, surface = surface, taskRepositoryForUser = { repo })

            // Empty journal -> CLEAR
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(ReflectionWidgetState.CLEAR, surface.renders.last())

            // Prior-day task -> DAILY_PENDING
            repo.createTask(
                testTask(
                    id = "nov-yesterday",
                    title = "Private task text never shown on widget",
                    loggedDate = LocalDate.of(2026, 11, 26),
                ),
            )
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(ReflectionWidgetState.DAILY_PENDING, surface.renders.last())

            // Late-synced prior-month open task -> MONTHLY_PENDING (takes precedence)
            repo.createTask(
                testTask(
                    id = "oct-late",
                    title = "Late synced October task",
                    loggedDate = LocalDate.of(2026, 10, 29),
                    createdAt = Instant.ofEpochMilli(200L),
                ),
            )
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(ReflectionWidgetState.MONTHLY_PENDING, surface.renders.last())
        }

    @Test
    fun `sign-out during in-flight refresh clears to SIGNED_OUT, cancels all work, and drops stale result`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val authRepo = FakeAuthSessionRepository(alice)
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val delayedRepo =
                delayedSnapshotRepo(gate, dailyPendingSnapshot(testTask(id = "nov-1", title = "Alice task")))
            val coordinator =
                createCoordinator(
                    authSessionRepository = authRepo,
                    surface = surface,
                    scheduler = scheduler,
                    taskRepositoryForUser = { delayedRepo },
                )

            val refreshJob = launch { coordinator.refreshNow() }
            runCurrent()

            // Sign out while snapshot is still in flight
            authRepo.setAccount(null)
            coordinator.onAuthTransition(null)

            assertEquals(listOf(ReflectionWidgetState.SIGNED_OUT), surface.renders)
            assertEquals(listOf("cancelAll"), scheduler.events)

            // In-flight snapshot completes after sign-out -> must NOT overwrite SIGNED_OUT
            gate.complete(Unit)
            advanceUntilIdle()
            refreshJob.join()

            assertEquals(listOf(ReflectionWidgetState.SIGNED_OUT), surface.renders)
        }

    @Test
    fun `account switch clears prior user status immediately, reschedules work, and drops stale in-flight result`() =
        runTest {
            val aliceGate = CompletableDeferred<Unit>()
            val authRepo = FakeAuthSessionRepository(alice)
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val aliceRepo =
                delayedSnapshotRepo(aliceGate, dailyPendingSnapshot(testTask(id = "alice-task", title = "Alice task")))
            val bobRepo = FakeTaskRepository(initialMonth = november)
            val coordinator =
                createCoordinator(
                    authSessionRepository = authRepo,
                    surface = surface,
                    scheduler = scheduler,
                    taskRepositoryForUser = { uid -> if (uid == alice.uid) aliceRepo else bobRepo },
                )

            val aliceRefresh = launch { coordinator.refreshNow() }
            runCurrent()

            // Switch directly to Bob while Alice's read is in flight
            authRepo.setAccount(bob)
            coordinator.onAuthTransition(bob.uid)

            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), surface.renders)
            assertEquals(listOf("periodic", "immediate"), scheduler.events)

            // Bob's refresh succeeds with CLEAR
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE, ReflectionWidgetState.CLEAR), surface.renders)

            // Alice's stale DAILY_PENDING finishes late -> must be dropped
            aliceGate.complete(Unit)
            advanceUntilIdle()
            aliceRefresh.join()

            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE, ReflectionWidgetState.CLEAR), surface.renders)
        }

    @Test
    fun `foreground observer renders only for matching signed-in user when widgets exist`() {
        val authRepo = FakeAuthSessionRepository(alice)
        val surface = FakeWidgetSurface(installed = true)
        val scheduler = FakeWorkScheduler()
        val coordinator = createCoordinator(authSessionRepository = authRepo, surface = surface, scheduler = scheduler)
        val aliceObserver = coordinator.observerForUser(alice.uid)

        aliceObserver.onReflectionStatusChanged(ReflectionStatus.DAILY_PENDING)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)
        assertEquals(listOf("cancelImmediate"), scheduler.events)
        assertFalse("Foreground updates must not enqueue redundant WorkManager reads", "immediate" in scheduler.events)
        assertFalse("Foreground updates must not enqueue redundant WorkManager reads", "periodic" in scheduler.events)

        // Stale observer from Alice after switching to Bob is ignored
        authRepo.setAccount(bob)
        aliceObserver.onReflectionStatusChanged(ReflectionStatus.MONTHLY_PENDING)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)

        // When no widgets are installed, observer is a no-op with zero WorkManager calls
        scheduler.events.clear()
        surface.installed = false
        coordinator.observerForUser(bob.uid).onReflectionStatusChanged(ReflectionStatus.CLEAR)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)
        assertTrue(scheduler.events.isEmpty())
    }

    @Test
    fun `in-flight background refresh does not overwrite newer foreground status`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val delayedRepo =
                delayedSnapshotRepo(
                    gate,
                    dailyPendingSnapshot(testTask(id = "nov-1", title = "Stale task before foreground completion")),
                )
            val coordinator =
                createCoordinator(
                    account = alice,
                    surface = surface,
                    scheduler = scheduler,
                    taskRepositoryForUser = { delayedRepo },
                )

            val refreshJob = launch { coordinator.refreshNow() }
            runCurrent()

            // Foreground reflection completes while the older background refresh is still in flight
            coordinator.observerForUser(alice.uid).onReflectionStatusChanged(ReflectionStatus.CLEAR)
            assertEquals(listOf(ReflectionWidgetState.CLEAR), surface.renders)
            assertEquals(listOf("cancelImmediate"), scheduler.events)

            // Older background refresh returns DAILY_PENDING -> must NOT overwrite CLEAR
            gate.complete(Unit)
            advanceUntilIdle()
            refreshJob.join()

            assertEquals(listOf(ReflectionWidgetState.CLEAR), surface.renders)
        }

    @Test
    fun `older in-flight refresh does not overwrite newer concurrent refresh`() =
        runTest {
            val slowGate = CompletableDeferred<Unit>()
            val surface = FakeWidgetSurface(installed = true)
            var callCount = 0
            val repo =
                object : TaskRepository by FakeTaskRepository(initialMonth = november) {
                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot =
                        if (++callCount == 1) {
                            slowGate.await()
                            dailyPendingSnapshot(testTask(id = "stale-task", title = "Older refresh task"))
                        } else {
                            ReflectionSnapshot(JournalMeta(november), emptyList(), emptyList())
                        }
                }
            val coordinator = createCoordinator(account = alice, surface = surface, taskRepositoryForUser = { repo })

            val olderRefresh = launch { coordinator.refreshNow() }
            runCurrent()

            // Newer refresh starts and finishes with CLEAR while the older refresh is still in flight
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.CLEAR), surface.renders)

            // Older refresh finishes late with DAILY_PENDING -> must be dropped
            slowGate.complete(Unit)
            advanceUntilIdle()
            olderRefresh.join()

            assertEquals(listOf(ReflectionWidgetState.CLEAR), surface.renders)
        }

    private fun dailyPendingSnapshot(task: Task) =
        ReflectionSnapshot(
            meta = JournalMeta(activeYearMonth = november),
            activeTasks = listOf(task),
            priorOpenTasks = emptyList(),
        )

    private fun delayedSnapshotRepo(
        gate: CompletableDeferred<Unit>,
        snapshot: ReflectionSnapshot,
    ): TaskRepository =
        object : TaskRepository by FakeTaskRepository(initialMonth = november) {
            override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
                gate.await()
                return snapshot
            }
        }

    private fun createCoordinator(
        account: UserAccount? = alice,
        authSessionRepository: FakeAuthSessionRepository = FakeAuthSessionRepository(account),
        isOffline: Boolean = false,
        connectivityRepository: ConnectivityRepository = FakeConnectivityRepository(isOffline),
        clock: FakeClockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 27)),
        surface: ReflectionWidgetSurface = FakeWidgetSurface(installed = true),
        scheduler: ReflectionWidgetWorkScheduler = FakeWorkScheduler(),
        taskRepositoryForUser: (String) -> TaskRepository = { FakeTaskRepository(november) },
        snapshotTimeoutMillis: Long = ReflectionWidgetCoordinator.DEFAULT_SNAPSHOT_TIMEOUT_MILLIS,
        diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
    ): ReflectionWidgetCoordinator =
        ReflectionWidgetCoordinator(
            authSessionRepository = authSessionRepository,
            connectivityRepository = connectivityRepository,
            clockProvider = clock,
            evaluateReflectionStatusUseCase = EvaluateReflectionStatusUseCase(),
            taskRepositoryForUser = taskRepositoryForUser,
            surface = surface,
            scheduler = scheduler,
            snapshotTimeoutMillis = snapshotTimeoutMillis,
            diagnosticReporter = diagnosticReporter,
        )

    private class FakeWidgetSurface(
        var installed: Boolean,
    ) : ReflectionWidgetSurface {
        val renders = mutableListOf<ReflectionWidgetState>()
        val idRenders = mutableListOf<Pair<List<Int>, ReflectionWidgetState>>()

        override fun hasInstalledWidgets(): Boolean = installed

        override fun renderIfInstalled(state: ReflectionWidgetState): Boolean {
            if (!installed) return false
            renders += state
            return true
        }

        override fun renderForIds(
            appWidgetIds: IntArray,
            state: ReflectionWidgetState,
        ) {
            idRenders += appWidgetIds.toList() to state
        }
    }

    private class FakeWorkScheduler : ReflectionWidgetWorkScheduler {
        val events = mutableListOf<String>()

        override fun schedulePeriodicRefresh() {
            events += "periodic"
        }

        override fun enqueueImmediateRefresh() {
            events += "immediate"
        }

        override fun cancelImmediateRefresh() {
            events += "cancelImmediate"
        }

        override fun cancelAllWork() {
            events += "cancelAll"
        }
    }
}

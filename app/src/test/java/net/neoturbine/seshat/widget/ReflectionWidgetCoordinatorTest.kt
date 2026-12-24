package net.neoturbine.seshat.widget

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionSnapshot
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread

@OptIn(ExperimentalCoroutinesApi::class)
class ReflectionWidgetCoordinatorTest {
    private val november = YearMonth.of(2026, 11)
    private val october = YearMonth.of(2026, 10)
    private val alice = UserAccount(uid = "alice_uid_123", displayName = "Alice", email = "alice@example.com")
    private val bob = UserAccount(uid = "bob_uid_456", displayName = "Bob", email = "bob@example.com")

    @Test
    fun `lifecycle callbacks schedule work only while widgets exist and cancel on removal`() {
        val surface = FakeWidgetSurface(installed = true)
        val scheduler = FakeWorkScheduler()
        val coordinator = createCoordinator(account = alice, surface = surface, scheduler = scheduler)

        coordinator.onWidgetEnabled()
        assertEquals(listOf("periodic", "immediate"), scheduler.events)

        coordinator.onWidgetUpdated(intArrayOf(10, 11))
        assertEquals(listOf(listOf(10, 11) to ReflectionWidgetState.UNAVAILABLE), surface.idRenders)
        assertEquals(listOf("periodic", "immediate", "periodic", "immediate"), scheduler.events)

        coordinator.onAllWidgetsRemoved()
        assertEquals(listOf("periodic", "immediate", "periodic", "immediate", "cancelAll"), scheduler.events)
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

            val outcome = coordinator.refreshNow()

            assertEquals(WidgetRefreshOutcome.SUCCESS, outcome)
            assertEquals(listOf("cancelAll"), scheduler.events)
            assertTrue(surface.renders.isEmpty())
            assertEquals(false, repoRequested)
        }

    @Test
    fun `refreshNow renders signed out state when no account is active`() =
        runTest {
            val surface = FakeWidgetSurface(installed = true)
            val coordinator = createCoordinator(account = null, surface = surface)

            val outcome = coordinator.refreshNow()

            assertEquals(WidgetRefreshOutcome.SUCCESS, outcome)
            assertEquals(listOf(ReflectionWidgetState.SIGNED_OUT), surface.renders)
        }

    @Test
    fun `refreshNow when offline retries immediate refreshes and enqueues reconnect only for periodic refreshes`() =
        runTest {
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val coordinator =
                createCoordinator(
                    account = alice,
                    isOffline = true,
                    surface = surface,
                    scheduler = scheduler,
                )

            val immediateOutcome = coordinator.refreshNow(enqueueReconnectOnOffline = false)
            assertEquals(WidgetRefreshOutcome.RETRY, immediateOutcome)
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), surface.renders)
            assertTrue(scheduler.events.isEmpty())

            val periodicOutcome = coordinator.refreshNow(enqueueReconnectOnOffline = true)
            assertEquals(WidgetRefreshOutcome.SUCCESS, periodicOutcome)
            assertEquals(
                listOf(ReflectionWidgetState.UNAVAILABLE, ReflectionWidgetState.UNAVAILABLE),
                surface.renders,
            )
            assertEquals(listOf("immediate"), scheduler.events)
        }

    @Test
    fun `refreshNow renders unavailable and reports diagnostics on repository failure or snapshot timeout`() =
        runTest {
            val recordedErrors = mutableListOf<Pair<String, Map<String, String>>>()
            val reporter =
                DiagnosticReporter { category, _, _, attributes ->
                    recordedErrors += category to attributes
                }
            val failingRepo =
                FakeTaskRepository(november).apply {
                    failNextServerReflectionSnapshot = true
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
            assertEquals("false", recordedErrors.single().second["is_timeout"])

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
            assertEquals("true", recordedErrors.last().second["is_timeout"])
        }

    @Test
    fun `refreshNow reads server reflection snapshot instead of cached observation flows`() =
        runTest {
            val staleCachedRepo =
                object : TaskRepository by FakeTaskRepository(initialMonth = november) {
                    override fun observeJournalMeta(): Flow<JournalMeta> =
                        flow { error("refreshNow must not read cache-first observation flows") }

                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot =
                        ReflectionSnapshot(
                            meta = JournalMeta(activeYearMonth = november),
                            activeTasks =
                                listOf(
                                    Task(
                                        id = "server-yesterday",
                                        title = "Fresh task from another device",
                                        status = TaskStatus.OPEN,
                                        loggedDate = LocalDate.of(2026, 11, 26),
                                        activeMonth = november,
                                        createdAt = Instant.ofEpochMilli(100L),
                                    ),
                                ),
                            priorOpenTasks = emptyList(),
                        )
                }
            val surface = FakeWidgetSurface(installed = true)
            val coordinator =
                createCoordinator(
                    account = alice,
                    surface = surface,
                    taskRepositoryForUser = { staleCachedRepo },
                )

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
                createCoordinator(
                    account = alice,
                    clock = clock,
                    surface = surface,
                    taskRepositoryForUser = { repo },
                )

            // Empty journal -> CLEAR
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(ReflectionWidgetState.CLEAR, surface.renders.last())

            // Prior-day task -> DAILY_PENDING
            repo.createTask(
                Task(
                    id = "nov-yesterday",
                    title = "Private task text never shown on widget",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 26),
                    activeMonth = november,
                    createdAt = Instant.ofEpochMilli(100L),
                ),
            )
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(ReflectionWidgetState.DAILY_PENDING, surface.renders.last())

            // Late-synced prior-month open task -> MONTHLY_PENDING (takes precedence)
            repo.createTask(
                Task(
                    id = "oct-late",
                    title = "Late synced October task",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 10, 29),
                    activeMonth = october,
                    createdAt = Instant.ofEpochMilli(200L),
                ),
            )
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(ReflectionWidgetState.MONTHLY_PENDING, surface.renders.last())
        }

    @Test
    fun `sign-out during in-flight refresh clears immediately and drops stale result`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val delayedRepo =
                object : TaskRepository by FakeTaskRepository(initialMonth = november) {
                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
                        gate.await()
                        return ReflectionSnapshot(
                            meta = JournalMeta(activeYearMonth = november),
                            activeTasks =
                                listOf(
                                    Task(
                                        id = "nov-1",
                                        title = "Alice task",
                                        status = TaskStatus.OPEN,
                                        loggedDate = LocalDate.of(2026, 11, 20),
                                        activeMonth = november,
                                        createdAt = Instant.ofEpochMilli(100L),
                                    ),
                                ),
                            priorOpenTasks = emptyList(),
                        )
                    }
                }
            val coordinator =
                createCoordinator(
                    accountFlow = authFlow,
                    surface = surface,
                    scheduler = scheduler,
                    taskRepositoryForUser = { delayedRepo },
                )

            val refreshJob = launch { coordinator.refreshNow() }
            runCurrent()

            // Sign out while snapshot is still in flight
            authFlow.value = null
            coordinator.onAuthTransition(null)

            assertEquals(listOf(ReflectionWidgetState.SIGNED_OUT), surface.renders)
            assertEquals(listOf("cancelImmediate"), scheduler.events)

            // In-flight snapshot completes after sign-out -> must NOT overwrite SIGNED_OUT
            gate.complete(Unit)
            advanceUntilIdle()
            refreshJob.join()

            assertEquals(listOf(ReflectionWidgetState.SIGNED_OUT), surface.renders)
        }

    @Test
    fun `account switch clears prior user status immediately and drops stale in-flight result`() =
        runTest {
            val aliceGate = CompletableDeferred<Unit>()
            val authFlow = MutableStateFlow<UserAccount?>(alice)
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val aliceRepo =
                object : TaskRepository by FakeTaskRepository(initialMonth = november) {
                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
                        aliceGate.await()
                        return ReflectionSnapshot(
                            meta = JournalMeta(activeYearMonth = november),
                            activeTasks =
                                listOf(
                                    Task(
                                        id = "alice-task",
                                        title = "Alice task",
                                        status = TaskStatus.OPEN,
                                        loggedDate = LocalDate.of(2026, 11, 20),
                                        activeMonth = november,
                                        createdAt = Instant.ofEpochMilli(100L),
                                    ),
                                ),
                            priorOpenTasks = emptyList(),
                        )
                    }
                }
            val bobRepo = FakeTaskRepository(initialMonth = november)
            val coordinator =
                createCoordinator(
                    accountFlow = authFlow,
                    surface = surface,
                    scheduler = scheduler,
                    taskRepositoryForUser = { uid ->
                        if (uid == alice.uid) aliceRepo else bobRepo
                    },
                )

            val aliceRefresh = launch { coordinator.refreshNow() }
            runCurrent()

            // Switch directly to Bob while Alice's read is in flight
            authFlow.value = bob
            coordinator.onAuthTransition(bob.uid)

            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), surface.renders)
            assertEquals(listOf("cancelImmediate", "periodic", "immediate"), scheduler.events)

            // Bob's refresh succeeds with CLEAR
            assertEquals(WidgetRefreshOutcome.SUCCESS, coordinator.refreshNow())
            assertEquals(
                listOf(ReflectionWidgetState.UNAVAILABLE, ReflectionWidgetState.CLEAR),
                surface.renders,
            )

            // Alice's stale DAILY_PENDING finishes late -> must be dropped
            aliceGate.complete(Unit)
            advanceUntilIdle()
            aliceRefresh.join()

            assertEquals(
                listOf(ReflectionWidgetState.UNAVAILABLE, ReflectionWidgetState.CLEAR),
                surface.renders,
            )
        }

    @Test
    fun `foreground observer renders only for matching signed-in user when widgets exist`() {
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val surface = FakeWidgetSurface(installed = true)
        val scheduler = FakeWorkScheduler()
        val coordinator =
            createCoordinator(
                accountFlow = authFlow,
                surface = surface,
                scheduler = scheduler,
            )
        val aliceObserver = coordinator.observerForUser(alice.uid)

        aliceObserver.onReflectionStatusChanged(ReflectionStatus.DAILY_PENDING)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)
        assertEquals(listOf("cancelImmediate"), scheduler.events)
        assertFalse("Foreground updates must not enqueue redundant WorkManager reads", "immediate" in scheduler.events)
        assertFalse("Foreground updates must not enqueue redundant WorkManager reads", "periodic" in scheduler.events)

        // Stale observer from Alice after switching to Bob is ignored
        authFlow.value = bob
        aliceObserver.onReflectionStatusChanged(ReflectionStatus.MONTHLY_PENDING)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)

        // When no widgets are installed, observer is a no-op
        surface.installed = false
        coordinator.observerForUser(bob.uid).onReflectionStatusChanged(ReflectionStatus.CLEAR)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)
    }

    @Test
    fun `in-flight background refresh does not overwrite newer foreground status`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val surface = FakeWidgetSurface(installed = true)
            val scheduler = FakeWorkScheduler()
            val delayedRepo =
                object : TaskRepository by FakeTaskRepository(initialMonth = november) {
                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
                        gate.await()
                        return ReflectionSnapshot(
                            meta = JournalMeta(activeYearMonth = november),
                            activeTasks =
                                listOf(
                                    Task(
                                        id = "nov-1",
                                        title = "Stale task before foreground completion",
                                        status = TaskStatus.OPEN,
                                        loggedDate = LocalDate.of(2026, 11, 20),
                                        activeMonth = november,
                                        createdAt = Instant.ofEpochMilli(100L),
                                    ),
                                ),
                            priorOpenTasks = emptyList(),
                        )
                    }
                }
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
                    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
                        val call = ++callCount
                        return if (call == 1) {
                            slowGate.await()
                            ReflectionSnapshot(
                                meta = JournalMeta(activeYearMonth = november),
                                activeTasks =
                                    listOf(
                                        Task(
                                            id = "stale-task",
                                            title = "Older refresh task",
                                            status = TaskStatus.OPEN,
                                            loggedDate = LocalDate.of(2026, 11, 20),
                                            activeMonth = november,
                                            createdAt = Instant.ofEpochMilli(100L),
                                        ),
                                    ),
                                priorOpenTasks = emptyList(),
                            )
                        } else {
                            ReflectionSnapshot(
                                meta = JournalMeta(activeYearMonth = november),
                                activeTasks = emptyList(),
                                priorOpenTasks = emptyList(),
                            )
                        }
                    }
                }
            val coordinator =
                createCoordinator(
                    account = alice,
                    surface = surface,
                    taskRepositoryForUser = { repo },
                )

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

    @Test
    fun `onWidgetUpdated restores same-day foreground status and ignores stale date or other user`() {
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val clock = FakeClockProvider(today = LocalDate.of(2026, 11, 27))
        val surface = FakeWidgetSurface(installed = false)
        val scheduler = FakeWorkScheduler()
        val coordinator =
            createCoordinator(
                accountFlow = authFlow,
                clock = clock,
                surface = surface,
                scheduler = scheduler,
            )

        // Foreground emits status while no widgets are installed yet
        coordinator.observerForUser(alice.uid).onReflectionStatusChanged(ReflectionStatus.DAILY_PENDING)
        assertTrue(surface.renders.isEmpty())

        // User adds widget on the same day -> renders cached DAILY_PENDING immediately
        surface.installed = true
        coordinator.onWidgetUpdated(intArrayOf(42))
        assertEquals(listOf(listOf(42) to ReflectionWidgetState.DAILY_PENDING), surface.idRenders)

        // Next calendar day -> cached status is stale, falls back to UNAVAILABLE
        clock.jumpTo(LocalDate.of(2026, 11, 28))
        coordinator.onWidgetUpdated(intArrayOf(43))
        assertEquals(listOf(43) to ReflectionWidgetState.UNAVAILABLE, surface.idRenders.last())

        // Re-cache today's status, then switch account -> never leaked to Bob
        coordinator.observerForUser(alice.uid).onReflectionStatusChanged(ReflectionStatus.MONTHLY_PENDING)
        authFlow.value = bob
        coordinator.onAuthTransition(bob.uid)
        coordinator.onWidgetUpdated(intArrayOf(44))
        assertEquals(listOf(44) to ReflectionWidgetState.UNAVAILABLE, surface.idRenders.last())
    }

    @Test
    fun `onWidgetUpdated while signed out renders signed out without enqueueing immediate refresh`() {
        val surface = FakeWidgetSurface(installed = true)
        val scheduler = FakeWorkScheduler()
        val coordinator = createCoordinator(account = null, surface = surface, scheduler = scheduler)

        coordinator.onWidgetUpdated(intArrayOf(7))

        assertEquals(listOf(listOf(7) to ReflectionWidgetState.SIGNED_OUT), surface.idRenders)
        assertEquals(listOf("periodic"), scheduler.events)
    }

    @Test
    fun `concurrent sign-out during refresh publication never ends with prior user status`() {
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val renderEntered = CountDownLatch(1)
        val allowRenderFinish = CountDownLatch(1)
        val renders = Collections.synchronizedList(mutableListOf<ReflectionWidgetState>())
        val blockingSurface =
            object : ReflectionWidgetSurface {
                override fun hasInstalledWidgets(): Boolean = true

                override fun renderIfInstalled(state: ReflectionWidgetState): Boolean {
                    renders += state
                    if (state == ReflectionWidgetState.DAILY_PENDING) {
                        renderEntered.countDown()
                        assertTrue(allowRenderFinish.await(5, TimeUnit.SECONDS))
                    }
                    return true
                }

                override fun renderForIds(
                    appWidgetIds: IntArray,
                    state: ReflectionWidgetState,
                ) {
                    renders += state
                }
            }
        val repo =
            FakeTaskRepository(
                initialMonth = november,
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Alice task",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 20),
                            activeMonth = november,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
            )
        val coordinator =
            createCoordinator(
                accountFlow = authFlow,
                surface = blockingSurface,
                taskRepositoryForUser = { repo },
            )

        runBlocking {
            val refreshJob = launch(Dispatchers.Default) { coordinator.refreshNow() }
            assertTrue(renderEntered.await(5, TimeUnit.SECONDS))

            val signOutThread =
                thread(name = "widget-signout-contention") {
                    authFlow.value = null
                    coordinator.onAuthTransition(null)
                }
            awaitThreadBlocked(signOutThread)
            allowRenderFinish.countDown()

            refreshJob.join()
            signOutThread.join(5_000)
            assertFalse(signOutThread.isAlive)
        }

        // Because stateLock serializes render + sign-out, SIGNED_OUT is guaranteed to be last.
        assertEquals(
            listOf(ReflectionWidgetState.DAILY_PENDING, ReflectionWidgetState.SIGNED_OUT),
            renders.toList(),
        )
    }

    @Test
    fun `stale worker without installed widgets cannot cancel work scheduled for newly installed widget`() {
        val cancelStarted = CountDownLatch(1)
        val allowCancelFinish = CountDownLatch(1)
        val schedulerEvents = Collections.synchronizedList(mutableListOf<String>())
        val surface = FakeWidgetSurface(installed = false)
        val blockingScheduler =
            object : ReflectionWidgetWorkScheduler {
                override fun schedulePeriodicRefresh() {
                    schedulerEvents += "periodic"
                }

                override fun enqueueImmediateRefresh() {
                    schedulerEvents += "immediate"
                }

                override fun cancelImmediateRefresh() {
                    schedulerEvents += "cancelImmediate"
                }

                override fun cancelAllWork() {
                    schedulerEvents += "cancelAll"
                    cancelStarted.countDown()
                    assertTrue(allowCancelFinish.await(5, TimeUnit.SECONDS))
                }
            }
        val coordinator =
            createCoordinator(
                account = alice,
                surface = surface,
                scheduler = blockingScheduler,
            )

        runBlocking {
            val staleWorkerJob = launch(Dispatchers.Default) { coordinator.refreshNow() }
            assertTrue(cancelStarted.await(5, TimeUnit.SECONDS))

            // User adds a widget while the stale worker is still in its no-widgets cleanup path
            val installThread =
                thread(name = "widget-install-contention") {
                    surface.installed = true
                    coordinator.onWidgetEnabled()
                }
            awaitThreadBlocked(installThread)
            allowCancelFinish.countDown()

            staleWorkerJob.join()
            installThread.join(5_000)
            assertFalse(installThread.isAlive)
        }

        // Because stateLock serializes check+cancel with onWidgetEnabled, cancelAll finishes
        // strictly BEFORE the newly installed widget schedules periodic + immediate work.
        assertEquals(listOf("cancelAll", "periodic", "immediate"), schedulerEvents.toList())
    }

    private fun awaitThreadBlocked(target: Thread) {
        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (target.state != Thread.State.BLOCKED && System.nanoTime() < deadlineNanos) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1))
        }
        assertEquals("Expected ${target.name} to contend on stateLock", Thread.State.BLOCKED, target.state)
    }

    private fun createCoordinator(
        account: UserAccount? = alice,
        accountFlow: MutableStateFlow<UserAccount?> = MutableStateFlow(account),
        isOffline: Boolean = false,
        clock: FakeClockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 27)),
        surface: ReflectionWidgetSurface = FakeWidgetSurface(installed = true),
        scheduler: ReflectionWidgetWorkScheduler = FakeWorkScheduler(),
        taskRepositoryForUser: (String) -> TaskRepository = { FakeTaskRepository(november) },
        snapshotTimeoutMillis: Long = ReflectionWidgetCoordinator.DEFAULT_SNAPSHOT_TIMEOUT_MILLIS,
        diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
    ): ReflectionWidgetCoordinator =
        ReflectionWidgetCoordinator(
            authSessionRepository =
                object : AuthSessionRepository {
                    override fun observeSignedInAccount(): Flow<UserAccount?> = accountFlow

                    override fun currentAccount(): UserAccount? = accountFlow.value
                },
            connectivityRepository =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = MutableStateFlow(isOffline)

                    override fun isCurrentlyOffline(): Boolean = isOffline
                },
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

package net.neoturbine.seshat.widget

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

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
    fun `refreshNow renders unavailable and requests retry when offline`() =
        runTest {
            val surface = FakeWidgetSurface(installed = true)
            val coordinator =
                createCoordinator(
                    account = alice,
                    isOffline = true,
                    surface = surface,
                )

            val outcome = coordinator.refreshNow()

            assertEquals(WidgetRefreshOutcome.RETRY, outcome)
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), surface.renders)
        }

    @Test
    fun `refreshNow renders unavailable on repository failure or snapshot timeout`() =
        runTest {
            val failingRepo =
                object : TaskRepository by FakeTaskRepository(november) {
                    override fun observeJournalMeta(): Flow<JournalMeta> = flow { throw IOException("Network error") }
                }
            val surface = FakeWidgetSurface(installed = true)
            val failingCoordinator =
                createCoordinator(
                    account = alice,
                    surface = surface,
                    taskRepositoryForUser = { failingRepo },
                )
            assertEquals(WidgetRefreshOutcome.RETRY, failingCoordinator.refreshNow())
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), surface.renders)

            val hangingRepo =
                object : TaskRepository by FakeTaskRepository(november) {
                    override fun observeJournalMeta(): Flow<JournalMeta> = flow { CompletableDeferred<Unit>().await() }
                }
            val timeoutSurface = FakeWidgetSurface(installed = true)
            val timeoutCoordinator =
                createCoordinator(
                    account = alice,
                    surface = timeoutSurface,
                    taskRepositoryForUser = { hangingRepo },
                    snapshotTimeoutMillis = 500L,
                )
            var outcome: WidgetRefreshOutcome? = null
            val job = launch { outcome = timeoutCoordinator.refreshNow() }
            advanceTimeBy(600L)
            advanceUntilIdle()
            job.join()

            assertEquals(WidgetRefreshOutcome.RETRY, outcome)
            assertEquals(listOf(ReflectionWidgetState.UNAVAILABLE), timeoutSurface.renders)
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
                object : TaskRepository by FakeTaskRepository(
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
                ) {
                    override fun observeJournalMeta(): Flow<JournalMeta> =
                        flow {
                            gate.await()
                            emit(JournalMeta(activeYearMonth = november))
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
                object : TaskRepository by FakeTaskRepository(
                    initialMonth = november,
                    initialTasks =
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
                ) {
                    override fun observeJournalMeta(): Flow<JournalMeta> =
                        flow {
                            aliceGate.await()
                            emit(JournalMeta(activeYearMonth = november))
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
        assertTrue("Foreground updates must not enqueue redundant WorkManager reads", scheduler.events.isEmpty())

        // Stale observer from Alice after switching to Bob is ignored
        authFlow.value = bob
        aliceObserver.onReflectionStatusChanged(ReflectionStatus.MONTHLY_PENDING)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)

        // When no widgets are installed, observer is a no-op
        surface.installed = false
        coordinator.observerForUser(bob.uid).onReflectionStatusChanged(ReflectionStatus.CLEAR)
        assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)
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
        )

    private class FakeWidgetSurface(
        var installed: Boolean,
    ) : ReflectionWidgetSurface {
        val renders = mutableListOf<ReflectionWidgetState>()
        val idRenders = mutableListOf<Pair<List<Int>, ReflectionWidgetState>>()

        override fun hasInstalledWidgets(): Boolean = installed

        override fun render(state: ReflectionWidgetState) {
            renders += state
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

package net.neoturbine.seshat.widget

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import java.time.LocalDate

/**
 * Implemented by the Android `Application` so [ReflectionStatusWidgetProvider] can obtain the
 * process-scoped [ReflectionWidgetCoordinator] without depending on the `app` package.
 */
interface ReflectionWidgetCoordinatorProvider {
    val reflectionWidgetCoordinator: ReflectionWidgetCoordinator
}

enum class WidgetRefreshOutcome {
    SUCCESS,
    RETRY,
}

/**
 * Coordinates home-screen widget lifecycle, best-effort background refreshes, foreground status
 * updates, and safe session invalidation across sign-out, account deletion, and account switches.
 */
class ReflectionWidgetCoordinator(
    private val authSessionRepository: AuthSessionRepository,
    private val connectivityRepository: ConnectivityRepository,
    private val clockProvider: ClockProvider,
    private val evaluateReflectionStatusUseCase: EvaluateReflectionStatusUseCase,
    private val taskRepositoryForUser: (String) -> TaskRepository,
    private val surface: ReflectionWidgetSurface,
    private val scheduler: ReflectionWidgetWorkScheduler,
    private val snapshotTimeoutMillis: Long = DEFAULT_SNAPSHOT_TIMEOUT_MILLIS,
) {
    /**
     * Serializes all mutable widget-coordination state and side effects that must remain
     * mutually consistent across concurrent main-thread, AppWidget broadcast-receiver, and
     * WorkManager worker threads.
     *
     * Must be held when:
     * - Reading, comparing, or incrementing [renderGeneration].
     * - Reading, updating, or clearing [lastForegroundStatus].
     * - Checking installed-widget presence (`surface.hasInstalledWidgets()`) and the signed-in
     *   account (`authSessionRepository.currentAccount()`) together with any [surface] render
     *   (`render` / `renderForIds`), preventing a concurrent or stale refresh from overwriting a
     *   newer foreground status, a newer refresh, or a `SIGNED_OUT` clear.
     * - Checking installed-widget presence together with [scheduler] mutations
     *   (`schedulePeriodicRefresh`, `enqueueImmediateRefresh`, `cancelImmediateRefresh`,
     *   `cancelAllWork`), preventing a stale worker from canceling work scheduled for a newly
     *   installed widget.
     *
     * Suspending I/O (such as [TaskRepository.fetchServerReflectionSnapshot]) must NEVER execute
     * while holding this lock.
     */
    private val stateLock = Any()

    private var renderGeneration: Long = 0L

    private data class CachedForegroundStatus(
        val userId: String,
        val status: ReflectionStatus,
        val evaluatedDate: LocalDate,
    )

    private var lastForegroundStatus: CachedForegroundStatus? = null

    fun onWidgetEnabled() {
        synchronized(stateLock) {
            scheduler.schedulePeriodicRefresh()
            if (authSessionRepository.currentAccount() != null) {
                scheduler.enqueueImmediateRefresh()
            }
        }
    }

    fun onWidgetUpdated(appWidgetIds: IntArray) {
        synchronized(stateLock) {
            val account = authSessionRepository.currentAccount()
            val cachedStatus =
                account?.let { currentAccount ->
                    lastForegroundStatus
                        ?.takeIf { it.userId == currentAccount.uid && it.evaluatedDate == clockProvider.today() }
                        ?.status
                }
            val initialState =
                when {
                    account == null -> ReflectionWidgetState.SIGNED_OUT
                    cachedStatus != null -> cachedStatus.toWidgetState()
                    else -> ReflectionWidgetState.UNAVAILABLE
                }
            surface.renderForIds(appWidgetIds, initialState)
            scheduler.schedulePeriodicRefresh()
            if (account != null) {
                scheduler.enqueueImmediateRefresh()
            }
        }
    }

    fun onAllWidgetsRemoved() {
        synchronized(stateLock) {
            renderGeneration++
            scheduler.cancelAllWork()
        }
    }

    /**
     * Immediately invalidates any in-flight refresh, clears rendered status from any prior
     * account, and enqueues a fresh refresh when a new account signs in with widgets installed.
     */
    fun onAuthTransition(newUserId: String?) {
        synchronized(stateLock) {
            renderGeneration++
            lastForegroundStatus = null
            scheduler.cancelImmediateRefresh()
            if (!surface.hasInstalledWidgets()) return

            if (newUserId == null) {
                surface.render(ReflectionWidgetState.SIGNED_OUT)
            } else {
                // Clear any prior account's rendered state immediately before refreshing.
                surface.render(ReflectionWidgetState.UNAVAILABLE)
                scheduler.schedulePeriodicRefresh()
                scheduler.enqueueImmediateRefresh()
            }
        }
    }

    /**
     * Returns a user-scoped [ReflectionStatusObserver] that renders foreground updates directly
     * without triggering redundant background Firestore reads.
     */
    fun observerForUser(userId: String): ReflectionStatusObserver =
        ReflectionStatusObserver { status ->
            publishForegroundStatus(userId = userId, status = status)
        }

    private fun publishForegroundStatus(
        userId: String,
        status: ReflectionStatus,
    ) {
        synchronized(stateLock) {
            if (authSessionRepository.currentAccount()?.uid != userId) return
            lastForegroundStatus =
                CachedForegroundStatus(
                    userId = userId,
                    status = status,
                    evaluatedDate = clockProvider.today(),
                )
            if (!surface.hasInstalledWidgets()) return
            renderGeneration++
            scheduler.cancelImmediateRefresh()
            surface.render(status.toWidgetState())
        }
    }

    suspend fun refreshNow(): WidgetRefreshOutcome {
        val (generation, account) =
            synchronized(stateLock) {
                if (!surface.hasInstalledWidgets()) {
                    scheduler.cancelAllWork()
                    return WidgetRefreshOutcome.SUCCESS
                }
                val currentAccount = authSessionRepository.currentAccount()
                if (currentAccount == null) {
                    renderGeneration++
                    lastForegroundStatus = null
                    surface.render(ReflectionWidgetState.SIGNED_OUT)
                    return WidgetRefreshOutcome.SUCCESS
                }
                renderGeneration++
                renderGeneration to currentAccount
            }

        if (connectivityRepository.isCurrentlyOffline()) {
            synchronized(stateLock) {
                if (renderGeneration == generation &&
                    authSessionRepository.currentAccount()?.uid == account.uid &&
                    surface.hasInstalledWidgets()
                ) {
                    lastForegroundStatus = null
                    surface.render(ReflectionWidgetState.UNAVAILABLE)
                    scheduler.enqueueImmediateRefresh()
                }
            }
            return WidgetRefreshOutcome.SUCCESS
        }

        val evaluatedStatus =
            runCatching {
                val taskRepository = taskRepositoryForUser(account.uid)
                withTimeout(snapshotTimeoutMillis) {
                    val snapshot = taskRepository.fetchServerReflectionSnapshot()
                    evaluateReflectionStatusUseCase(
                        today = clockProvider.today(),
                        meta = snapshot.meta,
                        activeTasks = snapshot.activeTasks,
                        priorOpenTasks = snapshot.priorOpenTasks,
                    )
                }
            }.onFailure { error ->
                if (error is CancellationException && error !is TimeoutCancellationException) {
                    throw error
                }
            }

        return evaluatedStatus.fold(
            onSuccess = { status ->
                publishIfStillCurrent(
                    expectedUserId = account.uid,
                    expectedGeneration = generation,
                    state = status.toWidgetState(),
                )
                WidgetRefreshOutcome.SUCCESS
            },
            onFailure = {
                publishIfStillCurrent(
                    expectedUserId = account.uid,
                    expectedGeneration = generation,
                    state = ReflectionWidgetState.UNAVAILABLE,
                )
                WidgetRefreshOutcome.RETRY
            },
        )
    }

    private fun publishIfStillCurrent(
        expectedUserId: String,
        expectedGeneration: Long,
        state: ReflectionWidgetState,
    ) {
        synchronized(stateLock) {
            if (renderGeneration != expectedGeneration) return
            if (authSessionRepository.currentAccount()?.uid != expectedUserId) return
            if (!surface.hasInstalledWidgets()) return
            surface.render(state)
        }
    }

    companion object {
        const val DEFAULT_SNAPSHOT_TIMEOUT_MILLIS = 15_000L
    }
}

package net.neoturbine.seshat.widget

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase

/**
 * Implemented by the Android `Application` so [ReflectionStatusWidgetProvider] and
 * [ReflectionWidgetRefreshWorker] can obtain the process-scoped [ReflectionWidgetCoordinator]
 * without depending on the `app` package.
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
    private val diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) {
    /**
     * Serializes all mutable widget-coordination state and side effects that must remain
     * mutually consistent across concurrent main-thread, AppWidget broadcast-receiver, and
     * WorkManager worker threads.
     *
     * Must be held when:
     * - Reading, comparing, or incrementing [renderGeneration].
     * - Checking installed-widget presence (`surface.hasInstalledWidgets()`) and the signed-in
     *   account (`authSessionRepository.currentAccount()`) together with any [surface] render
     *   (`renderIfInstalled` / `renderForIds`), preventing a concurrent or stale refresh from
     *   overwriting a newer foreground status, a newer refresh, or a `SIGNED_OUT` clear.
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

    fun onWidgetUpdated(appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        synchronized(stateLock) {
            val account = authSessionRepository.currentAccount()
            if (account == null) {
                surface.renderForIds(appWidgetIds, ReflectionWidgetState.SIGNED_OUT)
            } else {
                surface.renderForIds(appWidgetIds, ReflectionWidgetState.UNAVAILABLE)
                scheduler.schedulePeriodicRefresh()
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
     * account, cancels work on sign-out, and schedules work only while signed in with widgets
     * installed (skipping WorkManager completely when no widgets exist).
     */
    fun onAuthTransition(newUserId: String?) {
        synchronized(stateLock) {
            renderGeneration++
            if (newUserId == null) {
                if (surface.renderIfInstalled(ReflectionWidgetState.SIGNED_OUT)) {
                    scheduler.cancelAllWork()
                }
            } else {
                // Clear any prior account's rendered state immediately before refreshing.
                if (!surface.renderIfInstalled(ReflectionWidgetState.UNAVAILABLE)) return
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
            if (!surface.renderIfInstalled(ReflectionWidgetState.from(status))) return
            renderGeneration++
            scheduler.cancelImmediateRefresh()
        }
    }

    suspend fun refreshNow(): WidgetRefreshOutcome {
        val (generation, account) = beginRefresh() ?: return WidgetRefreshOutcome.SUCCESS

        if (connectivityRepository.isCurrentlyOffline()) {
            val rendered =
                publishIfStillCurrent(
                    expectedUserId = account.uid,
                    expectedGeneration = generation,
                    state = ReflectionWidgetState.UNAVAILABLE,
                )
            return if (rendered) WidgetRefreshOutcome.RETRY else WidgetRefreshOutcome.SUCCESS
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
                    state = ReflectionWidgetState.from(status),
                )
                WidgetRefreshOutcome.SUCCESS
            },
            onFailure = { error ->
                diagnosticReporter.recordNonFatal(
                    category = DIAGNOSTIC_CATEGORY_WIDGET_REFRESH,
                    message = "Widget reflection snapshot refresh failed (${error::class.java.simpleName})",
                    error = error,
                    attributes =
                        mapOf(
                            "is_timeout" to (error is TimeoutCancellationException).toString(),
                        ),
                )
                publishIfStillCurrent(
                    expectedUserId = account.uid,
                    expectedGeneration = generation,
                    state = ReflectionWidgetState.UNAVAILABLE,
                )
                WidgetRefreshOutcome.RETRY
            },
        )
    }

    private fun beginRefresh() =
        synchronized(stateLock) {
            val currentAccount = authSessionRepository.currentAccount()
            when {
                currentAccount == null -> {
                    renderGeneration++
                    surface.renderIfInstalled(ReflectionWidgetState.SIGNED_OUT)
                    scheduler.cancelAllWork()
                    null
                }

                !surface.hasInstalledWidgets() -> {
                    scheduler.cancelAllWork()
                    null
                }

                else -> {
                    renderGeneration++
                    renderGeneration to currentAccount
                }
            }
        }

    private fun publishIfStillCurrent(
        expectedUserId: String,
        expectedGeneration: Long,
        state: ReflectionWidgetState,
    ): Boolean =
        synchronized(stateLock) {
            if (renderGeneration != expectedGeneration) return false
            if (authSessionRepository.currentAccount()?.uid != expectedUserId) return false
            surface.renderIfInstalled(state)
        }

    companion object {
        const val DEFAULT_SNAPSHOT_TIMEOUT_MILLIS = 15_000L
        private const val DIAGNOSTIC_CATEGORY_WIDGET_REFRESH = "widget_refresh"
    }
}

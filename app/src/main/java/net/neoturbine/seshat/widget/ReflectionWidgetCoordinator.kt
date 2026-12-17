package net.neoturbine.seshat.widget

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import java.util.concurrent.atomic.AtomicLong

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
    private val sessionGeneration = AtomicLong(0L)

    fun onWidgetEnabled() {
        scheduler.schedulePeriodicRefresh()
        scheduler.enqueueImmediateRefresh()
    }

    fun onWidgetUpdated(appWidgetIds: IntArray) {
        val initialState =
            if (authSessionRepository.currentAccount() == null) {
                ReflectionWidgetState.SIGNED_OUT
            } else {
                ReflectionWidgetState.UNAVAILABLE
            }
        surface.renderForIds(appWidgetIds, initialState)
        scheduler.schedulePeriodicRefresh()
        scheduler.enqueueImmediateRefresh()
    }

    fun onAllWidgetsRemoved() {
        sessionGeneration.incrementAndGet()
        scheduler.cancelAllWork()
    }

    /**
     * Immediately invalidates any in-flight refresh, clears rendered status from any prior
     * account, and enqueues a fresh refresh when a new account signs in with widgets installed.
     */
    fun onAuthTransition(newUserId: String?) {
        sessionGeneration.incrementAndGet()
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
        if (!surface.hasInstalledWidgets()) return
        if (authSessionRepository.currentAccount()?.uid != userId) return
        surface.render(status.toWidgetState())
    }

    suspend fun refreshNow(): WidgetRefreshOutcome {
        if (!surface.hasInstalledWidgets()) {
            scheduler.cancelAllWork()
            return WidgetRefreshOutcome.SUCCESS
        }

        val generation = sessionGeneration.get()
        val account = authSessionRepository.currentAccount()
        if (account == null) {
            if (sessionGeneration.get() == generation && surface.hasInstalledWidgets()) {
                surface.render(ReflectionWidgetState.SIGNED_OUT)
            }
            return WidgetRefreshOutcome.SUCCESS
        }

        if (connectivityRepository.isCurrentlyOffline()) {
            publishIfStillCurrent(
                expectedUserId = account.uid,
                expectedGeneration = generation,
                state = ReflectionWidgetState.UNAVAILABLE,
            )
            return WidgetRefreshOutcome.RETRY
        }

        val evaluatedStatus =
            runCatching {
                val taskRepository = taskRepositoryForUser(account.uid)
                withTimeout(snapshotTimeoutMillis) {
                    val meta = taskRepository.observeJournalMeta().first()
                    val activeTasks = taskRepository.observeActiveMonthTasks(meta.activeYearMonth).first()
                    val priorOpenTasks = taskRepository.observeOpenTasksBeforeMonth(meta.activeYearMonth).first()
                    evaluateReflectionStatusUseCase(
                        today = clockProvider.today(),
                        meta = meta,
                        activeTasks = activeTasks,
                        priorOpenTasks = priorOpenTasks,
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
        if (sessionGeneration.get() != expectedGeneration) return
        if (authSessionRepository.currentAccount()?.uid != expectedUserId) return
        if (!surface.hasInstalledWidgets()) return
        surface.render(state)
    }

    companion object {
        const val DEFAULT_SNAPSHOT_TIMEOUT_MILLIS = 15_000L
    }
}

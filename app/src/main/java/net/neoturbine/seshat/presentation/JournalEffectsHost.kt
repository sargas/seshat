package net.neoturbine.seshat.presentation

import android.content.res.Resources
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.presentation.journal.JournalEffect
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.SnackbarKind

@Stable
internal class SeshatSnackbarController(
    val hostState: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    private var activeSnackbarJob: Job? = null

    fun showMessage(
        message: String,
        duration: SnackbarDuration = SnackbarDuration.Short,
    ) {
        launchSnackbar {
            hostState.showSnackbar(
                message = message,
                duration = duration,
            )
        }
    }

    fun showUndo(
        message: String,
        actionLabel: String,
        onAction: () -> Unit,
    ) {
        launchSnackbar {
            val result =
                hostState.showSnackbar(
                    message = message,
                    actionLabel = actionLabel,
                    duration = SnackbarDuration.Long,
                )
            if (result == SnackbarResult.ActionPerformed) {
                onAction()
            }
        }
    }

    fun dismiss() {
        activeSnackbarJob?.cancel()
        activeSnackbarJob = null
        hostState.currentSnackbarData?.dismiss()
    }

    private fun launchSnackbar(block: suspend () -> Unit) {
        activeSnackbarJob?.cancel()
        hostState.currentSnackbarData?.dismiss()
        activeSnackbarJob = scope.launch { block() }
    }
}

@Composable
internal fun rememberSeshatSnackbarController(
    hostState: SnackbarHostState,
    scope: CoroutineScope,
): SeshatSnackbarController =
    remember(hostState, scope) {
        SeshatSnackbarController(hostState = hostState, scope = scope)
    }

@Composable
internal fun ResumePauseLifecycleEffect(
    onResume: () -> Unit,
    onPauseOrStop: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnResume by rememberUpdatedState(onResume)
    val currentOnPauseOrStop by rememberUpdatedState(onPauseOrStop)
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> currentOnResume()
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> currentOnPauseOrStop()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
internal fun DismissSnackbarOnNavigationEffect(
    navController: NavHostController,
    snackbarController: SeshatSnackbarController,
) {
    DisposableEffect(navController, snackbarController) {
        val listener =
            NavController.OnDestinationChangedListener { _, _, _ ->
                snackbarController.dismiss()
            }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
}

@Composable
internal fun JournalEffectsHost(
    journalEffects: Flow<JournalEffect>,
    snackbarController: SeshatSnackbarController,
    onPopDailyReflection: () -> Unit,
    onJournalIntent: (JournalIntent) -> Unit,
) {
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentOnPopDailyReflection by rememberUpdatedState(onPopDailyReflection)
    val currentOnJournalIntent by rememberUpdatedState(onJournalIntent)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(journalEffects, lifecycleOwner, snackbarController) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                journalEffects.collect { effect ->
                    if (effect is JournalEffect.DailyReflectionCompleted) {
                        currentOnPopDailyReflection()
                    }
                    showJournalEffectSnackbar(
                        effect = effect,
                        snackbarController = snackbarController,
                        resources = currentResources,
                        onJournalIntent = currentOnJournalIntent,
                    )
                }
            }
        }
    }
}

internal enum class LaunchRoutingAction {
    NONE,
    OPEN_FEED,
    OPEN_FEED_ALREADY_CAUGHT_UP,
    OPEN_DAILY_REFLECTION,
    OPEN_MONTHLY_REFLECTION,
}

internal fun resolveLaunchRoutingAction(
    target: AppLaunchTarget,
    hasLoadError: Boolean,
    reflectionStatus: ReflectionStatus,
): LaunchRoutingAction {
    if (target != AppLaunchTarget.REFLECTION) return LaunchRoutingAction.NONE
    if (hasLoadError) return LaunchRoutingAction.OPEN_FEED
    return when (reflectionStatus) {
        ReflectionStatus.MONTHLY_PENDING -> LaunchRoutingAction.OPEN_MONTHLY_REFLECTION
        ReflectionStatus.DAILY_PENDING -> LaunchRoutingAction.OPEN_DAILY_REFLECTION
        ReflectionStatus.CLEAR -> LaunchRoutingAction.OPEN_FEED_ALREADY_CAUGHT_UP
    }
}

private fun showJournalEffectSnackbar(
    effect: JournalEffect,
    snackbarController: SeshatSnackbarController,
    resources: Resources,
    onJournalIntent: (JournalIntent) -> Unit,
) {
    when (effect) {
        is JournalEffect.ShowUndoSnackbar -> {
            snackbarController.showUndo(
                message = resources.getString(effect.kind.toMessageResource()),
                actionLabel = resources.getString(R.string.action_undo),
                onAction = { onJournalIntent(JournalIntent.PerformUndo(effect.undoAction)) },
            )
        }

        is JournalEffect.DailyReflectionCompleted -> {
            val undoAction = effect.undoAction
            if (undoAction != null) {
                snackbarController.showUndo(
                    message = resources.getString(R.string.snackbar_daily_reflection_done),
                    actionLabel = resources.getString(R.string.action_undo),
                    onAction = { onJournalIntent(JournalIntent.PerformUndo(undoAction)) },
                )
            } else {
                snackbarController.showMessage(
                    message = resources.getString(R.string.snackbar_daily_reflection_done),
                )
            }
        }

        JournalEffect.ShowStorageError -> {
            snackbarController.showMessage(
                message = resources.getString(R.string.snackbar_storage_error),
            )
        }
    }
}

private fun SnackbarKind.toMessageResource(): Int =
    when (this) {
        SnackbarKind.TASK_DONE -> R.string.snackbar_task_done
        SnackbarKind.TASK_REOPENED -> R.string.snackbar_task_reopened
        SnackbarKind.TASK_CROSSED_OUT -> R.string.snackbar_task_crossed_out
        SnackbarKind.TASK_RESTORED -> R.string.snackbar_task_restored
        SnackbarKind.TASK_DELETED -> R.string.snackbar_task_deleted
    }

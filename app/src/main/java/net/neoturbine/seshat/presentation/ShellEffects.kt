package net.neoturbine.seshat.presentation

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.journal.JournalEffect
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.SnackbarKind

@Composable
internal fun <T> CollectEffects(
    effects: Flow<T>,
    onEffect: (T) -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnEffect by rememberUpdatedState(onEffect)
    LaunchedEffect(effects, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                effects.collect { effect ->
                    currentOnEffect(effect)
                }
            }
        }
    }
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
internal fun JournalEffectsHost(
    journalEffects: Flow<JournalEffect>,
    snackbarController: SeshatSnackbarController,
    onPopDailyReflection: () -> Unit,
    onJournalIntent: (JournalIntent) -> Unit,
) {
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentSnackbarController by rememberUpdatedState(snackbarController)
    val currentOnPopDailyReflection by rememberUpdatedState(onPopDailyReflection)
    val currentOnJournalIntent by rememberUpdatedState(onJournalIntent)
    CollectEffects(journalEffects) { effect ->
        if (effect is JournalEffect.DailyReflectionCompleted) {
            currentOnPopDailyReflection()
        }
        showJournalEffectSnackbar(
            effect = effect,
            snackbarController = currentSnackbarController,
            resources = currentResources,
            onJournalIntent = currentOnJournalIntent,
        )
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

package net.neoturbine.seshat.presentation

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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

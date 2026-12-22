package net.neoturbine.seshat.presentation.journal

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.MonthFeed
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Journal feed & reflection state.
 *
 * Note: live Quick Capture draft text (`captureText`) and the active editor target (`editingTask`)
 * are intentionally exposed via separate `StateFlow`s on [JournalViewModel] so keystrokes and
 * opening/dismissing the task editor never trigger full-month sorting or feed recomposition.
 */
@Immutable
data class JournalUiState(
    val activeYearMonth: YearMonth,
    val today: LocalDate,
    val pendingRolloverTarget: YearMonth? = null,
    val hasLateSyncedPriorOpenTasks: Boolean = false,
    val hasRolloverDraftInProgress: Boolean = false,
    val lastDailyReflectionDate: LocalDate? = null,
    val reflectionStatus: ReflectionStatus = ReflectionStatus.CLEAR,
    val feed: MonthFeed,
    val reflectionFeed: MonthFeed,
    val isLoading: Boolean = true,
    val isOffline: Boolean = false,
    val hasLoadError: Boolean = false,
    val clockRefreshGeneration: Long = 0L,
) {
    val hasPendingRollover: Boolean
        get() = pendingRolloverTarget != null

    /**
     * True when today's Daily Reflection can be prompted and marked read:
     * - Suppressed while loading, when a Monthly Reflection rollover is pending, or when
     *   unreviewed items from an earlier month need attention.
     * - Suppressed when the active month has no entries logged outside [today]
     *   (e.g., an empty journal or a new user who has only captured tasks today).
     * - Identical whether 1 day or many days have elapsed since [lastDailyReflectionDate].
     */
    val isDailyReflectionPending: Boolean
        get() =
            !isLoading &&
                !hasLoadError &&
                reflectionStatus == ReflectionStatus.DAILY_PENDING
}

sealed interface JournalIntent {
    data class CaptureTextChanged(
        val value: String,
    ) : JournalIntent

    data object FlushCaptureDraft : JournalIntent

    data object SubmitCapture : JournalIntent

    data class ToggleTaskDone(
        val taskId: String,
    ) : JournalIntent

    data class ToggleTaskCrossedOut(
        val taskId: String,
    ) : JournalIntent

    data class OpenTaskEditor(
        val taskId: String,
    ) : JournalIntent

    data object DismissTaskEditor : JournalIntent

    data class SaveTaskEdits(
        val taskId: String,
        val newTitle: String,
        val targetDate: LocalDate?,
    ) : JournalIntent

    data class DeleteTask(
        val taskId: String,
    ) : JournalIntent

    data object CompleteDailyReflection : JournalIntent

    data class PerformUndo(
        val action: UndoAction,
    ) : JournalIntent

    data object RefreshClock : JournalIntent

    data object RetryLoad : JournalIntent

    data class NotifyRolloverCompleted(
        val targetMonth: YearMonth,
        val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    ) : JournalIntent

    data object NotifyAlreadyCaughtUp : JournalIntent

    data class NotifyRolloverAlreadyCompleted(
        val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    ) : JournalIntent
}

enum class SnackbarKind {
    TASK_DONE,
    TASK_REOPENED,
    TASK_CROSSED_OUT,
    TASK_RESTORED,
    TASK_DELETED,
}

sealed interface UndoAction {
    data class RevertTaskStatus(
        val taskId: String,
        val activeMonth: YearMonth,
        val previousStatus: TaskStatus,
        val previousResolvedAt: Instant?,
    ) : UndoAction

    data class RestoreTask(
        val snapshot: Task,
    ) : UndoAction

    data class RestoreDailyReflection(
        val markedDate: LocalDate,
        val previousDate: LocalDate?,
    ) : UndoAction
}

sealed interface JournalEffect {
    data class ShowUndoSnackbar(
        val kind: SnackbarKind,
        val undoAction: UndoAction,
    ) : JournalEffect

    data class DailyReflectionCompleted(
        val undoAction: UndoAction.RestoreDailyReflection,
    ) : JournalEffect

    data class ShowRolloverCompletedSnackbar(
        val targetMonth: YearMonth,
        val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    ) : JournalEffect

    data object ShowAlreadyCaughtUpSnackbar : JournalEffect

    data class ShowRolloverAlreadyCompletedSnackbar(
        val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    ) : JournalEffect

    data object ShowStorageError : JournalEffect
}

package net.neoturbine.seshat.presentation.rollover

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.domain.model.Task
import java.time.LocalDate
import java.time.YearMonth

/**
 * UI selection for a single prior-month task during Monthly Reflection.
 */
enum class RolloverDraftChoice {
    CARRY_OVER,
    EDIT_AND_CARRY,
    MARK_DONE,
    CROSS_OUT,
}

enum class RolloverError {
    LOAD_FAILED,
    COMMIT_FAILED,
}

enum class RolloverSyncNotice {
    NEW_TASKS_SYNCED,
}

@Immutable
data class RolloverTriageItem(
    val task: Task,
    val selectedChoice: RolloverDraftChoice? = null,
    val editedTitle: String = task.title,
    val editedTargetDate: LocalDate? = null,
) {
    val isEditBlankError: Boolean
        get() = selectedChoice == RolloverDraftChoice.EDIT_AND_CARRY && editedTitle.trim().isEmpty()

    val isValidDecision: Boolean
        get() =
            when (selectedChoice) {
                null -> false

                RolloverDraftChoice.EDIT_AND_CARRY -> editedTitle.trim().isNotEmpty()

                RolloverDraftChoice.CARRY_OVER,
                RolloverDraftChoice.MARK_DONE,
                RolloverDraftChoice.CROSS_OUT,
                -> true
            }

    fun toDomainDecision(): RolloverDecision? =
        when (selectedChoice) {
            null -> {
                null
            }

            RolloverDraftChoice.CARRY_OVER -> {
                RolloverDecision.CarryOver
            }

            RolloverDraftChoice.EDIT_AND_CARRY -> {
                RolloverDecision.EditAndCarryOver(
                    newTitle = editedTitle.take(Task.MAX_TITLE_LENGTH),
                    targetDate = editedTargetDate,
                )
            }

            RolloverDraftChoice.MARK_DONE -> {
                RolloverDecision.MarkDone
            }

            RolloverDraftChoice.CROSS_OUT -> {
                RolloverDecision.CrossOut
            }
        }
}

@Immutable
data class MonthlyReflectionUiState(
    val closingYearMonth: YearMonth,
    val targetYearMonth: YearMonth,
    val today: LocalDate,
    val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    val items: List<RolloverTriageItem> = emptyList(),
    val isLoading: Boolean = true,
    val isCommitting: Boolean = false,
    val isOffline: Boolean = false,
    val error: RolloverError? = null,
    val syncNotice: RolloverSyncNotice? = null,
) {
    val isRolloverEligible: Boolean
        get() =
            when (mode) {
                RolloverMode.MONTHLY_ADVANCE -> targetYearMonth.isAfter(closingYearMonth)
                RolloverMode.LATE_SYNCED_RECOVERY -> items.isNotEmpty()
            }

    val canCommit: Boolean
        get() =
            isRolloverEligible &&
                !isLoading &&
                !isCommitting &&
                !isOffline &&
                error != RolloverError.LOAD_FAILED &&
                items.all { it.isValidDecision }
}

sealed interface MonthlyReflectionIntent {
    data class SelectChoice(
        val taskId: String,
        val choice: RolloverDraftChoice,
    ) : MonthlyReflectionIntent

    data class UpdateEditedTitle(
        val taskId: String,
        val text: String,
    ) : MonthlyReflectionIntent

    data class UpdateEditedTargetDate(
        val taskId: String,
        val targetDate: LocalDate?,
    ) : MonthlyReflectionIntent

    data object CommitRollover : MonthlyReflectionIntent

    data object RetryLoad : MonthlyReflectionIntent

    data object DismissError : MonthlyReflectionIntent

    data object DismissSyncNotice : MonthlyReflectionIntent

    data object FlushDraft : MonthlyReflectionIntent

    data object RefreshClock : MonthlyReflectionIntent
}

sealed interface MonthlyReflectionEffect {
    data class RolloverCompleted(
        val targetMonth: YearMonth,
        val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    ) : MonthlyReflectionEffect

    data class AlreadyCompletedExternally(
        val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    ) : MonthlyReflectionEffect
}

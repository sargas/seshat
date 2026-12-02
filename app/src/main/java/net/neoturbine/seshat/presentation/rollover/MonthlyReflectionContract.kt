package net.neoturbine.seshat.presentation.rollover

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.Task
import java.time.LocalDate
import java.time.YearMonth

enum class RolloverChoice {
    CARRY_OVER,
    EDIT_AND_CARRY,
    MARK_DONE,
    CROSS_OUT,
}

enum class RolloverError {
    LOAD_FAILED,
    COMMIT_FAILED,
}

@Immutable
data class RolloverTriageItem(
    val task: Task,
    val selectedChoice: RolloverChoice? = null,
    val editedTitle: String = task.title,
    val editedTargetDate: LocalDate? = null,
) {
    val isEditBlankError: Boolean
        get() = selectedChoice == RolloverChoice.EDIT_AND_CARRY && editedTitle.trim().isEmpty()

    val isValidDecision: Boolean
        get() =
            when (selectedChoice) {
                null -> false

                RolloverChoice.EDIT_AND_CARRY -> editedTitle.trim().isNotEmpty()

                RolloverChoice.CARRY_OVER,
                RolloverChoice.MARK_DONE,
                RolloverChoice.CROSS_OUT,
                -> true
            }

    fun toDomainDecision(): RolloverDecision? =
        when (selectedChoice) {
            null -> {
                null
            }

            RolloverChoice.CARRY_OVER -> {
                RolloverDecision.CarryOver
            }

            RolloverChoice.EDIT_AND_CARRY -> {
                RolloverDecision.EditAndCarryOver(
                    newTitle = editedTitle.trim().take(Task.MAX_TITLE_LENGTH),
                    targetDate = editedTargetDate,
                )
            }

            RolloverChoice.MARK_DONE -> {
                RolloverDecision.MarkDone
            }

            RolloverChoice.CROSS_OUT -> {
                RolloverDecision.CrossOut
            }
        }
}

@Immutable
data class MonthlyReflectionUiState(
    val closingYearMonth: YearMonth,
    val targetYearMonth: YearMonth,
    val today: LocalDate,
    val items: List<RolloverTriageItem> = emptyList(),
    val isLoading: Boolean = true,
    val isCommitting: Boolean = false,
    val error: RolloverError? = null,
) {
    val isRolloverEligible: Boolean
        get() = targetYearMonth.isAfter(closingYearMonth)

    val decidedCount: Int
        get() = items.count { it.isValidDecision }

    val carryOverCount: Int
        get() =
            items.count {
                it.selectedChoice == RolloverChoice.CARRY_OVER ||
                    it.selectedChoice == RolloverChoice.EDIT_AND_CARRY
            }

    val markDoneCount: Int
        get() = items.count { it.selectedChoice == RolloverChoice.MARK_DONE }

    val crossOutCount: Int
        get() = items.count { it.selectedChoice == RolloverChoice.CROSS_OUT }

    val canCommit: Boolean
        get() =
            isRolloverEligible &&
                !isLoading &&
                !isCommitting &&
                error != RolloverError.LOAD_FAILED &&
                items.all { it.isValidDecision }
}

sealed interface MonthlyReflectionIntent {
    data class SelectChoice(
        val taskId: String,
        val choice: RolloverChoice,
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
}

sealed interface MonthlyReflectionEffect {
    data class RolloverCompleted(
        val targetMonth: YearMonth,
    ) : MonthlyReflectionEffect
}

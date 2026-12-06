package net.neoturbine.seshat.presentation.rollover

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.Task
import java.time.LocalDate
import java.time.YearMonth

typealias RolloverChoice = RolloverDraftChoice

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
                    newTitle = editedTitle.trim().take(Task.MAX_TITLE_LENGTH),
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
data class RolloverTriageSummary(
    val totalCount: Int = 0,
    val decidedCount: Int = 0,
    val carryOverCount: Int = 0,
    val markDoneCount: Int = 0,
    val crossOutCount: Int = 0,
    val allValid: Boolean = true,
) {
    companion object {
        fun from(items: List<RolloverTriageItem>): RolloverTriageSummary {
            var decided = 0
            var carryOver = 0
            var markDone = 0
            var crossOut = 0
            var allValid = true
            for (item in items) {
                if (item.isValidDecision) {
                    decided++
                } else {
                    allValid = false
                }
                when (item.selectedChoice) {
                    RolloverDraftChoice.CARRY_OVER,
                    RolloverDraftChoice.EDIT_AND_CARRY,
                    -> carryOver++

                    RolloverDraftChoice.MARK_DONE -> markDone++

                    RolloverDraftChoice.CROSS_OUT -> crossOut++

                    null -> Unit
                }
            }
            return RolloverTriageSummary(
                totalCount = items.size,
                decidedCount = decided,
                carryOverCount = carryOver,
                markDoneCount = markDone,
                crossOutCount = crossOut,
                allValid = allValid,
            )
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
    val syncNotice: RolloverSyncNotice? = null,
) {
    val summary: RolloverTriageSummary = RolloverTriageSummary.from(items)

    val isRolloverEligible: Boolean
        get() = targetYearMonth.isAfter(closingYearMonth)

    val decidedCount: Int
        get() = summary.decidedCount

    val carryOverCount: Int
        get() = summary.carryOverCount

    val markDoneCount: Int
        get() = summary.markDoneCount

    val crossOutCount: Int
        get() = summary.crossOutCount

    val canCommit: Boolean
        get() =
            isRolloverEligible &&
                !isLoading &&
                !isCommitting &&
                error != RolloverError.LOAD_FAILED &&
                summary.allValid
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
}

sealed interface MonthlyReflectionEffect {
    data class RolloverCompleted(
        val targetMonth: YearMonth,
    ) : MonthlyReflectionEffect
}

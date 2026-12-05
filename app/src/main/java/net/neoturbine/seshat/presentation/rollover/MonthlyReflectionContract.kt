package net.neoturbine.seshat.presentation.rollover

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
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

enum class RolloverSyncNotice {
    NEW_TASKS_SYNCED,
}

internal fun RolloverChoice.toDraftChoice(): RolloverDraftChoice =
    when (this) {
        RolloverChoice.CARRY_OVER -> RolloverDraftChoice.CARRY_OVER
        RolloverChoice.EDIT_AND_CARRY -> RolloverDraftChoice.EDIT_AND_CARRY
        RolloverChoice.MARK_DONE -> RolloverDraftChoice.MARK_DONE
        RolloverChoice.CROSS_OUT -> RolloverDraftChoice.CROSS_OUT
    }

internal fun RolloverDraftChoice.toUiChoice(): RolloverChoice =
    when (this) {
        RolloverDraftChoice.CARRY_OVER -> RolloverChoice.CARRY_OVER
        RolloverDraftChoice.EDIT_AND_CARRY -> RolloverChoice.EDIT_AND_CARRY
        RolloverDraftChoice.MARK_DONE -> RolloverChoice.MARK_DONE
        RolloverDraftChoice.CROSS_OUT -> RolloverChoice.CROSS_OUT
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
                    RolloverChoice.CARRY_OVER,
                    RolloverChoice.EDIT_AND_CARRY,
                    -> carryOver++

                    RolloverChoice.MARK_DONE -> markDone++

                    RolloverChoice.CROSS_OUT -> crossOut++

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

    data object DismissSyncNotice : MonthlyReflectionIntent

    data object FlushDraft : MonthlyReflectionIntent
}

sealed interface MonthlyReflectionEffect {
    data class RolloverCompleted(
        val targetMonth: YearMonth,
    ) : MonthlyReflectionEffect
}

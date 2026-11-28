package net.neoturbine.seshat.presentation.rollover

import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.Task
import java.time.LocalDate
import java.time.YearMonth

enum class RolloverChoice {
    CARRY_OVER,
    REWORD_AND_CARRY,
    MARK_DONE,
    CROSS_OUT
}

data class RolloverTriageItem(
    val task: Task,
    val selectedChoice: RolloverChoice? = null,
    val rewordText: String = task.title
) {
    val isRewordBlankError: Boolean
        get() = selectedChoice == RolloverChoice.REWORD_AND_CARRY && rewordText.trim().isEmpty()

    val isValidDecision: Boolean
        get() = when (selectedChoice) {
            null -> false
            RolloverChoice.REWORD_AND_CARRY -> rewordText.trim().isNotEmpty()
            RolloverChoice.CARRY_OVER,
            RolloverChoice.MARK_DONE,
            RolloverChoice.CROSS_OUT -> true
        }

    fun toDomainDecision(): RolloverDecision? = when (selectedChoice) {
        null -> null
        RolloverChoice.CARRY_OVER -> RolloverDecision.CarryOver
        RolloverChoice.REWORD_AND_CARRY -> RolloverDecision.RewordAndCarryOver(rewordText.trim())
        RolloverChoice.MARK_DONE -> RolloverDecision.MarkDone
        RolloverChoice.CROSS_OUT -> RolloverDecision.CrossOut
    }
}

data class MonthlyReflectionUiState(
    val closingYearMonth: YearMonth,
    val targetYearMonth: YearMonth,
    val today: LocalDate,
    val items: List<RolloverTriageItem> = emptyList(),
    val isLoading: Boolean = true,
    val isCommitting: Boolean = false
) {
    val isRolloverEligible: Boolean
        get() = targetYearMonth.isAfter(closingYearMonth)

    val decidedCount: Int
        get() = items.count { it.isValidDecision }

    val carryOverCount: Int
        get() = items.count {
            it.selectedChoice == RolloverChoice.CARRY_OVER ||
                it.selectedChoice == RolloverChoice.REWORD_AND_CARRY
        }

    val markDoneCount: Int
        get() = items.count { it.selectedChoice == RolloverChoice.MARK_DONE }

    val crossOutCount: Int
        get() = items.count { it.selectedChoice == RolloverChoice.CROSS_OUT }

    val canCommit: Boolean
        get() = isRolloverEligible &&
            !isLoading &&
            !isCommitting &&
            items.all { it.isValidDecision }
}

sealed interface MonthlyReflectionIntent {
    data class SelectChoice(val taskId: String, val choice: RolloverChoice) : MonthlyReflectionIntent
    data class UpdateRewordText(val taskId: String, val text: String) : MonthlyReflectionIntent
    data object CommitRollover : MonthlyReflectionIntent
}

sealed interface MonthlyReflectionEffect {
    data class RolloverCompleted(val targetMonth: YearMonth) : MonthlyReflectionEffect
}

package net.neoturbine.seshat.presentation.components

import androidx.compose.runtime.Immutable
import net.neoturbine.seshat.domain.model.RolloverMode

@Immutable
data class RolloverCommitBarState(
    val canCommit: Boolean,
    val isCommitting: Boolean,
    val hasCommitError: Boolean,
    val targetMonthName: String,
    val isOffline: Boolean = false,
    val mode: RolloverMode = RolloverMode.MONTHLY_ADVANCE,
    val hasNewSyncedTasks: Boolean = false,
)

package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.RolloverMode
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.components.EditorialTopBar
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.RolloverCommitBar
import net.neoturbine.seshat.presentation.components.RolloverTriageCard
import net.neoturbine.seshat.presentation.components.TargetDatePickerDialog
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.components.formatMonthName
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionIntent
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionUiState
import net.neoturbine.seshat.presentation.rollover.RolloverError

@Composable
fun MonthlyReflectionScreen(
    uiState: MonthlyReflectionUiState,
    onIntent: (MonthlyReflectionIntent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    windowLayout: SeshatWindowLayout = SeshatWindowLayout.CompactPortrait,
) {
    val locale = LocalLocale.current.platformLocale
    val targetMonthHeader =
        remember(uiState.targetYearMonth, locale) {
            formatMonthHeader(uiState.targetYearMonth, locale)
        }
    val targetMonthName =
        remember(uiState.targetYearMonth, locale) {
            formatMonthName(uiState.targetYearMonth, locale)
        }
    var datePickerTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    RolloverDraftLifecycleEffect(onIntent)

    val maxContentWidth = if (windowLayout.isWidthExpanded) 1040.dp else 640.dp

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = maxContentWidth)
                    .fillMaxSize()
                    .imePadding()
                    .testTag("monthly_reflection_screen"),
        ) {
            MonthlyReflectionHeader(
                targetMonthHeader = targetMonthHeader,
                mode = uiState.mode,
                showSubtitle = !windowLayout.isHeightCompact,
                onIntent = onIntent,
                onNavigateBack = onNavigateBack,
            )
            MonthlyReflectionBody(
                uiState = uiState,
                targetMonthHeader = targetMonthHeader,
                isWidthExpanded = windowLayout.isWidthExpanded,
                onIntent = onIntent,
                onOpenDatePicker = { datePickerTaskId = it },
            )

            // Sticky bottom commit bar
            if (!uiState.isLoading && uiState.error != RolloverError.LOAD_FAILED && uiState.isRolloverEligible) {
                RolloverCommitBar(
                    canCommit = uiState.canCommit,
                    isCommitting = uiState.isCommitting,
                    hasCommitError = uiState.error == RolloverError.COMMIT_FAILED,
                    targetMonthName = targetMonthName,
                    onDismissError = { onIntent(MonthlyReflectionIntent.DismissError) },
                    onCommit = { onIntent(MonthlyReflectionIntent.CommitRollover) },
                    isOffline = uiState.isOffline,
                    mode = uiState.mode,
                    syncNotice = uiState.syncNotice,
                    onDismissSyncNotice = { onIntent(MonthlyReflectionIntent.DismissSyncNotice) },
                )
            }
        }
    }

    val activeDatePickerItem =
        datePickerTaskId?.let { activeId ->
            uiState.items.firstOrNull { it.task.id == activeId }
        }
    if (activeDatePickerItem != null) {
        TargetDatePickerDialog(
            initialSelectedDate = activeDatePickerItem.editedTargetDate,
            initialDisplayedDate = uiState.today,
            onSelectDate = { targetDate ->
                onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate(activeDatePickerItem.task.id, targetDate))
            },
            onDismiss = { datePickerTaskId = null },
            confirmButtonTestTag = "rollover_date_picker_confirm_button",
            cancelButtonTestTag = "rollover_date_picker_cancel_button",
        )
    }
}

@Composable
private fun RolloverDraftLifecycleEffect(onIntent: (MonthlyReflectionIntent) -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, onIntent) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> onIntent(MonthlyReflectionIntent.RefreshClock)
                    Lifecycle.Event.ON_STOP -> onIntent(MonthlyReflectionIntent.FlushDraft)
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun MonthlyReflectionHeader(
    targetMonthHeader: String,
    mode: RolloverMode,
    showSubtitle: Boolean,
    onIntent: (MonthlyReflectionIntent) -> Unit,
    onNavigateBack: () -> Unit,
) {
    val subtitleRes =
        when (mode) {
            RolloverMode.MONTHLY_ADVANCE -> R.string.rollover_subtitle
            RolloverMode.LATE_SYNCED_RECOVERY -> R.string.rollover_recovery_subtitle
        }
    EditorialTopBar(
        title = targetMonthHeader,
        subtitle = if (showSubtitle) stringResource(subtitleRes) else null,
        onNavigateBack = {
            onIntent(MonthlyReflectionIntent.FlushDraft)
            onNavigateBack()
        },
        backContentDescription = stringResource(R.string.rollover_back_cd),
        backButtonTestTag = "rollover_back_button",
        titleTestTag = "rollover_month_header",
    )
}

@Composable
private fun ColumnScope.MonthlyReflectionBody(
    uiState: MonthlyReflectionUiState,
    targetMonthHeader: String,
    isWidthExpanded: Boolean,
    onIntent: (MonthlyReflectionIntent) -> Unit,
    onOpenDatePicker: (String) -> Unit,
) {
    when {
        uiState.isLoading -> {
            val loadingCd = stringResource(R.string.loading_monthly_reflection_cd)
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.semantics { contentDescription = loadingCd },
                )
            }
        }

        uiState.error == RolloverError.LOAD_FAILED -> {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                LoadErrorState(
                    title = stringResource(R.string.rollover_error_load_title),
                    body = stringResource(R.string.rollover_error_load_body),
                    onRetry = { onIntent(MonthlyReflectionIntent.RetryLoad) },
                    modifier = Modifier.testTag("rollover_load_error_state"),
                    retryButtonTestTag = "rollover_retry_button",
                )
            }
        }

        !uiState.isRolloverEligible -> {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                EmptyJournalState(
                    title = stringResource(R.string.rollover_not_needed_title),
                    body = stringResource(R.string.rollover_not_needed_body),
                    modifier = Modifier.testTag("rollover_not_needed_state"),
                )
            }
        }

        uiState.items.isEmpty() -> {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                EmptyJournalState(
                    title = stringResource(R.string.rollover_all_clear_title, targetMonthHeader),
                    body = stringResource(R.string.rollover_all_clear_body),
                    modifier = Modifier.testTag("rollover_all_clear_state"),
                )
            }
        }

        else -> {
            RolloverTaskList(
                uiState = uiState,
                isWidthExpanded = isWidthExpanded,
                onIntent = onIntent,
                onOpenDatePicker = onOpenDatePicker,
            )
        }
    }
}

@Composable
private fun ColumnScope.RolloverTaskList(
    uiState: MonthlyReflectionUiState,
    isWidthExpanded: Boolean,
    onIntent: (MonthlyReflectionIntent) -> Unit,
    onOpenDatePicker: (String) -> Unit,
) {
    if (isWidthExpanded) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 400.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("rollover_checklist"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(
                key = "rollover_universal_nudge",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "rollover_nudge",
            ) {
                RolloverUniversalNudge()
            }
            items(
                items = uiState.items,
                key = { item -> "rollover_item_${item.task.id}" },
                contentType = { "rollover_card" },
            ) { item ->
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopStart) {
                    RolloverTriageCard(
                        item = item,
                        today = uiState.today,
                        onSelectChoice = { choice ->
                            onIntent(MonthlyReflectionIntent.SelectChoice(item.task.id, choice))
                        },
                        onEditedTitleChange = { text ->
                            onIntent(MonthlyReflectionIntent.UpdateEditedTitle(item.task.id, text))
                        },
                        onOpenDatePicker = { onOpenDatePicker(item.task.id) },
                        onClearTargetDate = {
                            onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate(item.task.id, null))
                        },
                    )
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("rollover_checklist"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "rollover_universal_nudge", contentType = "rollover_nudge") {
                RolloverUniversalNudge()
            }
            items(
                items = uiState.items,
                key = { item -> "rollover_item_${item.task.id}" },
                contentType = { "rollover_card" },
            ) { item ->
                RolloverTriageCard(
                    item = item,
                    today = uiState.today,
                    onSelectChoice = { choice ->
                        onIntent(MonthlyReflectionIntent.SelectChoice(item.task.id, choice))
                    },
                    onEditedTitleChange = { text ->
                        onIntent(MonthlyReflectionIntent.UpdateEditedTitle(item.task.id, text))
                    },
                    onOpenDatePicker = { onOpenDatePicker(item.task.id) },
                    onClearTargetDate = {
                        onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate(item.task.id, null))
                    },
                )
            }
        }
    }
}

@Composable
private fun RolloverUniversalNudge() {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("rollover_universal_nudge"),
    ) {
        Text(
            text = stringResource(R.string.rollover_nudge),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

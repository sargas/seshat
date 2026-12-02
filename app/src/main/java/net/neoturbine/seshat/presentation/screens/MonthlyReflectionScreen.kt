package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.RolloverCommitBar
import net.neoturbine.seshat.presentation.components.RolloverTriageCard
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.components.formatMonthName
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionIntent
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionUiState
import net.neoturbine.seshat.presentation.rollover.RolloverError
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyReflectionScreen(
    uiState: MonthlyReflectionUiState,
    onIntent: (MonthlyReflectionIntent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val targetMonthHeader =
        remember(uiState.targetYearMonth) {
            formatMonthHeader(uiState.targetYearMonth)
        }
    val targetMonthName =
        remember(uiState.targetYearMonth) {
            formatMonthName(uiState.targetYearMonth)
        }
    var datePickerTaskId by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .imePadding()
                .testTag("monthly_reflection_screen"),
    ) {
        // Editorial top header showing only the target month this rollover prepares for
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("rollover_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.rollover_back_cd),
                    tint = colorScheme.onSurface,
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = targetMonthHeader,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.onSurface,
                    modifier = Modifier.testTag("rollover_month_header"),
                )
                Text(
                    text = stringResource(R.string.rollover_subtitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider(
            thickness = 0.75.dp,
            color = colorScheme.outlineVariant.copy(alpha = 0.6f),
        )

        when {
            uiState.isLoading -> {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = colorScheme.primary,
                        strokeWidth = 2.dp,
                    )
                }
            }

            uiState.error == RolloverError.LOAD_FAILED -> {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("rollover_load_error_state"),
                    ) {
                        EmptyJournalState(
                            title = stringResource(R.string.rollover_error_load_title),
                            body = stringResource(R.string.rollover_error_load_body),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { onIntent(MonthlyReflectionIntent.RetryLoad) },
                            shape = RoundedCornerShape(12.dp),
                            modifier =
                                Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("rollover_retry_button"),
                        ) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }

            !uiState.isRolloverEligible -> {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    EmptyJournalState(
                        title = stringResource(R.string.rollover_not_needed_title),
                        body = stringResource(R.string.rollover_not_needed_body),
                        modifier = Modifier.testTag("rollover_not_needed_state"),
                    )
                }
            }

            uiState.items.isEmpty() -> {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    EmptyJournalState(
                        title = stringResource(R.string.rollover_all_clear_title, targetMonthHeader),
                        body = stringResource(R.string.rollover_all_clear_body),
                        modifier = Modifier.testTag("rollover_all_clear_state"),
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("rollover_checklist"),
                    contentPadding =
                        PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 16.dp,
                            bottom = 24.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(
                        key = "rollover_universal_nudge",
                        contentType = "rollover_nudge",
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colorScheme.surfaceContainerLow,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("rollover_universal_nudge"),
                        ) {
                            Text(
                                text = stringResource(R.string.rollover_nudge),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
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
                            onOpenDatePicker = {
                                datePickerTaskId = item.task.id
                            },
                            onClearTargetDate = {
                                onIntent(MonthlyReflectionIntent.UpdateEditedTargetDate(item.task.id, null))
                            },
                        )
                    }
                }
            }
        }

        // Sticky bottom commit bar
        if (!uiState.isLoading && uiState.error != RolloverError.LOAD_FAILED && uiState.isRolloverEligible) {
            RolloverCommitBar(
                uiState = uiState,
                targetMonthName = targetMonthName,
                onDismissError = { onIntent(MonthlyReflectionIntent.DismissError) },
                onCommit = { onIntent(MonthlyReflectionIntent.CommitRollover) },
            )
        }
    }

    val activeDatePickerItem =
        datePickerTaskId?.let { activeId ->
            uiState.items.firstOrNull { it.task.id == activeId }
        }
    if (activeDatePickerItem != null) {
        val initialSelectedMillis =
            activeDatePickerItem.editedTargetDate
                ?.atStartOfDay(ZoneOffset.UTC)
                ?.toInstant()
                ?.toEpochMilli()
        val initialDisplayedMonthMillis =
            (activeDatePickerItem.editedTargetDate ?: uiState.today)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        val datePickerState =
            rememberDatePickerState(
                initialSelectedDateMillis = initialSelectedMillis,
                initialDisplayedMonthMillis = initialDisplayedMonthMillis,
            )

        DatePickerDialog(
            onDismissRequest = { datePickerTaskId = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedDate =
                            datePickerState.selectedDateMillis?.let { millis ->
                                Instant
                                    .ofEpochMilli(millis)
                                    .atZone(ZoneOffset.UTC)
                                    .toLocalDate()
                            }
                        onIntent(
                            MonthlyReflectionIntent.UpdateEditedTargetDate(
                                taskId = activeDatePickerItem.task.id,
                                targetDate = selectedDate,
                            ),
                        )
                        datePickerTaskId = null
                    },
                    modifier = Modifier.testTag("rollover_date_picker_confirm_button"),
                ) {
                    Text(stringResource(R.string.target_date_picker_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { datePickerTaskId = null },
                    modifier = Modifier.testTag("rollover_date_picker_cancel_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

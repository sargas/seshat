package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.components.formatMonthName
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionIntent
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionUiState
import net.neoturbine.seshat.presentation.rollover.RolloverChoice
import net.neoturbine.seshat.presentation.rollover.RolloverError
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RolloverDateFormatter = DateTimeFormatter.ofPattern("MMM d")
private val RolloverEditTargetDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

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
            Surface(
                color = colorScheme.surface,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = colorScheme.outlineVariant.copy(alpha = 0.75f),
                    )
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (uiState.error == RolloverError.COMMIT_FAILED) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colorScheme.errorContainer,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .testTag("rollover_error_banner"),
                            ) {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.rollover_error_commit),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { onIntent(MonthlyReflectionIntent.DismissError) },
                                        modifier =
                                            Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("rollover_error_dismiss_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = stringResource(R.string.action_dismiss),
                                            tint = colorScheme.onErrorContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (uiState.items.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text =
                                        stringResource(
                                            R.string.rollover_progress_count,
                                            uiState.decidedCount,
                                            uiState.items.size,
                                        ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colorScheme.onSurface,
                                    modifier = Modifier.testTag("rollover_progress_text"),
                                )
                                Text(
                                    text =
                                        stringResource(
                                            R.string.rollover_tally_summary,
                                            uiState.carryOverCount,
                                            uiState.markDoneCount,
                                            uiState.crossOutCount,
                                        ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("rollover_tally_text"),
                                )
                            }
                        }

                        Button(
                            onClick = { onIntent(MonthlyReflectionIntent.CommitRollover) },
                            enabled = uiState.canCommit,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("rollover_commit_button"),
                        ) {
                            if (uiState.isCommitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.rollover_commit_button, targetMonthName),
                                    style =
                                        MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                )
                            }
                        }
                    }
                }
            }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RolloverTriageCard(
    item: RolloverTriageItem,
    today: LocalDate,
    onSelectChoice: (RolloverChoice) -> Unit,
    onEditedTitleChange: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onClearTargetDate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val task = item.task
    val locale = Locale.getDefault()
    val loggedLabel =
        remember(task.loggedDate, locale) {
            task.loggedDate.format(RolloverDateFormatter.withLocale(locale))
        }
    val upcomingTargetDate = task.targetDate?.takeUnless { it.isBefore(today) }

    val cardBorderColor =
        if (item.isValidDecision) {
            colorScheme.primary.copy(alpha = 0.4f)
        } else {
            colorScheme.outlineVariant.copy(alpha = 0.85f)
        }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("rollover_card_${task.id}"),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = task.title,
                style =
                    MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                color = colorScheme.onSurface,
                modifier = Modifier.testTag("rollover_task_title_${task.id}"),
            )

            // Context pills: logged date, optional carryover history badge, upcoming target date only (no past-date guilt)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.rollover_logged_date, loggedLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )

                if (task.carryoverCount >= 1) {
                    val historyLabel =
                        pluralStringResource(
                            R.plurals.rollover_carryover_history,
                            task.carryoverCount,
                            task.carryoverCount,
                        )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colorScheme.surfaceContainerHigh,
                        modifier = Modifier.testTag("rollover_history_badge_${task.id}"),
                    ) {
                        Text(
                            text = historyLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                upcomingTargetDate?.let { targetDate ->
                    RolloverTargetDatePill(targetDate = targetDate, today = today)
                }
            }

            // Explicit 4-way decision controls
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RolloverDecisionChip(
                    label = stringResource(R.string.rollover_action_carry_over),
                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                    selected = item.selectedChoice == RolloverChoice.CARRY_OVER,
                    onClick = { onSelectChoice(RolloverChoice.CARRY_OVER) },
                    testTag = "rollover_choice_carry_${task.id}",
                )
                RolloverDecisionChip(
                    label = stringResource(R.string.rollover_action_edit_carry),
                    icon = Icons.Outlined.Edit,
                    selected = item.selectedChoice == RolloverChoice.EDIT_AND_CARRY,
                    onClick = { onSelectChoice(RolloverChoice.EDIT_AND_CARRY) },
                    testTag = "rollover_choice_edit_${task.id}",
                )
                RolloverDecisionChip(
                    label = stringResource(R.string.rollover_action_mark_done),
                    icon = Icons.Outlined.Check,
                    selected = item.selectedChoice == RolloverChoice.MARK_DONE,
                    onClick = { onSelectChoice(RolloverChoice.MARK_DONE) },
                    testTag = "rollover_choice_done_${task.id}",
                )
                RolloverDecisionChip(
                    label = stringResource(R.string.rollover_action_cross_out),
                    icon = ImageVector.vectorResource(R.drawable.ic_strikethrough),
                    selected = item.selectedChoice == RolloverChoice.CROSS_OUT,
                    onClick = { onSelectChoice(RolloverChoice.CROSS_OUT) },
                    testTag = "rollover_choice_cross_${task.id}",
                )
            }

            // Inline Edit & Carry editor (title + optional target date)
            AnimatedVisibility(
                visible = item.selectedChoice == RolloverChoice.EDIT_AND_CARRY,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = item.editedTitle,
                        onValueChange = { updated -> onEditedTitleChange(updated.take(Task.MAX_TITLE_LENGTH)) },
                        label = { Text(stringResource(R.string.rollover_edit_label)) },
                        placeholder = { Text(stringResource(R.string.rollover_edit_placeholder)) },
                        isError = item.isEditBlankError,
                        supportingText = {
                            Text(
                                text =
                                    if (item.isEditBlankError) {
                                        stringResource(R.string.rollover_edit_error_blank)
                                    } else {
                                        stringResource(R.string.rollover_edit_helper)
                                    },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        singleLine = false,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colorScheme.primary,
                                unfocusedBorderColor = colorScheme.outlineVariant,
                                focusedContainerColor = colorScheme.surface,
                                unfocusedContainerColor = colorScheme.surface,
                            ),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("rollover_edit_input_${task.id}"),
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.rollover_edit_target_date_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                onClick = onOpenDatePicker,
                                shape = RoundedCornerShape(10.dp),
                                color =
                                    if (item.editedTargetDate != null) {
                                        colorScheme.surfaceContainer
                                    } else {
                                        colorScheme.surface
                                    },
                                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                                modifier =
                                    Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("rollover_edit_target_date_button_${task.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = ImageVector.vectorResource(R.drawable.ic_calendar_today),
                                        contentDescription = null,
                                        tint = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text =
                                            item.editedTargetDate?.let { date ->
                                                stringResource(
                                                    R.string.target_date_pill,
                                                    date.format(RolloverEditTargetDateFormatter.withLocale(locale)),
                                                )
                                            } ?: stringResource(R.string.target_date_add),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colorScheme.onSurface,
                                    )
                                }
                            }

                            if (item.editedTargetDate != null) {
                                IconButton(
                                    onClick = onClearTargetDate,
                                    modifier =
                                        Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("rollover_edit_clear_date_button_${task.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.action_clear_date),
                                        tint = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RolloverDecisionChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colorScheme = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        },
        shape = RoundedCornerShape(10.dp),
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = colorScheme.primaryContainer,
                selectedLabelColor = colorScheme.onPrimaryContainer,
                selectedLeadingIconColor = colorScheme.onPrimaryContainer,
                containerColor = colorScheme.surface,
                labelColor = colorScheme.onSurfaceVariant,
                iconColor = colorScheme.onSurfaceVariant,
            ),
        border =
            FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = colorScheme.outlineVariant,
                selectedBorderColor = colorScheme.primary.copy(alpha = 0.5f),
            ),
        modifier =
            Modifier
                .minimumInteractiveComponentSize()
                .testTag(testTag),
    )
}

@Composable
private fun RolloverTargetDatePill(
    targetDate: LocalDate,
    today: LocalDate,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isApproaching = !targetDate.isAfter(today.plusDays(7))
    val locale = Locale.getDefault()
    val formatted =
        remember(targetDate, locale) {
            targetDate.format(RolloverDateFormatter.withLocale(locale))
        }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isApproaching) colorScheme.tertiaryContainer else Color.Transparent,
        border = if (isApproaching) null else BorderStroke(1.dp, colorScheme.outlineVariant),
    ) {
        Text(
            text = stringResource(R.string.target_date_pill, formatted),
            style = MaterialTheme.typography.labelSmall,
            color = if (isApproaching) colorScheme.onTertiaryContainer else colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

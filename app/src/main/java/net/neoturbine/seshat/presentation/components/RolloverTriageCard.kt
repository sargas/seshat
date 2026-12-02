package net.neoturbine.seshat.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import net.neoturbine.seshat.presentation.rollover.RolloverChoice
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RolloverDateFormatter = DateTimeFormatter.ofPattern("MMM d")
private val RolloverEditTargetDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

/**
 * Stateless Monthly Reflection triage card displaying a prior-month open task, its context pills,
 * 4-way explicit decision chips, and an expandable inline Edit & Carry form.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RolloverTriageCard(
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

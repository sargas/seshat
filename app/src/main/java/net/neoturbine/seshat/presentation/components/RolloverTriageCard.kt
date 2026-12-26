package net.neoturbine.seshat.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.presentation.rollover.RolloverDraftChoice
import net.neoturbine.seshat.presentation.rollover.RolloverTriageItem
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens
import java.time.LocalDate

private enum class RolloverChipTone {
    FORWARD,
    RESOLVE,
}

private data class RolloverCardStyle(
    val previewStatus: TaskStatus,
    val isClosingOut: Boolean,
    val glyphColor: Color,
    val titleColor: Color,
    val titleWeight: FontWeight,
    val titleDecoration: TextDecoration,
    val containerColor: Color,
    val borderColor: Color,
)

/**
 * Stateless Monthly Reflection triage card displaying a prior-month open task, its context pills,
 * 4-way explicit decision chips, and an expandable inline Edit & Carry form.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RolloverTriageCard(
    item: RolloverTriageItem,
    today: LocalDate,
    onSelectChoice: (RolloverDraftChoice) -> Unit,
    onEditedTitleChange: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onClearTargetDate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val task = item.task
    val locale = LocalLocale.current.platformLocale
    val loggedLabel =
        remember(task.loggedDate, locale) {
            formatShortMonthDay(task.loggedDate, locale)
        }
    // Deliberately drop past target dates during monthly reflection so slipped dates do not shame the user.
    val upcomingTargetDate = task.targetDate?.takeUnless { it.isBefore(today) }
    val cardStyle = rolloverCardStyle(item)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardStyle.containerColor,
        border = BorderStroke(1.dp, cardStyle.borderColor),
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
            RolloverTaskTitleRow(task = task, style = cardStyle)
            RolloverContextPills(
                task = task,
                today = today,
                loggedLabel = loggedLabel,
                upcomingTargetDate = upcomingTargetDate,
                isResolved = cardStyle.isClosingOut,
            )
            RolloverChoiceRow(item = item, onSelectChoice = onSelectChoice)
            AnimatedVisibility(
                visible = item.selectedChoice == RolloverDraftChoice.EDIT_AND_CARRY,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                RolloverInlineEditor(
                    item = item,
                    onEditedTitleChange = onEditedTitleChange,
                    onOpenDatePicker = onOpenDatePicker,
                    onClearTargetDate = onClearTargetDate,
                )
            }
        }
    }
}

@Composable
private fun rolloverCardStyle(item: RolloverTriageItem): RolloverCardStyle {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors
    val choice = item.selectedChoice
    val isClosingOut = choice == RolloverDraftChoice.MARK_DONE || choice == RolloverDraftChoice.CROSS_OUT
    val isCarryingForward = choice == RolloverDraftChoice.CARRY_OVER || choice == RolloverDraftChoice.EDIT_AND_CARRY

    val previewStatus =
        when (choice) {
            null -> TaskStatus.OPEN
            RolloverDraftChoice.CARRY_OVER, RolloverDraftChoice.EDIT_AND_CARRY -> TaskStatus.MIGRATED
            RolloverDraftChoice.MARK_DONE -> TaskStatus.DONE
            RolloverDraftChoice.CROSS_OUT -> TaskStatus.CROSSED_OUT
        }

    val glyphColor by animateColorAsState(
        targetValue =
            when {
                isClosingOut -> extendedColors.resolvedInk
                isCarryingForward -> colorScheme.primary
                else -> colorScheme.onSurface
            },
        animationSpec = spring(stiffness = 500f),
        label = "rollover_glyph_color",
    )
    val titleColor by animateColorAsState(
        targetValue = if (isClosingOut) extendedColors.resolvedInk else colorScheme.onSurface,
        animationSpec = spring(stiffness = 500f),
        label = "rollover_title_color",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isClosingOut) colorScheme.surface else colorScheme.surfaceContainerLow,
        animationSpec = spring(stiffness = 500f),
        label = "rollover_card_container_color",
    )
    val borderColor by animateColorAsState(
        targetValue =
            when {
                isCarryingForward && item.isValidDecision -> colorScheme.primary.copy(alpha = 0.5f)
                isClosingOut -> extendedColors.resolvedOutline
                else -> colorScheme.outlineVariant.copy(alpha = 0.85f)
            },
        animationSpec = spring(stiffness = 500f),
        label = "rollover_card_border_color",
    )

    return RolloverCardStyle(
        previewStatus = previewStatus,
        isClosingOut = isClosingOut,
        glyphColor = glyphColor,
        titleColor = titleColor,
        titleWeight = if (isClosingOut) FontWeight.Normal else FontWeight.Medium,
        titleDecoration = if (isClosingOut) TextDecoration.LineThrough else TextDecoration.None,
        containerColor = containerColor,
        borderColor = borderColor,
    )
}

@Composable
private fun RolloverTaskTitleRow(
    task: Task,
    style: RolloverCardStyle,
) {
    val titleStyle = MaterialTheme.typography.bodyLarge
    val firstLineHeight = with(LocalDensity.current) { titleStyle.lineHeight.toDp() }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .widthIn(min = 20.dp)
                    .height(firstLineHeight)
                    .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            TaskBulletGlyph(
                status = style.previewStatus,
                color = style.glyphColor,
                showMigratedChevron = true,
                modifier =
                    Modifier
                        .wrapContentHeight(unbounded = true)
                        .testTag("rollover_task_glyph_${task.id}"),
            )
        }
        Text(
            text = task.title,
            style =
                titleStyle.copy(
                    fontWeight = style.titleWeight,
                    textDecoration = style.titleDecoration,
                ),
            color = style.titleColor,
            modifier =
                Modifier
                    .weight(1f)
                    .testTag("rollover_task_title_${task.id}"),
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun RolloverContextPills(
    task: Task,
    today: LocalDate,
    loggedLabel: String,
    upcomingTargetDate: LocalDate?,
    isResolved: Boolean,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors
    val metadataTextColor = if (isResolved) extendedColors.resolvedInk else colorScheme.onSurfaceVariant
    val historyContainerColor =
        if (isResolved) extendedColors.resolvedContainer else colorScheme.surfaceContainerHigh
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.rollover_logged_date, loggedLabel),
            style = MaterialTheme.typography.labelSmall,
            color = metadataTextColor,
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
                color = historyContainerColor,
                modifier = Modifier.testTag("rollover_history_badge_${task.id}"),
            ) {
                Text(
                    text = historyLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = metadataTextColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        upcomingTargetDate?.let { targetDate ->
            TargetDatePill(
                targetDate = targetDate,
                today = today,
                isResolved = isResolved,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun RolloverChoiceRow(
    item: RolloverTriageItem,
    onSelectChoice: (RolloverDraftChoice) -> Unit,
) {
    val taskId = item.task.id
    FlowRow(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RolloverDecisionChip(
            label = stringResource(R.string.rollover_action_carry_over),
            icon = Icons.AutoMirrored.Outlined.ArrowForward,
            selected = item.selectedChoice == RolloverDraftChoice.CARRY_OVER,
            tone = RolloverChipTone.FORWARD,
            onClick = { onSelectChoice(RolloverDraftChoice.CARRY_OVER) },
            testTag = "rollover_choice_carry_$taskId",
        )
        RolloverDecisionChip(
            label = stringResource(R.string.rollover_action_edit_carry),
            icon = Icons.Outlined.Edit,
            selected = item.selectedChoice == RolloverDraftChoice.EDIT_AND_CARRY,
            tone = RolloverChipTone.FORWARD,
            onClick = { onSelectChoice(RolloverDraftChoice.EDIT_AND_CARRY) },
            testTag = "rollover_choice_edit_$taskId",
        )
        RolloverDecisionChip(
            label = stringResource(R.string.rollover_action_mark_done),
            icon = Icons.Outlined.Check,
            selected = item.selectedChoice == RolloverDraftChoice.MARK_DONE,
            tone = RolloverChipTone.RESOLVE,
            onClick = { onSelectChoice(RolloverDraftChoice.MARK_DONE) },
            testTag = "rollover_choice_done_$taskId",
        )
        RolloverDecisionChip(
            label = stringResource(R.string.rollover_action_cross_out),
            icon = ImageVector.vectorResource(R.drawable.ic_strikethrough),
            selected = item.selectedChoice == RolloverDraftChoice.CROSS_OUT,
            tone = RolloverChipTone.RESOLVE,
            onClick = { onSelectChoice(RolloverDraftChoice.CROSS_OUT) },
            testTag = "rollover_choice_cross_$taskId",
        )
    }
}

@Composable
private fun RolloverInlineEditor(
    item: RolloverTriageItem,
    onEditedTitleChange: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onClearTargetDate: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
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
                    unfocusedBorderColor = colorScheme.outline,
                    focusedContainerColor = colorScheme.surface,
                    unfocusedContainerColor = colorScheme.surface,
                ),
            modifier = Modifier.fillMaxWidth().testTag("rollover_edit_input_${item.task.id}"),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.rollover_edit_target_date_label),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
            )
            TargetDateSelectorRow(
                targetDate = item.editedTargetDate,
                onOpenDatePicker = onOpenDatePicker,
                onClearTargetDate = onClearTargetDate,
                dateButtonTestTag = "rollover_edit_target_date_button_${item.task.id}",
                clearButtonTestTag = "rollover_edit_clear_date_button_${item.task.id}",
            )
        }
    }
}

@Composable
private fun RolloverDecisionChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    tone: RolloverChipTone,
    onClick: () -> Unit,
    testTag: String,
) {
    val colorScheme = MaterialTheme.colorScheme
    val selectedContainerColor =
        when (tone) {
            RolloverChipTone.FORWARD -> colorScheme.primaryContainer
            RolloverChipTone.RESOLVE -> colorScheme.secondaryContainer
        }
    val selectedContentColor =
        when (tone) {
            RolloverChipTone.FORWARD -> colorScheme.onPrimaryContainer
            RolloverChipTone.RESOLVE -> colorScheme.onSecondaryContainer
        }
    val selectedBorderColor =
        when (tone) {
            RolloverChipTone.FORWARD -> colorScheme.primary
            RolloverChipTone.RESOLVE -> colorScheme.secondary
        }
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
                selectedContainerColor = selectedContainerColor,
                selectedLabelColor = selectedContentColor,
                selectedLeadingIconColor = selectedContentColor,
                containerColor = colorScheme.surface,
                labelColor = colorScheme.onSurfaceVariant,
                iconColor = colorScheme.onSurfaceVariant,
            ),
        border =
            FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = colorScheme.outline,
                selectedBorderColor = selectedBorderColor,
            ),
        modifier =
            Modifier
                .minimumInteractiveComponentSize()
                .testTag(testTag),
    )
}

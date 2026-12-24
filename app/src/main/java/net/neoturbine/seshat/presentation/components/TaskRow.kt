package net.neoturbine.seshat.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.ui.theme.SeshatThemeTokens
import java.time.LocalDate

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun TaskRow(
    task: Task,
    today: LocalDate,
    onToggleComplete: () -> Unit,
    onEditClick: () -> Unit,
    onToggleCrossOut: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember(task.id) { mutableStateOf(false) }
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = SeshatThemeTokens.extendedColors
    val inkColor by animateColorAsState(
        targetValue = if (task.isOpen) colorScheme.onSurface else extendedColors.resolvedInk,
        animationSpec = spring(stiffness = 500f),
        label = "task_ink_color",
    )
    val labels = taskRowAccessibilityLabels(task)
    val isToggleable = task.status.isToggleable()
    val isCrossedOut = task.status == TaskStatus.CROSSED_OUT
    val firstLineHeight =
        with(LocalDensity.current) {
            MaterialTheme.typography.bodyLarge.lineHeight
                .toDp()
        }
    val controlHeight = maxOf(48.dp, firstLineHeight)
    val textTopPadding = (controlHeight - firstLineHeight) / 2
    val rowCustomActions =
        remember(isToggleable, labels, onEditClick, onToggleCrossOut, onDelete) {
            taskRowCustomActions(isToggleable, labels, onEditClick, onToggleCrossOut, onDelete)
        }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    stateDescription = labels.taskStateDescription
                    if (isToggleable) {
                        role = Role.Checkbox
                        toggleableState =
                            if (task.status == TaskStatus.DONE) ToggleableState.On else ToggleableState.Off
                        onClick(label = labels.toggleActionLabel) {
                            onToggleComplete()
                            true
                        }
                    } else {
                        role = Role.Button
                    }
                    customActions = rowCustomActions
                }.combinedClickable(
                    onClickLabel = labels.editActionLabel,
                    onClick = onEditClick,
                    onLongClickLabel = labels.moreOptionsLabel,
                    onLongClick = { menuExpanded = true },
                ).padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                .testTag("task_row_${task.id}"),
        verticalAlignment = Alignment.Top,
    ) {
        TaskGlyphButton(
            task = task,
            inkColor = inkColor,
            onToggleComplete = onToggleComplete,
            onShowMenu = { menuExpanded = true },
            modifier = Modifier.height(controlHeight),
        )
        TaskDetails(
            task = task,
            today = today,
            inkColor = inkColor,
            modifier = Modifier.weight(1f).padding(top = textTopPadding, bottom = 10.dp, end = 4.dp),
        )
        TaskActionsMenu(
            task = task,
            expanded = menuExpanded,
            isCrossedOut = isCrossedOut,
            onExpandedChange = { menuExpanded = it },
            onEdit = onEditClick,
            onToggleCrossOut = onToggleCrossOut,
            onDelete = onDelete,
            modifier = Modifier.height(controlHeight),
        )
    }
}

private data class TaskRowAccessibilityLabels(
    val taskStateDescription: String,
    val editActionLabel: String,
    val moreOptionsLabel: String,
    val toggleActionLabel: String,
    val crossOutActionLabel: String,
    val deleteActionLabel: String,
)

@Composable
private fun taskRowAccessibilityLabels(task: Task): TaskRowAccessibilityLabels {
    val isCrossedOut = task.status == TaskStatus.CROSSED_OUT
    return TaskRowAccessibilityLabels(
        taskStateDescription =
            when (task.status) {
                TaskStatus.OPEN -> stringResource(R.string.task_state_open)
                TaskStatus.DONE -> stringResource(R.string.task_state_done)
                TaskStatus.CROSSED_OUT, TaskStatus.MIGRATED -> stringResource(R.string.task_state_crossed_out)
            },
        editActionLabel = stringResource(R.string.action_edit),
        moreOptionsLabel = stringResource(R.string.task_action_more_options),
        toggleActionLabel =
            stringResource(
                if (task.status == TaskStatus.DONE) R.string.task_action_reopen else R.string.task_action_mark_done,
            ),
        crossOutActionLabel =
            stringResource(
                if (isCrossedOut) R.string.action_restore else R.string.action_cross_out,
            ),
        deleteActionLabel = stringResource(R.string.action_delete),
    )
}

private fun TaskStatus.isToggleable(): Boolean = this == TaskStatus.OPEN || this == TaskStatus.DONE

private fun taskRowCustomActions(
    isToggleable: Boolean,
    labels: TaskRowAccessibilityLabels,
    onEditClick: () -> Unit,
    onToggleCrossOut: () -> Unit,
    onDelete: () -> Unit,
): List<CustomAccessibilityAction> =
    buildList {
        if (isToggleable) {
            add(
                CustomAccessibilityAction(label = labels.editActionLabel) {
                    onEditClick()
                    true
                },
            )
        }
        add(
            CustomAccessibilityAction(label = labels.crossOutActionLabel) {
                onToggleCrossOut()
                true
            },
        )
        add(
            CustomAccessibilityAction(label = labels.deleteActionLabel) {
                onDelete()
                true
            },
        )
    }

@Composable
private fun TaskGlyphButton(
    task: Task,
    inkColor: androidx.compose.ui.graphics.Color,
    onToggleComplete: () -> Unit,
    onShowMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TouchOnlyIconTarget(
        onClick = {
            if (task.status == TaskStatus.CROSSED_OUT) onShowMenu() else onToggleComplete()
        },
        modifier = modifier.testTag("task_glyph_${task.id}"),
    ) {
        TaskBulletGlyph(
            status = task.status,
            color = inkColor,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun TouchOnlyIconTarget(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier.clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .minimumInteractiveComponentSize()
                    .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(bounded = false, radius = 20.dp),
                        onClick = onClick,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskDetails(
    task: Task,
    today: LocalDate,
    inkColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = task.title,
            style =
                MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (task.isOpen) FontWeight.Medium else FontWeight.Normal,
                    textDecoration = if (task.isResolved) TextDecoration.LineThrough else TextDecoration.None,
                ),
            color = inkColor,
            modifier = Modifier.testTag("task_title_${task.id}"),
        )
        if (task.targetDate != null || task.carryoverCount >= 1) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                task.targetDate?.let { targetDate ->
                    TargetDatePill(
                        targetDate = targetDate,
                        today = today,
                        isResolved = task.isResolved,
                        modifier = Modifier.testTag("target_date_pill_${task.id}"),
                    )
                }
                if (task.carryoverCount >= 1) {
                    CarryoverPill(carryoverCount = task.carryoverCount, isResolved = task.isResolved)
                }
            }
        }
    }
}

@Composable
private fun TaskActionsMenu(
    task: Task,
    expanded: Boolean,
    isCrossedOut: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onToggleCrossOut: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val error = MaterialTheme.colorScheme.error
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        TaskMenuButton(task = task, onClick = { onExpandedChange(true) })
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_edit)) },
                leadingIcon = {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    onExpandedChange(false)
                    onEdit()
                },
                modifier = Modifier.testTag("menu_edit_${task.id}"),
            )
            DropdownMenuItem(
                text = {
                    Text(stringResource(if (isCrossedOut) R.string.action_restore else R.string.action_cross_out))
                },
                leadingIcon = {
                    Icon(
                        imageVector =
                            ImageVector.vectorResource(
                                if (isCrossedOut) R.drawable.ic_undo else R.drawable.ic_strikethrough,
                            ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    onExpandedChange(false)
                    onToggleCrossOut()
                },
                modifier = Modifier.testTag("menu_cross_out_${task.id}"),
            )
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.action_delete), color = error) },
                leadingIcon = {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_delete_outline),
                        contentDescription = null,
                        tint = error,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    onExpandedChange(false)
                    onDelete()
                },
                modifier = Modifier.testTag("menu_delete_${task.id}"),
            )
        }
    }
}

@Composable
private fun TaskMenuButton(
    task: Task,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extendedColors = SeshatThemeTokens.extendedColors
    TouchOnlyIconTarget(
        onClick = onClick,
        modifier = modifier.testTag("task_menu_${task.id}"),
    ) {
        Icon(
            imageVector = Icons.Outlined.MoreVert,
            contentDescription = null,
            tint = if (task.isOpen) extendedColors.mutedActionIcon else extendedColors.resolvedInk,
            modifier = Modifier.size(18.dp),
        )
    }
}

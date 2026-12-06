package net.neoturbine.seshat.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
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
    val resolvedColor = extendedColors.resolvedInk

    val inkColor by animateColorAsState(
        targetValue = if (task.isOpen) colorScheme.onSurface else resolvedColor,
        animationSpec = spring(stiffness = 500f),
        label = "task_ink_color",
    )

    val glyphContentDescription =
        when (task.status) {
            TaskStatus.OPEN -> {
                stringResource(R.string.task_mark_done_cd, task.title)
            }

            TaskStatus.DONE -> {
                stringResource(R.string.task_reopen_cd, task.title)
            }

            TaskStatus.CROSSED_OUT, TaskStatus.MIGRATED -> {
                stringResource(R.string.task_crossed_out_cd, task.title)
            }
        }

    val isToggleable = task.status == TaskStatus.OPEN || task.status == TaskStatus.DONE
    val isCrossedOut = task.status == TaskStatus.CROSSED_OUT
    val taskStateDescription =
        when (task.status) {
            TaskStatus.OPEN -> stringResource(R.string.task_state_open)
            TaskStatus.DONE -> stringResource(R.string.task_state_done)
            TaskStatus.CROSSED_OUT, TaskStatus.MIGRATED -> stringResource(R.string.task_state_crossed_out)
        }
    val editActionLabel = stringResource(R.string.action_edit)
    val moreOptionsLabel = stringResource(R.string.task_action_more_options)
    val toggleActionLabel =
        stringResource(
            if (task.status == TaskStatus.DONE) R.string.task_action_reopen else R.string.task_action_mark_done,
        )
    val crossOutActionLabel =
        stringResource(
            if (isCrossedOut) R.string.action_restore else R.string.action_cross_out,
        )
    val deleteActionLabel = stringResource(R.string.action_delete)

    val rowCustomActions =
        buildList {
            if (isToggleable) {
                add(
                    CustomAccessibilityAction(label = toggleActionLabel) {
                        onToggleComplete()
                        true
                    },
                )
            }
            add(
                CustomAccessibilityAction(label = crossOutActionLabel) {
                    onToggleCrossOut()
                    true
                },
            )
            add(
                CustomAccessibilityAction(label = deleteActionLabel) {
                    onDelete()
                    true
                },
            )
        }

    val textDecoration =
        if (task.isResolved) {
            TextDecoration.LineThrough
        } else {
            TextDecoration.None
        }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = editActionLabel,
                    onClick = onEditClick,
                    onLongClickLabel = moreOptionsLabel,
                    onLongClick = { menuExpanded = true },
                ).semantics {
                    stateDescription = taskStateDescription
                    customActions = rowCustomActions
                }.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                .testTag("task_row_${task.id}"),
        verticalAlignment = Alignment.Top,
    ) {
        // Dedicated 48dp bullet glyph touch target
        IconButton(
            onClick = {
                if (isCrossedOut) {
                    menuExpanded = true
                } else {
                    onToggleComplete()
                }
            },
            modifier =
                Modifier
                    .minimumInteractiveComponentSize()
                    .semantics {
                        contentDescription = glyphContentDescription
                        stateDescription = taskStateDescription
                        if (isToggleable) {
                            role = Role.Checkbox
                            toggleableState =
                                if (task.status == TaskStatus.DONE) {
                                    ToggleableState.On
                                } else {
                                    ToggleableState.Off
                                }
                        } else {
                            role = Role.Button
                        }
                    }.testTag("task_glyph_${task.id}"),
        ) {
            TaskBulletGlyph(
                status = task.status,
                color = inkColor,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(top = 12.dp, bottom = 10.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = task.title,
                style =
                    MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (task.isOpen) FontWeight.Medium else FontWeight.Normal,
                        textDecoration = textDecoration,
                    ),
                color = inkColor,
                modifier = Modifier.testTag("task_title_${task.id}"),
            )

            val hasMetadata = task.targetDate != null || task.carryoverCount >= 1
            if (hasMetadata) {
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
                        CarryoverPill(
                            carryoverCount = task.carryoverCount,
                            isResolved = task.isResolved,
                        )
                    }
                }
            }
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("task_menu_${task.id}"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.task_more_actions_cd, task.title),
                    tint =
                        if (task.isOpen) {
                            extendedColors.mutedActionIcon
                        } else {
                            extendedColors.resolvedInk
                        },
                    modifier = Modifier.size(18.dp),
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_edit)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onEditClick()
                    },
                    modifier = Modifier.testTag("menu_edit_${task.id}"),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (isCrossedOut) R.string.action_restore else R.string.action_cross_out,
                            ),
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector =
                                ImageVector.vectorResource(
                                    if (isCrossedOut) {
                                        R.drawable.ic_undo
                                    } else {
                                        R.drawable.ic_strikethrough
                                    },
                                ),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleCrossOut()
                    },
                    modifier = Modifier.testTag("menu_cross_out_${task.id}"),
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.action_delete),
                            color = colorScheme.error,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_delete_outline),
                            contentDescription = null,
                            tint = colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    },
                    modifier = Modifier.testTag("menu_delete_${task.id}"),
                )
            }
        }
    }
}

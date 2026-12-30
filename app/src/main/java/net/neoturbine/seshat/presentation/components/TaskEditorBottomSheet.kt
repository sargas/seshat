package net.neoturbine.seshat.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.presentation.adaptive.LARGE_FONT_SCALE_THRESHOLD
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorBottomSheet(
    task: Task,
    onDismiss: () -> Unit,
    onSave: (newTitle: String, targetDate: LocalDate?) -> Unit,
    onToggleCrossOut: () -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    var titleDraft by rememberSaveable(task.id) { mutableStateOf(task.title) }
    var targetDateDraft by rememberSaveable(task.id) { mutableStateOf(task.targetDate) }
    var showDatePicker by rememberSaveable(task.id) { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val loggedDateLabel = rememberFormattedFullDayDate(task.loggedDate)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        containerColor = colorScheme.surfaceContainerLow,
        contentColor = colorScheme.onSurface,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 24.dp),
        ) {
            TaskEditorHeader(loggedDateLabel = loggedDateLabel)
            Spacer(modifier = Modifier.height(16.dp))
            TaskTitleField(
                title = titleDraft,
                onTitleChange = { titleDraft = it.take(Task.MAX_TITLE_LENGTH) },
            )
            Spacer(modifier = Modifier.height(16.dp))
            TargetDateSelectorRow(
                targetDate = targetDateDraft,
                onOpenDatePicker = { showDatePicker = true },
                onClearTargetDate = { targetDateDraft = null },
                dateButtonTestTag = "editor_target_date_button",
                clearButtonTestTag = "editor_clear_date_button",
            )
            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(16.dp))
            TaskEditorLifecycleActions(
                isCrossedOut = task.status == TaskStatus.CROSSED_OUT,
                isLargeFont = isLargeFont,
                onToggleCrossOut = onToggleCrossOut,
                onDelete = onDelete,
            )
            Spacer(modifier = Modifier.height(16.dp))
            TaskEditorSaveActions(
                canSave = titleDraft.trim().isNotEmpty(),
                onDismiss = onDismiss,
                onSave = { onSave(titleDraft, targetDateDraft) },
            )
        }
    }

    if (showDatePicker) {
        TargetDatePickerDialog(
            initialSelectedDate = targetDateDraft,
            onSelectDate = { targetDateDraft = it },
            onDismiss = { showDatePicker = false },
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun TaskEditorHeader(loggedDateLabel: String) {
    val colorScheme = MaterialTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.editor_sheet_title),
            style = MaterialTheme.typography.titleLarge,
            color = colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }.testTag("editor_sheet_title"),
        )
        Text(
            text = stringResource(R.string.task_logged_on, loggedDateLabel),
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TaskTitleField(
    title: String,
    onTitleChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = title,
        onValueChange = onTitleChange,
        label = { Text(stringResource(R.string.task_title_label)) },
        placeholder = { Text(stringResource(R.string.editor_title_placeholder)) },
        minLines = 2,
        maxLines = 5,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("editor_title_input"),
    )
}

@Composable
private fun TaskEditorLifecycleActions(
    isCrossedOut: Boolean,
    isLargeFont: Boolean,
    onToggleCrossOut: () -> Unit,
    onDelete: () -> Unit,
) {
    val crossOutAction = crossOutActionSpec(isCrossedOut)
    val crossOutLabel = stringResource(crossOutAction.labelRes)
    val deleteLabel = stringResource(R.string.action_delete)
    if (isLargeFont) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EditorLifecycleButton(
                label = crossOutLabel,
                iconRes = crossOutAction.iconRes,
                testTag = "editor_cross_out_button",
                onClick = onToggleCrossOut,
                modifier = Modifier.fillMaxWidth(),
            )
            EditorLifecycleButton(
                label = deleteLabel,
                iconRes = R.drawable.ic_delete_outline,
                testTag = "editor_delete_button",
                onClick = onDelete,
                modifier = Modifier.fillMaxWidth(),
                isDestructive = true,
            )
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorLifecycleButton(
                label = crossOutLabel,
                iconRes = crossOutAction.iconRes,
                testTag = "editor_cross_out_button",
                onClick = onToggleCrossOut,
                modifier = Modifier.weight(1f),
            )
            EditorLifecycleButton(
                label = deleteLabel,
                iconRes = R.drawable.ic_delete_outline,
                testTag = "editor_delete_button",
                onClick = onDelete,
                modifier = Modifier.weight(1f),
                isDestructive = true,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun TaskEditorSaveActions(
    canSave: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("editor_cancel_button"),
        ) {
            Text(stringResource(R.string.action_cancel))
        }
        Button(
            onClick = onSave,
            enabled = canSave,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.minimumInteractiveComponentSize().testTag("editor_save_button"),
        ) {
            Text(stringResource(R.string.action_save))
        }
    }
}

@Composable
private fun EditorLifecycleButton(
    label: String,
    @DrawableRes iconRes: Int,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
) {
    val colorScheme = MaterialTheme.colorScheme
    val borderColor = if (isDestructive) colorScheme.error else colorScheme.outline
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .testTag(testTag),
    ) {
        Icon(
            imageVector = ImageVector.vectorResource(iconRes),
            contentDescription = null,
            tint = if (isDestructive) colorScheme.error else LocalContentColor.current,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isDestructive) colorScheme.error else Color.Unspecified,
        )
    }
}

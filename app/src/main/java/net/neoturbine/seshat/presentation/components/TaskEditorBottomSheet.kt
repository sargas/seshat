package net.neoturbine.seshat.presentation.components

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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val LARGE_FONT_SCALE_THRESHOLD = 1.5f

private val NullableLocalDateSaver: Saver<LocalDate?, String> =
    Saver(
        save = { date -> date?.toString().orEmpty() },
        restore = { raw -> raw.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } },
    )

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorBottomSheet(
    task: Task,
    onDismiss: () -> Unit,
    onSave: (newTitle: String, targetDate: LocalDate?) -> Unit,
    onToggleCrossOut: () -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var titleDraft by rememberSaveable(task.id) { mutableStateOf(task.title) }
    var targetDateDraft by rememberSaveable(task.id, stateSaver = NullableLocalDateSaver) {
        mutableStateOf(task.targetDate)
    }
    var showDatePicker by rememberSaveable(task.id) { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val locale = LocalLocale.current.platformLocale
    val loggedDateLabel =
        remember(task.loggedDate, locale) {
            task.loggedDate.format(FullDayDateFormatter.withLocale(locale))
        }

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
            TaskEditorForm(
                task = task,
                state = TaskEditorFormState(titleDraft, targetDateDraft, loggedDateLabel, isLargeFont),
                actions =
                    TaskEditorActions(
                        onTitleChange = { titleDraft = it.take(Task.MAX_TITLE_LENGTH) },
                        onOpenDatePicker = { showDatePicker = true },
                        onClearTargetDate = { targetDateDraft = null },
                        onDismiss = onDismiss,
                        onSave = onSave,
                        onToggleCrossOut = onToggleCrossOut,
                        onDelete = onDelete,
                    ),
            )
        }
    }

    if (showDatePicker) {
        TaskEditorDatePicker(
            targetDate = targetDateDraft,
            onSelectDate = { targetDateDraft = it },
            onDismiss = { showDatePicker = false },
        )
    }
}

private data class TaskEditorFormState(
    val titleDraft: String,
    val targetDateDraft: LocalDate?,
    val loggedDateLabel: String,
    val isLargeFont: Boolean,
)

private data class TaskEditorActions(
    val onTitleChange: (String) -> Unit,
    val onOpenDatePicker: () -> Unit,
    val onClearTargetDate: () -> Unit,
    val onDismiss: () -> Unit,
    val onSave: (String, LocalDate?) -> Unit,
    val onToggleCrossOut: () -> Unit,
    val onDelete: () -> Unit,
)

@Composable
private fun TaskEditorForm(
    task: Task,
    state: TaskEditorFormState,
    actions: TaskEditorActions,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column {
        TaskEditorHeader(loggedDateLabel = state.loggedDateLabel)
        Spacer(modifier = Modifier.height(16.dp))
        TaskTitleField(title = state.titleDraft, onTitleChange = actions.onTitleChange)
        Spacer(modifier = Modifier.height(16.dp))
        TargetDateSelectorRow(
            targetDate = state.targetDateDraft,
            onOpenDatePicker = actions.onOpenDatePicker,
            onClearTargetDate = actions.onClearTargetDate,
            dateButtonTestTag = "editor_target_date_button",
            clearButtonTestTag = "editor_clear_date_button",
        )
        Spacer(modifier = Modifier.height(20.dp))
        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.6f))
        Spacer(modifier = Modifier.height(16.dp))
        TaskEditorLifecycleActions(task = task, isLargeFont = state.isLargeFont, actions = actions)
        Spacer(modifier = Modifier.height(16.dp))
        TaskEditorSaveActions(
            canSave = state.titleDraft.trim().isNotEmpty(),
            onDismiss = actions.onDismiss,
            onSave = { actions.onSave(state.titleDraft, state.targetDateDraft) },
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
            text = stringResource(R.string.editor_logged_on, loggedDateLabel),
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
        label = { Text(stringResource(R.string.editor_title_label)) },
        placeholder = { Text(stringResource(R.string.editor_title_placeholder)) },
        minLines = 2,
        maxLines = 5,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("editor_title_input"),
    )
}

@Composable
private fun TaskEditorLifecycleActions(
    task: Task,
    isLargeFont: Boolean,
    actions: TaskEditorActions,
) {
    val isCrossedOut = task.status == TaskStatus.CROSSED_OUT
    if (isLargeFont) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EditorCrossOutButton(isCrossedOut, actions.onToggleCrossOut, Modifier.fillMaxWidth())
            EditorDeleteButton(actions.onDelete, Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorCrossOutButton(isCrossedOut, actions.onToggleCrossOut, Modifier.weight(1f))
            EditorDeleteButton(actions.onDelete, Modifier.weight(1f))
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
@OptIn(ExperimentalMaterial3Api::class)
private fun TaskEditorDatePicker(
    targetDate: LocalDate?,
    onSelectDate: (LocalDate?) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialMillis = targetDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    onSelectDate(
                        datePickerState.selectedDateMillis?.let { millis ->
                            Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        },
                    )
                    onDismiss()
                },
                modifier = Modifier.testTag("date_picker_confirm_button"),
            ) {
                Text(stringResource(R.string.target_date_picker_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("date_picker_cancel_button")) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    ) {
        DatePicker(state = datePickerState)
    }
}

@Composable
private fun EditorCrossOutButton(
    isCrossedOut: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colorScheme.outline),
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .testTag("editor_cross_out_button"),
    ) {
        Icon(
            imageVector =
                ImageVector.vectorResource(
                    if (isCrossedOut) R.drawable.ic_undo else R.drawable.ic_strikethrough,
                ),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text =
                stringResource(
                    if (isCrossedOut) R.string.action_restore else R.string.action_cross_out,
                ),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun EditorDeleteButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colorScheme.error),
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .testTag("editor_delete_button"),
    ) {
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.ic_delete_outline),
            contentDescription = null,
            tint = colorScheme.error,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.action_delete),
            style = MaterialTheme.typography.labelLarge,
            color = colorScheme.error,
        )
    }
}

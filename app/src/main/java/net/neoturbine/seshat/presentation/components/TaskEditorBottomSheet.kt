package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SheetDateFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
private val TargetChipDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

private val NullableLocalDateSaver: Saver<LocalDate?, String> =
    Saver(
        save = { date -> date?.toString().orEmpty() },
        restore = { raw -> raw.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } },
    )

@OptIn(ExperimentalMaterial3Api::class)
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

    val canSave = titleDraft.trim().isNotEmpty()
    val colorScheme = MaterialTheme.colorScheme
    val locale = Locale.getDefault()
    val loggedDateLabel =
        remember(task.loggedDate, locale) {
            task.loggedDate.format(SheetDateFormatter.withLocale(locale))
        }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colorScheme.surfaceContainerLow,
        contentColor = colorScheme.onSurface,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.editor_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.editor_logged_on, loggedDateLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = titleDraft,
                onValueChange = { titleDraft = it.take(Task.MAX_TITLE_LENGTH) },
                label = { Text(stringResource(R.string.editor_title_label)) },
                placeholder = { Text(stringResource(R.string.editor_title_placeholder)) },
                minLines = 2,
                maxLines = 5,
                shape = RoundedCornerShape(12.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("editor_title_input"),
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Optional target date selector + clear affordance
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(10.dp),
                    color =
                        if (targetDateDraft != null) {
                            colorScheme.surfaceContainer
                        } else {
                            colorScheme.surface
                        },
                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                    modifier = Modifier.testTag("editor_target_date_button"),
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
                                targetDateDraft?.let { date ->
                                    stringResource(
                                        R.string.target_date_pill,
                                        date.format(TargetChipDateFormatter.withLocale(locale)),
                                    )
                                } ?: stringResource(R.string.target_date_add),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurface,
                        )
                    }
                }

                if (targetDateDraft != null) {
                    IconButton(
                        onClick = { targetDateDraft = null },
                        modifier = Modifier.testTag("editor_clear_date_button"),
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

            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(16.dp))

            // Secondary lifecycle actions (Cross Out / Restore & Delete)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val isCrossedOut = task.status == TaskStatus.CROSSED_OUT
                OutlinedButton(
                    onClick = onToggleCrossOut,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                    modifier =
                        Modifier
                            .weight(1f)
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

                OutlinedButton(
                    onClick = onDelete,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.45f)),
                    modifier =
                        Modifier
                            .weight(1f)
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

            Spacer(modifier = Modifier.height(16.dp))

            // Primary Save / Cancel row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("editor_cancel_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onSave(titleDraft, targetDateDraft) },
                    enabled = canSave,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("editor_save_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis =
            targetDateDraft
                ?.atStartOfDay(ZoneOffset.UTC)
                ?.toInstant()
                ?.toEpochMilli()
        val datePickerState =
            rememberDatePickerState(
                initialSelectedDateMillis = initialMillis,
            )

        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        targetDateDraft =
                            selectedMillis?.let { millis ->
                                Instant
                                    .ofEpochMilli(millis)
                                    .atZone(ZoneOffset.UTC)
                                    .toLocalDate()
                            }
                        showDatePicker = false
                    },
                    modifier = Modifier.testTag("date_picker_confirm_button"),
                ) {
                    Text(stringResource(R.string.target_date_picker_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.testTag("date_picker_cancel_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

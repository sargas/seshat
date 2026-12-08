package net.neoturbine.seshat.presentation.components

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import net.neoturbine.seshat.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetDatePickerDialog(
    initialSelectedDate: LocalDate?,
    onSelectDate: (LocalDate?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialDisplayedDate: LocalDate? = null,
    confirmButtonTestTag: String = "date_picker_confirm_button",
    cancelButtonTestTag: String = "date_picker_cancel_button",
) {
    val initialSelectedMillis =
        initialSelectedDate
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
    val initialDisplayedMonthMillis =
        (initialSelectedDate ?: initialDisplayedDate)
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
    val datePickerState =
        rememberDatePickerState(
            initialSelectedDateMillis = initialSelectedMillis,
            initialDisplayedMonthMillis = initialDisplayedMonthMillis,
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        confirmButton = {
            TextButton(
                onClick = {
                    val selectedDate =
                        datePickerState.selectedDateMillis?.let { millis ->
                            Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                    onSelectDate(selectedDate)
                    onDismiss()
                },
                modifier = Modifier.testTag(confirmButtonTestTag),
            ) {
                Text(stringResource(R.string.target_date_picker_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(cancelButtonTestTag),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    ) {
        DatePicker(state = datePickerState)
    }
}

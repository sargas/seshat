package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.then
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.Task

@Composable
fun QuickCaptureBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canSubmit = value.trim().isNotEmpty()
    val colorScheme = MaterialTheme.colorScheme
    val placeholderText = stringResource(R.string.quick_capture_placeholder)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.surfaceContainerLow,
        border =
            BorderStroke(
                width = 1.dp,
                color =
                    if (canSubmit) {
                        colorScheme.primary
                    } else {
                        colorScheme.outline
                    },
            ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuickCaptureBullet(canSubmit)

            QuickCaptureTextField(
                value = value,
                onValueChange = onValueChange,
                canSubmit = canSubmit,
                onSubmit = onSubmit,
                placeholderText = placeholderText,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )

            QuickCaptureSubmitButton(canSubmit, onSubmit)
        }
    }
}

@Composable
private fun QuickCaptureTextField(
    value: String,
    onValueChange: (String) -> Unit,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    placeholderText: String,
    modifier: Modifier = Modifier,
) {
    val textFieldState = rememberTextFieldState(initialText = value.take(Task.MAX_TITLE_LENGTH))
    val currentOnValueChange = rememberUpdatedState(onValueChange)
    val inputTransformation =
        remember {
            InputTransformation.maxLengthTrim(Task.MAX_TITLE_LENGTH).then(
                InputTransformation { currentOnValueChange.value(asCharSequence().toString()) },
            )
        }
    SideEffect {
        val nextValue = value.take(Task.MAX_TITLE_LENGTH)
        if (textFieldState.text.toString() != nextValue) {
            textFieldState.setTextAndPlaceCursorAtEnd(nextValue)
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    BasicTextField(
        state = textFieldState,
        inputTransformation = inputTransformation,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle =
            MaterialTheme.typography.bodyLarge.copy(
                color = colorScheme.onSurface,
            ),
        cursorBrush = SolidColor(colorScheme.primary),
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done,
            ),
        onKeyboardAction = { if (canSubmit) onSubmit() },
        modifier = modifier.semantics { contentDescription = placeholderText }.testTag("quick_capture_input"),
        decorator = { innerTextField ->
            if (textFieldState.text.isEmpty()) {
                Text(
                    text = placeholderText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            innerTextField()
        },
    )
}

@Composable
private fun QuickCaptureBullet(canSubmit: Boolean) {
    val colorScheme = MaterialTheme.colorScheme
    Text(
        text = "•",
        style = MaterialTheme.typography.titleLarge,
        color = if (canSubmit) colorScheme.primary else colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(end = 12.dp).clearAndSetSemantics {},
    )
}

@Composable
private fun QuickCaptureSubmitButton(
    canSubmit: Boolean,
    onSubmit: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    IconButton(
        onClick = onSubmit,
        enabled = canSubmit,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("quick_capture_submit_button"),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = stringResource(R.string.quick_capture_submit_cd),
            tint = if (canSubmit) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.size(20.dp),
        )
    }
}

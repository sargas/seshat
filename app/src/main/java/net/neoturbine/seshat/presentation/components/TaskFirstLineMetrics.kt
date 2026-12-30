package net.neoturbine.seshat.presentation.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
internal data class TaskFirstLineMetrics(
    val slotHeight: Dp,
    val textTopPadding: Dp,
)

@Composable
internal fun taskFirstLineMetrics(
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    minSlotHeight: Dp = 0.dp,
): TaskFirstLineMetrics {
    val firstLineHeight = with(LocalDensity.current) { textStyle.lineHeight.toDp() }
    val slotHeight = maxOf(minSlotHeight, firstLineHeight)
    return TaskFirstLineMetrics(
        slotHeight = slotHeight,
        textTopPadding = (slotHeight - firstLineHeight) / 2,
    )
}

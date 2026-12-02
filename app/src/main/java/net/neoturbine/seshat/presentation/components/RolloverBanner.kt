package net.neoturbine.seshat.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import net.neoturbine.seshat.R
import java.time.YearMonth
import java.util.Locale

/**
 * Calm, guilt-free rollover invitation banner displayed when a new calendar month begins.
 * Intentionally names only the new target month (never the preceding month).
 */
@Composable
fun RolloverBanner(
    targetMonth: YearMonth,
    onStartRollover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = Locale.getDefault()
    val monthName = remember(targetMonth, locale) { formatMonthName(targetMonth) }

    JournalPromptBanner(
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_event_repeat),
        title = stringResource(R.string.rollover_banner_title, monthName),
        actionLabel = stringResource(R.string.rollover_banner_action),
        contentDescription = stringResource(R.string.rollover_banner_cd, monthName),
        bannerTestTag = "rollover_banner",
        titleTestTag = "rollover_banner_title",
        onClick = onStartRollover,
        modifier = modifier,
    )
}

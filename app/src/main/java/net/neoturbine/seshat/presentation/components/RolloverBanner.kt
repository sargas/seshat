package net.neoturbine.seshat.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import net.neoturbine.seshat.R
import java.time.YearMonth

/**
 * Calm, guilt-free rollover invitation banner displayed when a new calendar month begins.
 * Intentionally names only the new target month (never the preceding month).
 */
@Composable
fun RolloverBanner(
    targetMonth: YearMonth,
    onStartRollover: () -> Unit,
    modifier: Modifier = Modifier,
    hasDraftInProgress: Boolean = false,
) {
    val locale = LocalLocale.current.platformLocale
    val monthName = remember(targetMonth, locale) { formatMonthName(targetMonth, locale) }
    val actionLabel =
        if (hasDraftInProgress) {
            stringResource(R.string.rollover_banner_action_continue)
        } else {
            stringResource(R.string.rollover_banner_action)
        }
    val contentDescription =
        if (hasDraftInProgress) {
            stringResource(R.string.rollover_banner_continue_cd, monthName)
        } else {
            stringResource(R.string.rollover_banner_cd, monthName)
        }

    JournalPromptBanner(
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_event_repeat),
        title = stringResource(R.string.rollover_banner_title, monthName),
        actionLabel = actionLabel,
        contentDescription = contentDescription,
        bannerTestTag = "rollover_banner",
        titleTestTag = "rollover_banner_title",
        actionTestTag = "rollover_banner_action",
        onClick = onStartRollover,
        modifier = modifier,
    )
}

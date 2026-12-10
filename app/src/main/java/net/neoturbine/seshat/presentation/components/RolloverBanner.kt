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

/**
 * Calm, count-free recovery banner displayed on Feed when open items from an earlier month
 * sync in from a previously offline device after the current month has already started.
 */
@Composable
fun LateSyncedTasksBanner(
    onReview: () -> Unit,
    modifier: Modifier = Modifier,
    hasDraftInProgress: Boolean = false,
) {
    val actionLabel =
        if (hasDraftInProgress) {
            stringResource(R.string.rollover_banner_action_continue)
        } else {
            stringResource(R.string.late_synced_banner_action)
        }
    val contentDescription =
        if (hasDraftInProgress) {
            stringResource(R.string.late_synced_banner_continue_cd)
        } else {
            stringResource(R.string.late_synced_banner_cd)
        }

    JournalPromptBanner(
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_event_repeat),
        title = stringResource(R.string.late_synced_banner_title),
        actionLabel = actionLabel,
        contentDescription = contentDescription,
        bannerTestTag = "late_synced_banner",
        titleTestTag = "late_synced_banner_title",
        actionTestTag = "late_synced_banner_action",
        onClick = onReview,
        modifier = modifier,
    )
}

/**
 * Quiet top banner shown in Past Months Archive when a closed month still contains open items
 * (for example, synced later from an offline device), routing to the catch-up review flow.
 */
@Composable
fun ArchiveOpenTasksBanner(
    onReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    JournalPromptBanner(
        leadingIcon = ImageVector.vectorResource(R.drawable.ic_event_repeat),
        title = stringResource(R.string.archive_open_tasks_banner_title),
        actionLabel = stringResource(R.string.late_synced_banner_action),
        contentDescription = stringResource(R.string.archive_open_tasks_banner_cd),
        bannerTestTag = "archive_open_tasks_banner",
        titleTestTag = "archive_open_tasks_banner_title",
        actionTestTag = "archive_open_tasks_banner_action",
        onClick = onReview,
        modifier = modifier,
    )
}

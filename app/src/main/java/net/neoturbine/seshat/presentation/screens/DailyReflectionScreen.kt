package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.components.DailyReflectionCompletionFooter
import net.neoturbine.seshat.presentation.components.EditorialScreenScaffold
import net.neoturbine.seshat.presentation.components.JournalFeedPlaceholder
import net.neoturbine.seshat.presentation.components.JournalPlaceholderState
import net.neoturbine.seshat.presentation.components.JournalTaskRowItem
import net.neoturbine.seshat.presentation.components.OfflineIndicatorPill
import net.neoturbine.seshat.presentation.components.dailyLogSections
import net.neoturbine.seshat.presentation.components.monthlySpreadSection
import net.neoturbine.seshat.presentation.components.rememberFormattedMonthHeader
import net.neoturbine.seshat.presentation.components.rememberJournalTaskActions
import net.neoturbine.seshat.presentation.components.resolveJournalPlaceholderState
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalTaskActions
import net.neoturbine.seshat.presentation.journal.JournalUiState

@Composable
fun DailyReflectionScreen(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    windowLayout: SeshatWindowLayout = SeshatWindowLayout.CompactPortrait,
) {
    val monthTitle = rememberFormattedMonthHeader(uiState.activeYearMonth)
    val taskActions = rememberJournalTaskActions(onIntent)
    val onCompleteReflection = remember(onIntent) { { onIntent(JournalIntent.CompleteDailyReflection) } }

    EditorialScreenScaffold(
        title = monthTitle,
        subtitle = stringResource(R.string.reflection_subtitle),
        onNavigateBack = onNavigateBack,
        backButtonTestTag = "reflection_back_button",
        titleTestTag = "reflection_month_header",
        screenTestTag = "reflection_screen",
        windowLayout = windowLayout,
        modifier = modifier,
    ) {
        OfflineIndicatorPill(
            isOffline = uiState.isOffline,
            modifier =
                if (uiState.isOffline) {
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp)
                } else {
                    Modifier
                },
        )
        val placeholder =
            resolveJournalPlaceholderState(
                hasLoadError = uiState.hasLoadError,
                isLoading = uiState.isLoading,
                isEmpty = uiState.reflectionFeed.isEmpty,
            )
        if (placeholder != null) {
            JournalFeedPlaceholder(
                state = placeholder,
                emptyTitle = stringResource(R.string.empty_reflection_title),
                emptyBody = stringResource(R.string.empty_reflection_body),
                onRetry = { onIntent(JournalIntent.RetryLoad) },
                tagPrefix = "reflection",
                modifier = if (placeholder == JournalPlaceholderState.LOADING) Modifier.weight(1f) else Modifier,
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().testTag("reflection_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            ) {
                dailyReflectionTaskItems(
                    uiState = uiState,
                    taskActions = taskActions,
                    onCompleteReflection = onCompleteReflection,
                )
            }
        }
    }
}

private fun LazyListScope.dailyReflectionTaskItems(
    uiState: JournalUiState,
    taskActions: JournalTaskActions,
    onCompleteReflection: () -> Unit,
) {
    monthlySpreadSection(
        tasks = uiState.reflectionFeed.monthlySpread,
        keyPrefix = "reflection",
    ) { task ->
        JournalTaskRowItem(
            task = task,
            today = uiState.today,
            actions = taskActions,
            modifier = Modifier.animateItem(),
        )
    }
    dailyLogSections(
        sections = uiState.reflectionFeed.dailyLogs,
        today = uiState.today,
        keyPrefix = "reflection",
    ) { task ->
        JournalTaskRowItem(
            task = task,
            today = uiState.today,
            actions = taskActions,
            modifier = Modifier.animateItem(),
        )
    }
    item(key = "reflection_completion_footer", contentType = "reflection_completion_footer") {
        DailyReflectionCompletionFooter(
            onCompleteReflection = onCompleteReflection,
            modifier = Modifier.padding(horizontal = 4.dp).animateItem(),
        )
    }
    item(key = "reflection_bottom_spacer", contentType = "bottom_spacer") {
        Spacer(modifier = Modifier.height(12.dp))
    }
}

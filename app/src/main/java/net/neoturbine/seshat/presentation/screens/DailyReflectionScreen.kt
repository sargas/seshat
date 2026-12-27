package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.components.DailyReflectionCompletionFooter
import net.neoturbine.seshat.presentation.components.EditorialTopBar
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.OfflineIndicatorPill
import net.neoturbine.seshat.presentation.components.dailyLogSections
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.components.monthlySpreadSection
import net.neoturbine.seshat.presentation.components.rememberJournalTaskActions
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalTaskActions
import net.neoturbine.seshat.presentation.journal.JournalUiState

private enum class ReflectionPlaceholderState {
    LOAD_ERROR,
    LOADING,
    EMPTY,
}

private fun JournalUiState.reflectionPlaceholderState(): ReflectionPlaceholderState? =
    when {
        hasLoadError -> ReflectionPlaceholderState.LOAD_ERROR
        isLoading -> ReflectionPlaceholderState.LOADING
        reflectionFeed.isEmpty -> ReflectionPlaceholderState.EMPTY
        else -> null
    }

@Composable
fun DailyReflectionScreen(
    uiState: JournalUiState,
    onIntent: (JournalIntent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    windowLayout: SeshatWindowLayout = SeshatWindowLayout.CompactPortrait,
) {
    val locale = LocalLocale.current.platformLocale
    val monthTitle =
        remember(uiState.activeYearMonth, locale) {
            formatMonthHeader(uiState.activeYearMonth, locale)
        }
    val taskActions = rememberJournalTaskActions(onIntent)
    val onCompleteReflection = remember(onIntent) { { onIntent(JournalIntent.CompleteDailyReflection) } }
    val subtitle = if (!windowLayout.isHeightCompact) stringResource(R.string.reflection_subtitle) else null

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .testTag("reflection_screen"),
        ) {
            EditorialTopBar(
                title = monthTitle,
                subtitle = subtitle,
                onNavigateBack = onNavigateBack,
                backContentDescription = stringResource(R.string.reflection_back_cd),
                backButtonTestTag = "reflection_back_button",
                titleTestTag = "reflection_month_header",
            )
            OfflineIndicatorPill(
                isOffline = uiState.isOffline,
                modifier =
                    if (uiState.isOffline) {
                        Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp)
                    } else {
                        Modifier
                    },
            )
            val placeholder = uiState.reflectionPlaceholderState()
            if (placeholder != null) {
                DailyReflectionPlaceholder(
                    state = placeholder,
                    onIntent = onIntent,
                    modifier = if (placeholder == ReflectionPlaceholderState.LOADING) Modifier.weight(1f) else Modifier,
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
}

private fun LazyListScope.dailyReflectionTaskItems(
    uiState: JournalUiState,
    taskActions: JournalTaskActions,
    onCompleteReflection: () -> Unit,
) {
    monthlySpreadSection(
        tasks = uiState.reflectionFeed.monthlySpread,
        today = uiState.today,
        keyPrefix = "reflection",
        actions = taskActions,
    )
    dailyLogSections(
        sections = uiState.reflectionFeed.dailyLogs,
        today = uiState.today,
        keyPrefix = "reflection",
        actions = taskActions,
    )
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

@Composable
private fun DailyReflectionPlaceholder(
    state: ReflectionPlaceholderState,
    onIntent: (JournalIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        ReflectionPlaceholderState.LOAD_ERROR -> {
            LoadErrorState(
                title = stringResource(R.string.journal_error_load_title),
                body = stringResource(R.string.journal_error_load_body),
                onRetry = { onIntent(JournalIntent.RetryLoad) },
                modifier = modifier.testTag("reflection_load_error_state"),
                retryButtonTestTag = "reflection_retry_button",
            )
        }

        ReflectionPlaceholderState.LOADING -> {
            val loadingCd = stringResource(R.string.loading_journal_cd)
            Box(
                modifier = modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier =
                        Modifier.semantics { contentDescription = loadingCd }.testTag("reflection_loading_indicator"),
                )
            }
        }

        ReflectionPlaceholderState.EMPTY -> {
            EmptyJournalState(
                title = stringResource(R.string.empty_reflection_title),
                body = stringResource(R.string.empty_reflection_body),
                modifier = modifier.testTag("reflection_empty_state"),
            )
        }
    }
}

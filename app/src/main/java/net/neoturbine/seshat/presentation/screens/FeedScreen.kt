package net.neoturbine.seshat.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.presentation.components.DailyReflectionBanner
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import net.neoturbine.seshat.presentation.components.JournalHeader
import net.neoturbine.seshat.presentation.components.LateSyncedTasksBanner
import net.neoturbine.seshat.presentation.components.LoadErrorState
import net.neoturbine.seshat.presentation.components.OfflineIndicatorPill
import net.neoturbine.seshat.presentation.components.QuickCaptureBar
import net.neoturbine.seshat.presentation.components.RolloverBanner
import net.neoturbine.seshat.presentation.components.dailyLogSections
import net.neoturbine.seshat.presentation.components.formatMonthHeader
import net.neoturbine.seshat.presentation.components.monthlySpreadSection
import net.neoturbine.seshat.presentation.components.rememberJournalTaskActions
import net.neoturbine.seshat.presentation.journal.JournalBanner
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalTaskActions
import net.neoturbine.seshat.presentation.journal.JournalUiState

private enum class FeedPlaceholderState(
    val compactKey: String,
    val contentType: String,
) {
    LOAD_ERROR("feed_compact_error", "error_state"),
    LOADING("feed_compact_loading", "loading_state"),
    EMPTY("feed_compact_empty", "empty_state"),
}

private fun JournalUiState.feedPlaceholderState(): FeedPlaceholderState? =
    when {
        hasLoadError -> FeedPlaceholderState.LOAD_ERROR
        isLoading -> FeedPlaceholderState.LOADING
        feed.isEmpty -> FeedPlaceholderState.EMPTY
        else -> null
    }

@Composable
fun FeedScreen(
    uiState: JournalUiState,
    captureTextFlow: StateFlow<String>,
    onIntent: (JournalIntent) -> Unit,
    onOpenRollover: () -> Unit,
    onOpenDailyReflection: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSettings: () -> Unit,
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

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .testTag("feed_screen"),
        ) {
            if (windowLayout.isHeightCompact) {
                CompactHeightFeedList(
                    uiState = uiState,
                    monthTitle = monthTitle,
                    captureTextFlow = captureTextFlow,
                    taskActions = taskActions,
                    onIntent = onIntent,
                    listState = listState,
                    header = {
                        JournalHeader(
                            monthTitle = monthTitle,
                            titleTestTag = "feed_month_header",
                            onOpenArchive = onOpenArchive,
                            onOpenSettings = onOpenSettings,
                            modifier = Modifier.padding(start = 4.dp, end = 0.dp, top = 8.dp, bottom = 6.dp),
                        )
                    },
                    banners = {
                        FeedBanners(
                            banner = uiState.banner,
                            onOpenRollover = onOpenRollover,
                            onOpenDailyReflection = onOpenDailyReflection,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                        )
                    },
                )
            } else {
                NormalHeightFeedContent(
                    uiState = uiState,
                    monthTitle = monthTitle,
                    captureTextFlow = captureTextFlow,
                    taskActions = taskActions,
                    onIntent = onIntent,
                    listState = listState,
                    header = {
                        JournalHeader(
                            monthTitle = monthTitle,
                            titleTestTag = "feed_month_header",
                            onOpenArchive = onOpenArchive,
                            onOpenSettings = onOpenSettings,
                            modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                        )
                    },
                    banners = {
                        FeedBanners(
                            banner = uiState.banner,
                            onOpenRollover = onOpenRollover,
                            onOpenDailyReflection = onOpenDailyReflection,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.NormalHeightFeedContent(
    uiState: JournalUiState,
    monthTitle: String,
    captureTextFlow: StateFlow<String>,
    taskActions: JournalTaskActions,
    onIntent: (JournalIntent) -> Unit,
    listState: LazyListState,
    header: @Composable () -> Unit,
    banners: @Composable () -> Unit,
) {
    header()
    OfflineIndicatorPill(
        isOffline = uiState.isOffline,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
    )
    banners()
    // Persistent Quick-Capture Bar isolated in its own recomposition scope so typing
    // never recomposes the LazyColumn below.
    QuickCaptureSection(
        captureTextFlow = captureTextFlow,
        onIntent = onIntent,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    Spacer(modifier = Modifier.height(6.dp))

    val placeholder = uiState.feedPlaceholderState()
    if (placeholder != null) {
        FeedPlaceholder(
            state = placeholder,
            monthTitle = monthTitle,
            onIntent = onIntent,
            scrollable = true,
            modifier = if (placeholder == FeedPlaceholderState.LOADING) Modifier.weight(1f) else Modifier,
        )
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().testTag("feed_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
        ) {
            feedTaskItems(uiState = uiState, taskActions = taskActions)
        }
    }
}

@Composable
private fun CompactHeightFeedList(
    uiState: JournalUiState,
    monthTitle: String,
    captureTextFlow: StateFlow<String>,
    taskActions: JournalTaskActions,
    onIntent: (JournalIntent) -> Unit,
    listState: LazyListState,
    header: @Composable () -> Unit,
    banners: @Composable () -> Unit,
) {
    val placeholder = uiState.feedPlaceholderState()
    val hasBanners = uiState.banner != null

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("feed_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
    ) {
        item(key = "feed_compact_header", contentType = "header") {
            header()
        }
        if (uiState.isOffline) {
            item(key = "feed_compact_offline", contentType = "offline_pill") {
                OfflineIndicatorPill(
                    isOffline = true,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                )
            }
        }
        if (hasBanners) {
            item(key = "feed_compact_banners", contentType = "banners") {
                Column { banners() }
            }
        }
        stickyHeader(key = "feed_compact_quick_capture", contentType = "quick_capture") {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth(),
            ) {
                QuickCaptureSection(
                    captureTextFlow = captureTextFlow,
                    onIntent = onIntent,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
        }
        if (placeholder != null) {
            item(key = placeholder.compactKey, contentType = placeholder.contentType) {
                FeedPlaceholder(
                    state = placeholder,
                    monthTitle = monthTitle,
                    onIntent = onIntent,
                    scrollable = false,
                    modifier =
                        if (placeholder == FeedPlaceholderState.LOADING) {
                            Modifier.padding(vertical = 48.dp)
                        } else {
                            Modifier
                        },
                )
            }
        } else {
            feedTaskItems(uiState = uiState, taskActions = taskActions)
        }
    }
}

private fun LazyListScope.feedTaskItems(
    uiState: JournalUiState,
    taskActions: JournalTaskActions,
) {
    dailyLogSections(
        sections = uiState.feed.dailyLogs,
        today = uiState.today,
        keyPrefix = "feed",
        actions = taskActions,
    )
    monthlySpreadSection(
        tasks = uiState.feed.monthlySpread,
        today = uiState.today,
        keyPrefix = "feed",
        actions = taskActions,
    )
}

@Composable
private fun FeedPlaceholder(
    state: FeedPlaceholderState,
    monthTitle: String,
    onIntent: (JournalIntent) -> Unit,
    scrollable: Boolean,
    modifier: Modifier = Modifier,
) {
    when (state) {
        FeedPlaceholderState.LOAD_ERROR -> {
            LoadErrorState(
                title = stringResource(R.string.journal_error_load_title),
                body = stringResource(R.string.journal_error_load_body),
                onRetry = { onIntent(JournalIntent.RetryLoad) },
                modifier = modifier.testTag("feed_load_error_state"),
                retryButtonTestTag = "feed_retry_button",
                scrollable = scrollable,
            )
        }

        FeedPlaceholderState.LOADING -> {
            val loadingCd = stringResource(R.string.loading_journal_cd)
            Box(
                modifier = modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.semantics { contentDescription = loadingCd }.testTag("feed_loading_indicator"),
                )
            }
        }

        FeedPlaceholderState.EMPTY -> {
            EmptyJournalState(
                title = stringResource(R.string.empty_feed_title, monthTitle),
                body = stringResource(R.string.empty_feed_body),
                modifier = modifier.testTag("feed_empty_state"),
                scrollable = scrollable,
            )
        }
    }
}

@Composable
private fun FeedBanners(
    banner: JournalBanner?,
    onOpenRollover: () -> Unit,
    onOpenDailyReflection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rolloverBanner = banner as? JournalBanner.Rollover
    val lateSyncedBanner = banner as? JournalBanner.LateSyncedRecovery
    AnimatedVisibility(
        visible = rolloverBanner != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        rolloverBanner?.let { rollover ->
            RolloverBanner(
                targetMonth = rollover.targetMonth,
                onStartRollover = onOpenRollover,
                hasDraftInProgress = rollover.hasDraftInProgress,
                modifier = modifier,
            )
        }
    }
    AnimatedVisibility(
        visible = lateSyncedBanner != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        lateSyncedBanner?.let { lateSynced ->
            LateSyncedTasksBanner(
                onReview = onOpenRollover,
                hasDraftInProgress = lateSynced.hasDraftInProgress,
                modifier = modifier,
            )
        }
    }
    AnimatedVisibility(
        visible = banner == JournalBanner.DailyReflection,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        DailyReflectionBanner(
            onStartDailyReflection = onOpenDailyReflection,
            modifier = modifier,
        )
    }
}

@Composable
private fun QuickCaptureSection(
    captureTextFlow: StateFlow<String>,
    onIntent: (JournalIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val captureText by captureTextFlow.collectAsStateWithLifecycle()
    QuickCaptureBar(
        value = captureText,
        onValueChange = { onIntent(JournalIntent.CaptureTextChanged(it)) },
        onSubmit = { onIntent(JournalIntent.SubmitCapture) },
        modifier = modifier,
    )
}

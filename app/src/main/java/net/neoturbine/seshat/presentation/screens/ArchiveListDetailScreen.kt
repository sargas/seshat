package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.archive.ArchiveUiState
import net.neoturbine.seshat.presentation.components.EmptyJournalState
import java.time.YearMonth

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ArchiveListDetailScreen(
    uiState: ArchiveUiState,
    onNavigateBack: () -> Unit,
    onRetry: () -> Unit,
    detailPane: @Composable (yearMonth: YearMonth, showBack: Boolean, onBack: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    onLoadMore: () -> Unit = {},
    onSelectedMonthChange: (YearMonth?) -> Unit = {},
) {
    val navigator = rememberListDetailPaneScaffoldNavigator<String>()
    val coroutineScope = rememberCoroutineScope()
    val currentDestination = navigator.currentDestination
    val selectedMonth = currentDestination?.contentKey?.let(YearMonth::parse)
    val currentOnSelectedMonthChange by rememberUpdatedState(onSelectedMonthChange)
    SideEffect(selectedMonth) {
        currentOnSelectedMonthChange(selectedMonth)
    }
    val isTwoPane =
        navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] == PaneAdaptedValue.Expanded &&
            navigator.scaffoldValue[ListDetailPaneScaffoldRole.Detail] == PaneAdaptedValue.Expanded

    NavigableListDetailPaneScaffold(
        navigator = navigator,
        defaultBackBehavior = BackNavigationBehavior.PopUntilScaffoldValueChange,
        listPane = {
            AnimatedPane(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    ArchiveListScreen(
                        uiState = uiState,
                        selectedMonth = selectedMonth.takeIf { isTwoPane },
                        onSelectMonth = { month ->
                            val alreadyShowingMonth =
                                currentDestination?.pane == ListDetailPaneScaffoldRole.Detail &&
                                    selectedMonth == month
                            if (!alreadyShowingMonth) {
                                coroutineScope.launch {
                                    navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, month.toString())
                                }
                            }
                        },
                        onNavigateBack = onNavigateBack,
                        onRetry = onRetry,
                        onLoadMore = onLoadMore,
                    )
                }
            }
        },
        detailPane = {
            AnimatedPane(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    if (selectedMonth == null) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyJournalState(
                                title = stringResource(R.string.archive_detail_placeholder_title),
                                body = stringResource(R.string.archive_detail_placeholder_body),
                                modifier = Modifier.testTag("archive_detail_placeholder"),
                            )
                        }
                    } else {
                        detailPane(
                            selectedMonth,
                            !isTwoPane,
                        ) {
                            coroutineScope.launch {
                                navigator.navigateBack(BackNavigationBehavior.PopUntilScaffoldValueChange)
                            }
                        }
                    }
                }
            }
        },
        modifier = modifier.fillMaxSize().testTag("archive_list_detail"),
    )
}

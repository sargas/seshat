package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout

@Composable
fun EditorialReadingColumn(
    screenTestTag: String,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 640.dp,
    applyImePadding: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxSize()
                    .then(if (applyImePadding) Modifier.imePadding() else Modifier)
                    .testTag(screenTestTag),
            content = content,
        )
    }
}

@Composable
fun EditorialScreenScaffold(
    title: String,
    onNavigateBack: (() -> Unit)?,
    backButtonTestTag: String,
    screenTestTag: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleTestTag: String? = null,
    backContentDescription: String = stringResource(R.string.action_navigate_back),
    windowLayout: SeshatWindowLayout = SeshatWindowLayout.CompactPortrait,
    maxWidth: Dp = 640.dp,
    applyImePadding: Boolean = false,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    EditorialReadingColumn(
        screenTestTag = screenTestTag,
        modifier = modifier,
        maxWidth = maxWidth,
        applyImePadding = applyImePadding,
    ) {
        EditorialTopBar(
            title = title,
            onNavigateBack = onNavigateBack,
            backButtonTestTag = backButtonTestTag,
            backContentDescription = backContentDescription,
            subtitle = subtitle.takeUnless { windowLayout.isHeightCompact },
            titleTestTag = titleTestTag,
            trailingContent = trailingContent,
        )
        content()
    }
}

@Composable
fun EditorialLoadingState(
    contentDescription: String,
    modifier: Modifier = Modifier,
    indicatorTestTag: String? = null,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 2.dp,
            modifier =
                Modifier
                    .semantics { this.contentDescription = contentDescription }
                    .then(indicatorTestTag?.let(Modifier::testTag) ?: Modifier),
        )
    }
}

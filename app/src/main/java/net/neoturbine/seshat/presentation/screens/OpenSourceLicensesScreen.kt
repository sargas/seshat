package net.neoturbine.seshat.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.OpenSourceLibrary
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository
import net.neoturbine.seshat.presentation.components.EditorialTopBar
import net.neoturbine.seshat.presentation.components.LoadErrorState

private sealed interface LicensesLoadState {
    data object Loading : LicensesLoadState

    data class Loaded(
        val libraries: List<OpenSourceLibrary>,
    ) : LicensesLoadState

    data object Error : LicensesLoadState
}

/**
 * Displays bundled open-source license attributions loaded from [licensesRepository].
 *
 * Intentional MVI exception: this screen presents read-only static metadata with no mutations,
 * multi-stream synchronization, or one-off effects, so it holds transient load/retry and dialog
 * selection state locally via [produceState] and [rememberSaveable] instead of a ViewModel.
 * Revisit this exception if the screen ever adds search/filtering, async side effects, or mutable
 * user state.
 */
@Composable
fun OpenSourceLicensesScreen(
    licensesRepository: OpenSourceLicensesRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenWebsite: ((String) -> Unit)? = null,
) {
    var retryTick by rememberSaveable { mutableIntStateOf(0) }
    var selectedLibraryId by rememberSaveable { mutableStateOf<String?>(null) }
    val loadState by
        produceState<LicensesLoadState>(
            initialValue = LicensesLoadState.Loading,
            key1 = licensesRepository,
            key2 = retryTick,
        ) {
            value = LicensesLoadState.Loading
            value =
                try {
                    LicensesLoadState.Loaded(licensesRepository.loadLibraries())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    LicensesLoadState.Error
                }
        }
    val selectedLibrary =
        (loadState as? LicensesLoadState.Loaded)
            ?.libraries
            ?.firstOrNull { it.id == selectedLibraryId }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .testTag("licenses_screen"),
        ) {
            EditorialTopBar(
                title = stringResource(R.string.licenses_title),
                subtitle = stringResource(R.string.licenses_subtitle),
                onNavigateBack = onNavigateBack,
                backContentDescription = stringResource(R.string.licenses_back_cd),
                backButtonTestTag = "licenses_back_button",
                titleTestTag = "licenses_title",
            )

            OpenSourceLicensesContent(
                loadState = loadState,
                onSelectLibrary = { libraryId -> selectedLibraryId = libraryId },
                onRetry = {
                    selectedLibraryId = null
                    retryTick += 1
                },
            )
        }
    }

    selectedLibrary?.let { library ->
        LicenseDetailDialog(
            library = library,
            onDismiss = { selectedLibraryId = null },
            onOpenWebsite = onOpenWebsite,
        )
    }
}

@Composable
private fun OpenSourceLicensesContent(
    loadState: LicensesLoadState,
    onSelectLibrary: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    when (loadState) {
        LicensesLoadState.Loading -> {
            val loadingCd = stringResource(R.string.loading_licenses_cd)
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = colorScheme.primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.semantics { contentDescription = loadingCd },
                )
            }
        }

        LicensesLoadState.Error -> {
            LoadErrorState(
                title = stringResource(R.string.licenses_error_load_title),
                body = stringResource(R.string.licenses_error_load_body),
                onRetry = onRetry,
                modifier = Modifier.testTag("licenses_load_error_state"),
                retryButtonTestTag = "licenses_retry_button",
            )
        }

        is LicensesLoadState.Loaded -> {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .testTag("licenses_list"),
                contentPadding =
                    PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 16.dp,
                        bottom = 32.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "licenses_intro") {
                    Text(
                        text = stringResource(R.string.licenses_intro),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp).testTag("licenses_intro"),
                    )
                }
                items(
                    items = loadState.libraries,
                    key = { library -> "license_item_${library.id}" },
                    contentType = { "license_item" },
                ) { library ->
                    OpenSourceLibraryCard(
                        library = library,
                        onClick = { onSelectLibrary(library.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenSourceLibraryCard(
    library: OpenSourceLibrary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier =
            modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("license_item_${library.id}"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = library.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                library.version?.let { version ->
                    Text(
                        text = version,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (library.authors.isNotEmpty()) {
                Text(
                    text = library.authors.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            if (library.licenses.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    library.licenses.forEach { license ->
                        LicenseTagPill(name = license.name)
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseTagPill(
    name: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colorScheme.surface,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun LicenseDetailDialog(
    library: OpenSourceLibrary,
    onDismiss: () -> Unit,
    onOpenWebsite: ((String) -> Unit)?,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { LicenseDetailDialogTitle(library = library) },
        text = { LicenseDetailDialogBody(library = library, onOpenWebsite = onOpenWebsite) },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("license_detail_close_button"),
            ) {
                Text(text = stringResource(R.string.action_close))
            }
        },
        modifier = Modifier.testTag("license_detail_dialog"),
    )
}

@Composable
private fun LicenseDetailDialogTitle(library: OpenSourceLibrary) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = library.name,
            style = MaterialTheme.typography.titleLarge,
        )
        val subtitleParts =
            buildList {
                library.version?.let { add(it) }
                if (library.authors.isNotEmpty()) {
                    add(library.authors.joinToString(", "))
                }
            }
        if (subtitleParts.isNotEmpty()) {
            Text(
                text = subtitleParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LicenseDetailDialogBody(
    library: OpenSourceLibrary,
    onOpenWebsite: ((String) -> Unit)?,
) {
    val colorScheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val scrollState = rememberScrollState()

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        library.description?.let { description ->
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        library.website?.let { websiteUrl ->
            TextButton(
                onClick = {
                    openExternalUri(
                        uriHandler = uriHandler,
                        url = websiteUrl,
                        onOpenOverride = onOpenWebsite?.let { handler -> { handler(websiteUrl) } },
                    )
                },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                modifier =
                    Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("license_detail_website_button"),
            ) {
                Text(
                    text = stringResource(R.string.licenses_visit_website),
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.primary,
                )
            }
        }
        library.licenses.forEachIndexed { index, license ->
            if (index > 0) {
                HorizontalDivider(color = colorScheme.outlineVariant, thickness = 1.dp)
            }
            Text(
                text = license.name,
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
            )
            Text(
                text = license.content ?: license.url ?: stringResource(R.string.licenses_text_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("license_detail_text"),
            )
        }
    }
}

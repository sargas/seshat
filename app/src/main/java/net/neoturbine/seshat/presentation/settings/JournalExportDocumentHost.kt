package net.neoturbine.seshat.presentation.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.Flow
import net.neoturbine.seshat.presentation.CollectEffects
import java.io.IOException

@Composable
internal fun JournalExportDocumentHost(
    effects: Flow<SettingsEffect>,
    onCompleteExportSave: (ExportSaveResult) -> Unit,
    onExportSuccess: () -> Unit,
    launchDocumentPicker: ((String) -> Unit)? = null,
) {
    val appContext = LocalContext.current.applicationContext
    val currentOnCompleteExportSave by rememberUpdatedState(onCompleteExportSave)
    val currentOnExportSuccess by rememberUpdatedState(onExportSuccess)
    val currentLaunchDocumentPicker by rememberUpdatedState(launchDocumentPicker)
    val createExportDocumentLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument(EXPORT_JSON_MIME_TYPE),
        ) { uri ->
            if (uri == null) {
                currentOnCompleteExportSave(ExportSaveResult.Cancelled)
            } else {
                currentOnCompleteExportSave(
                    ExportSaveResult.Write { content ->
                        writeExportJsonToUri(appContext, uri, content)
                    },
                )
            }
        }

    CollectEffects(effects) { effect ->
        when (effect) {
            is SettingsEffect.PromptExportSave -> {
                try {
                    val overrideLauncher = currentLaunchDocumentPicker
                    if (overrideLauncher != null) {
                        overrideLauncher(effect.suggestedFileName)
                    } else {
                        createExportDocumentLauncher.launch(effect.suggestedFileName)
                    }
                } catch (_: ActivityNotFoundException) {
                    currentOnCompleteExportSave(ExportSaveResult.Failed)
                }
            }

            SettingsEffect.ExportSucceeded -> {
                currentOnExportSuccess()
            }
        }
    }
}

internal fun writeExportJsonToUri(
    context: Context,
    uri: Uri,
    content: String,
) {
    val outputStream =
        context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Unable to open output stream for journal export")
    outputStream.use { stream ->
        stream.write(content.toByteArray(Charsets.UTF_8))
        stream.flush()
    }
}

private const val EXPORT_JSON_MIME_TYPE = "application/json"

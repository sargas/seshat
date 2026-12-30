package net.neoturbine.seshat.presentation.settings

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class JournalExportDocumentHostRobolectricTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `forwards suggestedFileName handles ActivityNotFoundException as Failed and forwards ExportSucceeded`() {
        val effects = MutableSharedFlow<SettingsEffect>(extraBufferCapacity = 4)
        val launchedFileNames = mutableListOf<String>()
        val completedResults = mutableListOf<ExportSaveResult>()
        var succeededCalls = 0
        var shouldThrowActivityNotFound = false

        composeTestRule.setContent {
            JournalExportDocumentHost(
                effects = effects,
                onCompleteExportSave = { completedResults += it },
                onExportSuccess = { succeededCalls += 1 },
                launchDocumentPicker = { fileName ->
                    launchedFileNames += fileName
                    if (shouldThrowActivityNotFound) {
                        throw ActivityNotFoundException("No SAF picker")
                    }
                },
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.runOnUiThread {
            effects.tryEmit(SettingsEffect.PromptExportSave("seshat-journal-2026-12-25.json"))
            shouldThrowActivityNotFound = true
            effects.tryEmit(SettingsEffect.PromptExportSave("seshat-journal-2026-12-26.json"))
            effects.tryEmit(SettingsEffect.ExportSucceeded)
        }
        composeTestRule.waitForIdle()

        assertEquals(
            listOf("seshat-journal-2026-12-25.json", "seshat-journal-2026-12-26.json"),
            launchedFileNames,
        )
        assertEquals(listOf(ExportSaveResult.Failed), completedResults)
        assertEquals(1, succeededCalls)
    }

    @Test
    fun `writeExportJsonToUri writes UTF-8 content and throws IOException when stream is unavailable or null`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val targetFile = File(context.cacheDir, "export-test.json").apply { delete() }
        try {
            writeExportJsonToUri(context, Uri.fromFile(targetFile), """{"title":"Café"}""")
            assertEquals("""{"title":"Café"}""", targetFile.readText(Charsets.UTF_8))
        } finally {
            targetFile.delete()
        }

        val missingUri = "content://net.neoturbine.seshat.missing/export".toUri()
        assertThrows(IOException::class.java) {
            writeExportJsonToUri(context, missingUri, "{}")
        }

        val nullStreamResolver = mock(ContentResolver::class.java)
        val mockContext = mock(Context::class.java)
        `when`(mockContext.contentResolver).thenReturn(nullStreamResolver)
        `when`(nullStreamResolver.openOutputStream(missingUri, "wt")).thenReturn(null)
        assertThrows(IOException::class.java) {
            writeExportJsonToUri(mockContext, missingUri, "{}")
        }
    }
}

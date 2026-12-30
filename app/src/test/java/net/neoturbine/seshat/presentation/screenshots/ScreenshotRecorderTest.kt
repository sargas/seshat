package net.neoturbine.seshat.presentation.screenshots

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class ScreenshotRecorderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `buildManifestJson serializes exact CI schema and escapes special characters`() {
        val entry =
            ScreenshotEntry(
                sequence = 7,
                section = "1. Sign-In & \"Quotes\"\tSection",
                stepKey = "auth_welcome",
                title = "Welcome \\ \"Seshat\"",
                description = "Line 1\nLine 2\twith \"quotes\" and \\slash\\",
                simulatedDate = LocalDate.of(2026, 11, 15),
                device = ScreenshotDevice.PHONE,
                theme = ScreenshotThemeVariant.LIGHT,
                relativePath = "light/07_auth_welcome.png",
                widthPx = 1233,
                heightPx = 2745,
            )

        val json = ScreenshotRecorder.buildManifestJson(listOf(entry))
        val parsedArray = Json.parseToJsonElement(json).jsonArray
        assertEquals(1, parsedArray.size)
        assertEquals(
            setOf(
                "sequence",
                "section",
                "stepKey",
                "title",
                "description",
                "simulatedDate",
                "device",
                "theme",
                "path",
                "widthPx",
                "heightPx",
            ),
            parsedArray.single().jsonObject.keys,
        )

        val decoded = Json.decodeFromString<List<ScreenshotManifestEntry>>(json)
        assertEquals(
            listOf(
                ScreenshotManifestEntry(
                    sequence = 7,
                    section = entry.section,
                    stepKey = entry.stepKey,
                    title = entry.title,
                    description = entry.description,
                    simulatedDate = "2026-11-15",
                    device = "phone",
                    theme = "light",
                    path = "light/07_auth_welcome.png",
                    widthPx = 1233,
                    heightPx = 2745,
                ),
            ),
            decoded,
        )

        assertEquals(
            emptyList<ScreenshotManifestEntry>(),
            Json.decodeFromString<List<ScreenshotManifestEntry>>(ScreenshotRecorder.buildManifestJson(emptyList())),
        )
    }

    @Test
    fun `buildGalleryHtml renders collapsed sections with native lazy images, escaped copy, and dialog lightbox`() {
        val sampleEntries =
            listOf(
                ScreenshotEntry(
                    sequence = 1,
                    section = "1. Sign-In & First Launch",
                    stepKey = "auth_welcome",
                    title = "Welcome & Google Sign-In",
                    description = "First-launch welcome screen.",
                    simulatedDate = LocalDate.of(2026, 11, 15),
                    device = ScreenshotDevice.PHONE,
                    theme = ScreenshotThemeVariant.LIGHT,
                    relativePath = "light/01_auth_welcome.png",
                    widthPx = 1233,
                    heightPx = 2745,
                ),
                ScreenshotEntry(
                    sequence = 1,
                    section = "1. Sign-In & First Launch",
                    stepKey = "auth_welcome",
                    title = "Welcome & Google Sign-In",
                    description = "First-launch welcome screen.",
                    simulatedDate = LocalDate.of(2026, 11, 15),
                    device = ScreenshotDevice.PHONE,
                    theme = ScreenshotThemeVariant.DARK,
                    relativePath = "dark/01_auth_welcome.png",
                    widthPx = 1233,
                    heightPx = 2745,
                ),
                ScreenshotEntry(
                    sequence = 40,
                    section = "8. Home-Screen Reflection Status Widget",
                    stepKey = "widget_clear",
                    title = "Widget — Open & Ready",
                    description = "Default open-tasks widget state.",
                    simulatedDate = LocalDate.of(2026, 11, 15),
                    device = ScreenshotDevice.PHONE,
                    theme = ScreenshotThemeVariant.LIGHT,
                    relativePath = "light/40_widget_clear.png",
                    widthPx = 600,
                    heightPx = 228,
                ),
            )

        val html = ScreenshotRecorder.buildGalleryHtml(sampleEntries)

        // Sections are native <details> elements collapsed by default (no `open` attribute)
        assertTrue(html.contains("""<details id="section-1" class="journey-section">"""))
        assertTrue(html.contains("""<details id="section-2" class="journey-section">"""))
        assertFalse(
            "Journey sections must start collapsed by default",
            Regex("""<details\b[^>]*class="journey-section"[^>]*\bopen\b""").containsMatchIn(html),
        )

        // Headings must not be nested inside <summary> for screen-reader accessibility
        val summaries = Regex("""<summary\b[^>]*>([\s\S]*?)</summary>""").findAll(html).toList()
        assertEquals(2, summaries.size)
        summaries.forEach { match ->
            assertFalse(
                "Summary must not contain heading tags: ${match.value}",
                Regex("""<h[1-6]\b""").containsMatchIn(match.groupValues[1]),
            )
        }

        // Native lazy-loaded <img> elements with escaped alt & caption attributes inside <figure>
        assertTrue(html.contains("""<figure class="shot-frame" data-theme="light" data-device="phone">"""))
        assertTrue(
            html.contains(
                """<img class="shot-img" src="light/01_auth_welcome.png" """ +
                    """alt="Welcome &amp; Google Sign-In (phone, light)" width="1233" height="2745" """ +
                    """loading="lazy" decoding="async" """ +
                    """data-caption="Welcome &amp; Google Sign-In — Phone · Light — Warm Paper &amp; Ink (Nov 15, 2026)" />""",
            ),
        )
        assertTrue(
            html.contains(
                """<img class="shot-img" src="dark/01_auth_welcome.png" """ +
                    """alt="Welcome &amp; Google Sign-In (phone, dark)" width="1233" height="2745" """ +
                    """loading="lazy" decoding="async" """ +
                    """data-caption="Welcome &amp; Google Sign-In — Phone · Dark — Obsidian &amp; Parchment (Nov 15, 2026)" />""",
            ),
        )
        assertTrue(
            html.contains(
                """<img class="shot-img" src="light/40_widget_clear.png" """ +
                    """alt="Widget — Open &amp; Ready (phone, light)" width="600" height="228" """ +
                    """loading="lazy" decoding="async" """ +
                    """data-caption="Widget — Open &amp; Ready — Phone · Light — Warm Paper &amp; Ink (Nov 15, 2026)" />""",
            ),
        )

        // External gallery assets, expand/collapse controls, empty filter state, and native dialog lightbox
        assertTrue(html.contains("""<link rel="stylesheet" href="gallery.css" />"""))
        assertTrue(html.contains("""<script src="gallery.js" defer></script>"""))
        assertTrue(html.contains("""id="expand-all-sections""""))
        assertTrue(html.contains("""id="collapse-all-sections""""))
        assertTrue(
            "Collapse all button should start disabled when all sections start collapsed",
            Regex("""<button\b[^>]*id="collapse-all-sections"[^>]*\bdisabled\b""").containsMatchIn(html),
        )
        assertTrue(html.contains("""id="empty-filter-state""""))
        assertTrue(html.contains("""id="reset-filters""""))
        assertTrue(html.contains("""<dialog id="lightbox""""))
    }

    @Test
    fun `writeHtmlGallery emits index, valid manifest JSON, simplified stylesheet, and native dialog script`() {
        val outputDir = tempFolder.newFolder("gallery-out")
        val previousDir = System.getProperty("seshat.screenshotDir")
        System.setProperty("seshat.screenshotDir", outputDir.absolutePath)
        ScreenshotRecorder.resetSession()
        try {
            val indexFile = ScreenshotRecorder.writeHtmlGallery()
            assertTrue(indexFile.isFile)
            val manifestFile = File(outputDir, "manifest.json")
            assertTrue(manifestFile.isFile)
            assertEquals(
                emptyList<ScreenshotManifestEntry>(),
                Json.decodeFromString<List<ScreenshotManifestEntry>>(manifestFile.readText()),
            )
            val css = File(outputDir, "gallery.css").readText()
            val js = File(outputDir, "gallery.js").readText()
            assertTrue(css.contains(".journey-section[open]"))
            assertTrue(css.contains("[hidden]"))
            assertTrue(css.contains("body:has(#lightbox[open])"))
            assertTrue(js.contains("lightbox.showModal()"))
            assertTrue(js.contains("lightbox.close()"))
            assertTrue(js.contains("expand-all-sections"))
            assertTrue(js.contains("collapse-all-sections"))
            assertTrue(js.contains("empty-filter-state"))
            assertTrue(js.contains("document.addEventListener('toggle'"))
            assertFalse(js.contains("mountFrameImage"))
        } finally {
            ScreenshotRecorder.resetSession()
            if (previousDir == null) {
                System.clearProperty("seshat.screenshotDir")
            } else {
                System.setProperty("seshat.screenshotDir", previousDir)
            }
        }
    }
}

package net.neoturbine.seshat.presentation.screenshots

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
    fun `gallery sections start collapsed and defer image rendering until expanded`() {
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
                    title = "Widget — Open Tasks",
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
        assertTrue("Expected summary elements for each journey section", summaries.size == 2)
        summaries.forEach { match ->
            assertFalse(
                "Summary must not contain heading tags: ${match.value}",
                Regex("""<h[1-6]\b""").containsMatchIn(match.groupValues[1]),
            )
        }

        // No screenshot <img> elements are rendered in the initial HTML; paths live in data-src until expanded
        assertFalse(
            "Initial HTML must not render screenshot <img> tags before expansion",
            html.contains("""<img class="shot-img""""),
        )
        assertFalse(
            "Initial HTML must not reference PNG paths via img src before expansion",
            Regex("""(?<![a-zA-Z0-9_-])src="[^"]*\.png"""").containsMatchIn(html),
        )
        assertTrue(html.contains("""data-src="light/01_auth_welcome.png""""))
        assertTrue(html.contains("""data-src="dark/01_auth_welcome.png""""))
        assertTrue(html.contains("""data-src="light/40_widget_clear.png""""))
        assertTrue(html.contains("""data-width="1233" data-height="2745""""))

        // External gallery assets and separate expand/collapse-all controls are wired cleanly
        assertTrue(html.contains("""<link rel="stylesheet" href="gallery.css" />"""))
        assertTrue(html.contains("""<script src="gallery.js" defer></script>"""))
        assertTrue(html.contains("""id="expand-all-sections""""))
        assertTrue(html.contains("""id="collapse-all-sections""""))
        assertTrue(
            "Collapse all button should start disabled when all sections start collapsed",
            Regex("""<button\b[^>]*id="collapse-all-sections"[^>]*\bdisabled\b""").containsMatchIn(html),
        )
        assertFalse(
            "Legacy single toggle-all-sections button should be removed",
            html.contains("""id="toggle-all-sections""""),
        )

        // Section jump pills are removed
        assertFalse("Jump bar should be removed from gallery HTML", html.contains("jump-bar"))
        assertFalse("Jump pills should be removed from gallery HTML", html.contains("jump-pill"))

        // Per-screenshot numbering is omitted from cards and lightbox captions
        assertFalse("Per-screenshot step-seq badges should be removed", html.contains("step-seq"))
        assertFalse(
            "Lightbox captions must not include global sequence prefix",
            html.contains("""data-caption="01 ·"""),
        )
        assertFalse(
            "Lightbox captions must not include global sequence prefix",
            html.contains("""data-caption="40 ·"""),
        )
        assertTrue(
            html.contains(
                """data-caption="Welcome &amp; Google Sign-In — Phone · Light — Warm Paper &amp; Ink (Nov 15, 2026)"""",
            ),
        )

        // Empty filter state and native dialog lightbox are present
        assertTrue(html.contains("""id="empty-filter-state""""))
        assertTrue(html.contains("""id="reset-filters""""))
        assertTrue(html.contains("""<dialog id="lightbox""""))
    }

    @Test
    fun `writeHtmlGallery emits index, manifest, stylesheet, and gallery script`() {
        val outputDir = tempFolder.newFolder("gallery-out")
        val previousDir = System.getProperty("seshat.screenshotDir")
        System.setProperty("seshat.screenshotDir", outputDir.absolutePath)
        ScreenshotRecorder.resetSession()
        try {
            val indexFile = ScreenshotRecorder.writeHtmlGallery()
            assertTrue(indexFile.isFile)
            assertTrue(File(outputDir, "manifest.json").isFile)
            val css = File(outputDir, "gallery.css").readText()
            val js = File(outputDir, "gallery.js").readText()
            assertTrue(css.contains(".journey-section[open]"))
            assertFalse("Jump pill styles should be removed", css.contains(".jump-pill"))
            assertFalse("Step sequence styles should be removed", css.contains(".step-seq"))
            assertTrue(js.contains("document.addEventListener('toggle'"))
            assertTrue(js.contains("expand-all-sections"))
            assertTrue(js.contains("collapse-all-sections"))
            assertTrue(js.contains("empty-filter-state"))
            assertTrue(js.contains("showModal"))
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

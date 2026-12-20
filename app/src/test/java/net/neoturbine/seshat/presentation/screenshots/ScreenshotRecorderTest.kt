package net.neoturbine.seshat.presentation.screenshots

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ScreenshotRecorderTest {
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

        // Expand/collapse all control and toggle handler are present
        assertTrue(html.contains("""id="toggle-all-sections""""))
        assertTrue(html.contains("""aria-expanded="false""""))
        assertTrue(html.contains("""document.addEventListener('toggle'"""))
    }
}

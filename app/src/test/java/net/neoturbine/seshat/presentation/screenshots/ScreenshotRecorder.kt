package net.neoturbine.seshat.presentation.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import androidx.core.view.GravityCompat
import androidx.core.view.isVisible
import androidx.test.ext.junit.rules.ActivityScenarioRule
import org.junit.Assert.assertTrue
import org.robolectric.Shadows
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ScreenshotThemeVariant(
    val dirName: String,
    val label: String,
) {
    LIGHT("light", "Light — Warm Paper & Ink"),
    DARK("dark", "Dark — Obsidian & Parchment"),
    LIGHT_LARGE_TEXT("light-2x", "Light 2× — Large Text"),
}

enum class ScreenshotDevice(
    val dirName: String,
    val label: String,
    val isLandscape: Boolean,
    val isTwoPaneArchive: Boolean,
    val isCompactHeight: Boolean,
) {
    PHONE("phone", "Phone", isLandscape = false, isTwoPaneArchive = false, isCompactHeight = false),
    PHONE_LANDSCAPE(
        "phone-landscape",
        "Phone Landscape",
        isLandscape = true,
        isTwoPaneArchive = true,
        isCompactHeight = true,
    ),
    FOLDABLE("foldable", "Foldable", isLandscape = false, isTwoPaneArchive = true, isCompactHeight = false),
    TABLET_PORTRAIT(
        "tablet-portrait",
        "Tablet Portrait",
        isLandscape = false,
        isTwoPaneArchive = false,
        isCompactHeight = false,
    ),
    TABLET_LANDSCAPE(
        "tablet-landscape",
        "Tablet Landscape",
        isLandscape = true,
        isTwoPaneArchive = true,
        isCompactHeight = false,
    ),
}

data class ScreenshotEntry(
    val sequence: Int,
    val section: String,
    val stepKey: String,
    val title: String,
    val description: String,
    val simulatedDate: LocalDate,
    val device: ScreenshotDevice,
    val theme: ScreenshotThemeVariant,
    val relativePath: String,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * Captures full-window device screenshots (compositing Activity + ModalBottomSheet + Dialog +
 * DropdownMenu popup windows in z-order) to the gitignored Gradle build directory and builds an
 * HTML visual inspection gallery across form factors and themes.
 */
object ScreenshotRecorder {
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    private val entries = mutableListOf<ScreenshotEntry>()

    fun outputRootDir(): File {
        val configured = System.getProperty("seshat.screenshotDir")
        val dir =
            if (!configured.isNullOrBlank()) {
                File(configured)
            } else {
                File("build/reports/ui-screenshots")
            }
        dir.mkdirs()
        return dir
    }

    fun resetSession() {
        synchronized(entries) {
            entries.clear()
        }
    }

    fun capture(
        composeRule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>,
        theme: ScreenshotThemeVariant,
        sequence: Int,
        section: String,
        stepKey: String,
        title: String,
        description: String,
        simulatedDate: LocalDate,
        device: ScreenshotDevice = ScreenshotDevice.PHONE,
        settleBeforeCapture: Boolean = true,
    ): File {
        if (settleBeforeCapture) {
            composeRule.waitForIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } else {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        val bitmap =
            renderAllVisibleWindows(composeRule)
                ?: composeRule.onRoot().captureToImage().asAndroidBitmap()

        return captureBitmap(
            bitmap = bitmap,
            theme = theme,
            sequence = sequence,
            section = section,
            stepKey = stepKey,
            title = title,
            description = description,
            simulatedDate = simulatedDate,
            device = device,
        )
    }

    fun captureBitmap(
        bitmap: Bitmap,
        theme: ScreenshotThemeVariant,
        sequence: Int,
        section: String,
        stepKey: String,
        title: String,
        description: String,
        simulatedDate: LocalDate,
        device: ScreenshotDevice = ScreenshotDevice.PHONE,
    ): File {
        val rootDir = outputRootDir()
        val relativeDir =
            if (device == ScreenshotDevice.PHONE) {
                theme.dirName
            } else {
                "${device.dirName}/${theme.dirName}"
            }
        val targetDir = File(rootDir, relativeDir).apply { mkdirs() }
        val fileName = "%02d_%s.png".format(Locale.US, sequence, stepKey)
        val outFile = File(targetDir, fileName)

        FileOutputStream(outFile).use { stream ->
            val encoded = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            assertTrue("Failed to encode screenshot PNG: ${outFile.absolutePath}", encoded)
        }
        assertTrue(
            "Screenshot file should be non-empty: ${outFile.absolutePath}",
            outFile.exists() && outFile.length() > 0L,
        )

        synchronized(entries) {
            entries.removeAll { it.stepKey == stepKey && it.device == device && it.theme == theme }
            entries.add(
                ScreenshotEntry(
                    sequence = sequence,
                    section = section,
                    stepKey = stepKey,
                    title = title,
                    description = description,
                    simulatedDate = simulatedDate,
                    device = device,
                    theme = theme,
                    relativePath = "$relativeDir/$fileName",
                    widthPx = bitmap.width,
                    heightPx = bitmap.height,
                ),
            )
        }

        return outFile
    }

    private fun renderAllVisibleWindows(
        composeRule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>,
    ): Bitmap? {
        var result: Bitmap? = null
        composeRule.runOnUiThread {
            val decorView = composeRule.activity.window.decorView
            val width = decorView.width
            val height = decorView.height
            if (width <= 0 || height <= 0) return@runOnUiThread

            val globalViews =
                runCatching { WindowInspector.getGlobalWindowViews() }
                    .getOrDefault(emptyList())
                    .filter { it.isVisible && it.width > 0 && it.height > 0 }

            val viewsToDraw = if (globalViews.isEmpty()) listOf(decorView) else globalViews

            val baseLocation = IntArray(2)
            decorView.getLocationOnScreen(baseLocation)

            val bitmap = createBitmap(width, height)
            val canvas = Canvas(bitmap)

            viewsToDraw.forEachIndexed { index, windowView ->
                val lp = windowView.layoutParams as? WindowManager.LayoutParams
                if (index > 0 && lp != null) {
                    val hasDimFlag = (lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0
                    val dimAmount =
                        when {
                            hasDimFlag && lp.dimAmount > 0f -> lp.dimAmount
                            hasDimFlag -> 0.32f
                            else -> 0f
                        }
                    if (dimAmount > 0f) {
                        val alpha = (dimAmount.coerceIn(0f, 1f) * 255f).toInt()
                        canvas.drawColor(Color.argb(alpha, 0, 0, 0))
                    }
                }

                val viewLocation = IntArray(2)
                windowView.getLocationOnScreen(viewLocation)
                var dx = (viewLocation[0] - baseLocation[0]).toFloat()
                var dy = (viewLocation[1] - baseLocation[1]).toFloat()

                // Robolectric returns (0, 0) for gravity-positioned floating Dialog windows
                // (e.g. DatePickerDialog); honor LayoutParams.gravity so dialogs render centered.
                if (index > 0 && lp != null && dx == 0f && dy == 0f &&
                    (windowView.width < width || windowView.height < height)
                ) {
                    val layoutDirection = decorView.layoutDirection
                    val hGravity =
                        GravityCompat.getAbsoluteGravity(lp.gravity, layoutDirection) and
                            Gravity.HORIZONTAL_GRAVITY_MASK
                    val vGravity = lp.gravity and Gravity.VERTICAL_GRAVITY_MASK
                    val endGravity =
                        GravityCompat.getAbsoluteGravity(GravityCompat.END, layoutDirection) and
                            Gravity.HORIZONTAL_GRAVITY_MASK
                    val startGravity =
                        GravityCompat.getAbsoluteGravity(GravityCompat.START, layoutDirection) and
                            Gravity.HORIZONTAL_GRAVITY_MASK
                    dx = when (hGravity) {
                        endGravity -> {
                            if (layoutDirection ==
                                View.LAYOUT_DIRECTION_RTL
                            ) {
                                0f
                            } else {
                                (width - windowView.width).toFloat()
                            }
                        }

                        startGravity -> {
                            if (layoutDirection ==
                                View.LAYOUT_DIRECTION_RTL
                            ) {
                                (width - windowView.width).toFloat()
                            } else {
                                0f
                            }
                        }

                        else -> {
                            (width - windowView.width) / 2f
                        }
                    } + lp.x
                    dy = when (vGravity) {
                        Gravity.BOTTOM -> (height - windowView.height).toFloat()
                        Gravity.TOP -> 0f
                        else -> (height - windowView.height) / 2f
                    } + lp.y
                }

                canvas.withTranslation(dx, dy) { windowView.draw(this) }
            }

            result = bitmap
        }
        return result
    }

    fun writeHtmlGallery(): File {
        val snapshot =
            synchronized(entries) {
                entries.sortedWith(
                    compareBy<ScreenshotEntry> { it.sequence }
                        .thenBy { it.device.ordinal }
                        .thenBy { it.theme.ordinal },
                )
            }
        val rootDir = outputRootDir()
        val indexFile = File(rootDir, "index.html")
        val manifestFile = File(rootDir, "manifest.json")

        manifestFile.writeText(buildManifestJson(snapshot))
        indexFile.writeText(buildGalleryHtml(snapshot))
        File(rootDir, "gallery.css").writeText(loadGalleryResource("gallery.css"))
        File(rootDir, "gallery.js").writeText(loadGalleryResource("gallery.js"))
        return indexFile
    }

    private fun buildManifestJson(items: List<ScreenshotEntry>): String {
        val rows =
            items.joinToString(",\n") { entry ->
                """  {
    "sequence": ${entry.sequence},
    "section": "${escapeJson(entry.section)}",
    "stepKey": "${escapeJson(entry.stepKey)}",
    "title": "${escapeJson(entry.title)}",
    "description": "${escapeJson(entry.description)}",
    "simulatedDate": "${entry.simulatedDate}",
    "device": "${entry.device.dirName}",
    "theme": "${entry.theme.dirName}",
    "path": "${escapeJson(entry.relativePath)}",
    "widthPx": ${entry.widthPx},
    "heightPx": ${entry.heightPx}
  }"""
            }
        return buildString {
            appendLine("[")
            appendLine(rows)
            appendLine("]")
        }
    }

    private fun primaryVariant(variants: List<ScreenshotEntry>): ScreenshotEntry =
        variants.firstOrNull {
            it.device == ScreenshotDevice.PHONE && it.theme == ScreenshotThemeVariant.LIGHT
        } ?: variants.first()

    private fun loadGalleryResource(name: String): String {
        val path = "/screenshots/$name"
        val stream =
            checkNotNull(ScreenshotRecorder::class.java.getResourceAsStream(path)) {
                "Missing screenshot gallery resource: $path"
            }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    internal fun buildGalleryHtml(items: List<ScreenshotEntry>): String {
        val stepsByKey = linkedMapOf<String, MutableList<ScreenshotEntry>>()
        items.forEach { entry ->
            stepsByKey.getOrPut(entry.stepKey) { mutableListOf() }.add(entry)
        }

        val sections = linkedMapOf<String, MutableList<Pair<String, List<ScreenshotEntry>>>>()
        stepsByKey.forEach { (stepKey, variants) ->
            sections.getOrPut(primaryVariant(variants).section) { mutableListOf() }.add(stepKey to variants)
        }

        val capturedDevices =
            ScreenshotDevice.entries.filter { device -> items.any { it.device == device } }

        val sectionAnchors =
            sections.keys.mapIndexed { idx, sectionName ->
                val anchorId = "section-${idx + 1}"
                val shortLabel = sectionName.substringBefore("&").trim()
                Triple(anchorId, sectionName, shortLabel)
            }

        val jumpPillsHtml =
            buildString {
                sectionAnchors.forEach { (anchorId, _, shortLabel) ->
                    appendLine(
                        """        <a class="jump-pill" href="#$anchorId" """ +
                            """data-section-target="$anchorId">${escapeHtml(shortLabel)}</a>""",
                    )
                }
            }

        val deviceTabsHtml =
            buildString {
                appendLine(
                    """      <button type="button" class="device-tab active" data-device="all">All Devices</button>""",
                )
                capturedDevices.forEach { device ->
                    appendLine(
                        """      <button type="button" class="device-tab" data-device="${device.dirName}">""" +
                            """${escapeHtml(device.label)}</button>""",
                    )
                }
            }

        val sectionsHtml =
            buildString {
                sectionAnchors.forEach { (anchorId, sectionName, _) ->
                    val steps = sections[sectionName].orEmpty()
                    val totalShots = steps.sumOf { (_, variants) -> variants.size }
                    val statesLabel = if (steps.size == 1) "1 state" else "${steps.size} states"
                    val shotsLabel = if (totalShots == 1) "1 PNG" else "$totalShots PNGs"
                    appendLine("""    <details id="$anchorId" class="journey-section">""")
                    appendLine("""      <summary class="section-summary">""")
                    appendLine("""        <span class="section-heading">${escapeHtml(sectionName)}</span>""")
                    appendLine("""        <span class="section-meta">$statesLabel · $shotsLabel</span>""")
                    appendLine("""      </summary>""")
                    appendLine("""      <div class="section-content">""")
                    steps.forEach { (_, variants) ->
                        val primary = primaryVariant(variants)
                        val formattedDate = primary.simulatedDate.format(dateFormatter)
                        val seqLabel = "%02d".format(Locale.US, primary.sequence)
                        appendLine("""        <article class="step-card">""")
                        appendLine("""          <header class="step-header">""")
                        appendLine("""            <div class="step-title-row">""")
                        appendLine("""              <span class="step-seq">$seqLabel</span>""")
                        appendLine("""              <h3>${escapeHtml(primary.title)}</h3>""")
                        appendLine("""              <span class="date-pill">${escapeHtml(formattedDate)}</span>""")
                        appendLine("""            </div>""")
                        appendLine("""            <p class="step-desc">${escapeHtml(primary.description)}</p>""")
                        appendLine("""          </header>""")
                        appendLine("""          <div class="pair-grid">""")
                        variants.forEach { shot ->
                            val caption =
                                "$seqLabel · ${shot.title} — ${shot.device.label} · ${shot.theme.label} ($formattedDate)"
                            val wideClass = if (shot.device.isLandscape) " wide" else ""
                            val frameClasses = "${shot.theme.dirName} ${shot.device.dirName}$wideClass"
                            val figLabel = "${shot.device.label} · ${shot.theme.label}"
                            val altText = "${shot.title} (${shot.device.dirName}, ${shot.theme.dirName})"
                            appendLine(
                                """            <figure class="shot-frame $frameClasses" """ +
                                    """data-theme="${shot.theme.dirName}" """ +
                                    """data-device="${shot.device.dirName}" """ +
                                    """data-src="${escapeHtml(shot.relativePath)}" """ +
                                    """data-alt="${escapeHtml(altText)}" """ +
                                    """data-caption="${escapeHtml(caption)}" """ +
                                    """data-width="${shot.widthPx}" """ +
                                    """data-height="${shot.heightPx}">""",
                            )
                            appendLine(
                                """              <figcaption>${escapeHtml(figLabel)} """ +
                                    """<span>${shot.widthPx}×${shot.heightPx}</span></figcaption>""",
                            )
                            appendLine("""            </figure>""")
                        }
                        appendLine("""          </div>""")
                        appendLine("""        </article>""")
                    }
                    appendLine("""      </div>""")
                    appendLine("""    </details>""")
                }
            }

        val summary =
            "${stepsByKey.size} user-flow states captured across ${capturedDevices.size} form factors " +
                "and themes (${items.size} PNGs total). Expand a section to render its screenshots; " +
                "tap any image to zoom and swipe."

        return loadGalleryResource("gallery.html")
            .replace("{{SUMMARY}}", escapeHtml(summary))
            .replace("{{DEVICE_TABS}}", deviceTabsHtml)
            .replace("{{JUMP_PILLS}}", jumpPillsHtml)
            .replace("{{SECTIONS}}", sectionsHtml)
    }

    private fun escapeHtml(text: String): String =
        text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    private fun escapeJson(text: String): String =
        text
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
}

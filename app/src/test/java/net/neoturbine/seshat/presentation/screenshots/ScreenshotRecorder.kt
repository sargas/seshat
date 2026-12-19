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

    private fun buildGalleryHtml(items: List<ScreenshotEntry>): String {
        val stepsByKey = linkedMapOf<String, MutableList<ScreenshotEntry>>()
        items.forEach { entry ->
            stepsByKey.getOrPut(entry.stepKey) { mutableListOf() }.add(entry)
        }

        val sections = linkedMapOf<String, MutableList<Pair<String, List<ScreenshotEntry>>>>()
        stepsByKey.forEach { (stepKey, variants) ->
            val primary =
                variants.firstOrNull {
                    it.device == ScreenshotDevice.PHONE && it.theme == ScreenshotThemeVariant.LIGHT
                } ?: variants.first()
            sections.getOrPut(primary.section) { mutableListOf() }.add(stepKey to variants)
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
                    appendLine("""        <a class="jump-pill" href="#$anchorId">${escapeHtml(shortLabel)}</a>""")
                }
            }

        val deviceTabsHtml =
            buildString {
                appendLine(
                    """      <button class="device-tab active" data-device="all" """ +
                        """onclick="setDeviceFilter('all')">All Devices</button>""",
                )
                capturedDevices.forEach { device ->
                    appendLine(
                        """      <button class="device-tab" data-device="${device.dirName}" """ +
                            """onclick="setDeviceFilter('${device.dirName}')">${escapeHtml(device.label)}</button>""",
                    )
                }
            }

        val sectionsHtml =
            buildString {
                sectionAnchors.forEach { (anchorId, sectionName, _) ->
                    val steps = sections[sectionName].orEmpty()
                    appendLine("""    <section id="$anchorId" class="journey-section">""")
                    appendLine("""      <h2 class="section-heading">${escapeHtml(sectionName)}</h2>""")
                    steps.forEach { (_, variants) ->
                        val primary =
                            variants.firstOrNull {
                                it.device == ScreenshotDevice.PHONE && it.theme == ScreenshotThemeVariant.LIGHT
                            } ?: variants.first()
                        val formattedDate = primary.simulatedDate.format(dateFormatter)
                        val seqLabel = "%02d".format(Locale.US, primary.sequence)
                        appendLine("""      <article class="step-card">""")
                        appendLine("""        <header class="step-header">""")
                        appendLine("""          <div class="step-title-row">""")
                        appendLine("""            <span class="step-seq">$seqLabel</span>""")
                        appendLine("""            <h3>${escapeHtml(primary.title)}</h3>""")
                        appendLine("""            <span class="date-pill">${escapeHtml(formattedDate)}</span>""")
                        appendLine("""          </div>""")
                        appendLine("""          <p class="step-desc">${escapeHtml(primary.description)}</p>""")
                        appendLine("""        </header>""")
                        appendLine("""        <div class="pair-grid">""")
                        variants.forEach { shot ->
                            val caption =
                                "$seqLabel · ${shot.title} — ${shot.device.label} · ${shot.theme.label} ($formattedDate)"
                            val wideClass = if (shot.device.isLandscape) " wide" else ""
                            val frameClasses = "${shot.theme.dirName} ${shot.device.dirName}$wideClass"
                            val figLabel = "${shot.device.label} · ${shot.theme.label}"
                            appendLine(
                                """          <figure class="shot-frame $frameClasses" """ +
                                    """data-theme="${shot.theme.dirName}" data-device="${shot.device.dirName}">""",
                            )
                            appendLine(
                                """            <figcaption>${escapeHtml(figLabel)} """ +
                                    """<span>${shot.widthPx}×${shot.heightPx}</span></figcaption>""",
                            )
                            appendLine(
                                """            <img class="shot-img" src="${escapeHtml(shot.relativePath)}" """ +
                                    """alt="${escapeHtml(
                                        "${shot.title} (${shot.device.dirName}, ${shot.theme.dirName})",
                                    )}" """ +
                                    """data-caption="${escapeHtml(caption)}" loading="lazy" """ +
                                    """onclick="openLightboxFor(this)" />""",
                            )
                            appendLine("""          </figure>""")
                        }
                        appendLine("""        </div>""")
                        appendLine("""      </article>""")
                    }
                    appendLine("""    </section>""")
                }
            }

        return """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, viewport-fit=cover" />
  <title>Seshat UI Screenshot Gallery</title>
  <style>
    :root {
      color-scheme: light dark;
      --bg: #f6f4ef;
      --surface: #ffffff;
      --surface-alt: #efebe2;
      --text: #1f1f1d;
      --muted: #5d5b56;
      --border: #ddd7cb;
      --accent: #4c5c68;
      --accent-fg: #ffffff;
    }
    @media (prefers-color-scheme: dark) {
      :root {
        --bg: #141413;
        --surface: #1e1e1c;
        --surface-alt: #282825;
        --text: #f0ece4;
        --muted: #a6a197;
        --border: #33322d;
        --accent: #9bb1c2;
        --accent-fg: #141413;
      }
    }
    * { box-sizing: border-box; }
    html { scroll-behavior: smooth; }
    body {
      margin: 0;
      padding: 20px 16px 64px;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      background: var(--bg);
      color: var(--text);
      line-height: 1.45;
      -webkit-text-size-adjust: 100%;
    }
    .page-header {
      max-width: 1120px;
      margin: 0 auto 14px;
      padding-bottom: 14px;
      border-bottom: 1px solid var(--border);
    }
    .page-header h1 {
      margin: 0 0 6px;
      font-size: clamp(22px, 5vw, 28px);
      letter-spacing: -0.02em;
    }
    .page-header p {
      margin: 0;
      color: var(--muted);
      font-size: 14px;
    }
    .build-meta {
      display: none;
      margin-top: 10px;
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 12px;
      color: var(--muted);
      gap: 8px;
      flex-wrap: wrap;
      align-items: center;
    }
    .build-meta.visible { display: flex; }
    .build-meta a {
      color: var(--accent);
      text-decoration: none;
      font-weight: 600;
    }
    .toolbar {
      position: sticky;
      top: 0;
      z-index: 50;
      max-width: 1120px;
      margin: 0 auto 20px;
      padding: 10px 0;
      background: color-mix(in srgb, var(--bg) 92%, transparent);
      backdrop-filter: blur(10px);
      -webkit-backdrop-filter: blur(10px);
      border-bottom: 1px solid var(--border);
      display: flex;
      flex-direction: column;
      gap: 10px;
    }
    .theme-tabs {
      display: inline-flex;
      background: var(--surface-alt);
      border: 1px solid var(--border);
      border-radius: 999px;
      padding: 3px;
      gap: 3px;
      align-self: flex-start;
    }
    .theme-tab {
      appearance: none;
      border: 0;
      background: transparent;
      color: var(--muted);
      font: inherit;
      font-size: 13px;
      font-weight: 600;
      padding: 8px 14px;
      min-height: 36px;
      border-radius: 999px;
      cursor: pointer;
    }
    .theme-tab.active {
      background: var(--accent);
      color: var(--accent-fg);
    }
    .jump-bar {
      display: flex;
      gap: 8px;
      overflow-x: auto;
      padding-bottom: 2px;
      scrollbar-width: none;
      -webkit-overflow-scrolling: touch;
    }
    .jump-bar::-webkit-scrollbar { display: none; }
    .jump-pill {
      flex: 0 0 auto;
      text-decoration: none;
      font-size: 12px;
      font-weight: 600;
      color: var(--text);
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 999px;
      padding: 7px 12px;
      white-space: nowrap;
    }
    main {
      max-width: 1120px;
      margin: 0 auto;
    }
    .journey-section {
      margin-bottom: 32px;
      scroll-margin-top: 120px;
    }
    .section-heading {
      font-size: 13px;
      text-transform: uppercase;
      letter-spacing: 0.08em;
      color: var(--muted);
      margin: 0 0 12px;
    }
    .step-card {
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 14px 14px 16px;
      margin-bottom: 16px;
    }
    .step-title-row {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
      margin-bottom: 6px;
    }
    .step-seq {
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 12px;
      font-weight: 600;
      padding: 3px 8px;
      border-radius: 999px;
      background: var(--surface-alt);
      color: var(--accent);
    }
    .step-title-row h3 {
      margin: 0;
      font-size: 16px;
      flex: 1;
      min-width: 180px;
    }
    .date-pill {
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 11px;
      padding: 3px 9px;
      border-radius: 999px;
      border: 1px solid var(--border);
      color: var(--muted);
    }
    .step-desc {
      margin: 0 0 14px;
      font-size: 13px;
      color: var(--muted);
    }
    .pair-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
      gap: 14px;
    }
    body[data-theme-filter="light"] .shot-frame:not(.light),
    body[data-theme-filter="dark"] .shot-frame:not(.dark),
    body[data-theme-filter="light-2x"] .shot-frame:not(.light-2x),
    body[data-device-filter="phone"] .shot-frame:not(.phone),
    body[data-device-filter="phone-landscape"] .shot-frame:not(.phone-landscape),
    body[data-device-filter="foldable"] .shot-frame:not(.foldable),
    body[data-device-filter="tablet-portrait"] .shot-frame:not(.tablet-portrait),
    body[data-device-filter="tablet-landscape"] .shot-frame:not(.tablet-landscape) {
      display: none;
    }
    .step-card.empty-filter {
      display: none;
    }
    .filter-rows {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
      align-items: center;
    }
    .device-tabs {
      display: flex;
      flex-wrap: wrap;
      gap: 6px;
      background: var(--surface-alt);
      padding: 4px;
      border-radius: 14px;
      border: 1px solid var(--border);
    }
    .device-tab {
      appearance: none;
      border: none;
      background: transparent;
      color: var(--muted);
      padding: 6px 11px;
      border-radius: 999px;
      font-size: 12px;
      font-weight: 600;
      cursor: pointer;
    }
    .device-tab.active {
      background: var(--accent);
      color: var(--accent-fg);
    }
    .shot-frame {
      margin: 0;
      background: var(--surface-alt);
      border: 1px solid var(--border);
      border-radius: 14px;
      padding: 10px;
      display: flex;
      flex-direction: column;
      gap: 8px;
    }
    @media (min-width: 720px) {
      .shot-frame.wide {
        grid-column: span 2;
      }
      .shot-frame.wide img {
        max-width: 680px;
      }
    }
    .shot-frame figcaption {
      display: flex;
      justify-content: space-between;
      font-size: 12px;
      font-weight: 600;
      color: var(--muted);
    }
    .shot-frame img {
      width: 100%;
      max-width: 380px;
      align-self: center;
      border-radius: 12px;
      border: 1px solid var(--border);
      cursor: zoom-in;
      display: block;
    }
    #lightbox {
      position: fixed;
      inset: 0;
      background: rgba(10, 10, 10, 0.94);
      display: none;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      padding: calc(16px + env(safe-area-inset-top)) 16px calc(20px + env(safe-area-inset-bottom));
      z-index: 999;
      touch-action: pan-y;
    }
    #lightbox.open { display: flex; }
    .lightbox-stage {
      position: relative;
      display: flex;
      align-items: center;
      justify-content: center;
      width: 100%;
      flex: 1;
      min-height: 0;
    }
    #lightbox img {
      max-height: 78vh;
      max-width: 92vw;
      border-radius: 14px;
      box-shadow: 0 24px 64px rgba(0, 0, 0, 0.55);
      user-select: none;
      -webkit-user-drag: none;
    }
    .lb-btn {
      appearance: none;
      border: 1px solid rgba(255, 255, 255, 0.22);
      background: rgba(25, 25, 25, 0.78);
      color: #f3efe7;
      border-radius: 999px;
      width: 44px;
      height: 44px;
      font-size: 22px;
      line-height: 1;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
    }
    #lb-close {
      position: fixed;
      top: calc(14px + env(safe-area-inset-top));
      right: 14px;
      z-index: 1001;
    }
    .lb-controls {
      display: flex;
      align-items: center;
      gap: 14px;
      margin-top: 12px;
      max-width: 680px;
      width: 100%;
      justify-content: space-between;
    }
    #lightbox-caption {
      color: #f3efe7;
      font-size: 13px;
      text-align: center;
      flex: 1;
    }
    @media (min-width: 720px) {
      body { padding: 28px 24px 64px; }
      .toolbar {
        flex-direction: row;
        align-items: center;
        justify-content: space-between;
      }
      .step-card { padding: 18px 20px 20px; }
      .step-title-row h3 { font-size: 18px; }
    }
  </style>
</head>
<body data-theme-filter="all" data-device-filter="all">
  <header class="page-header">
    <h1>Seshat UI Screenshot Gallery</h1>
    <p>${stepsByKey.size} user-flow states captured across ${capturedDevices.size} form factors and themes (${items.size} PNGs total). Tap any screenshot to zoom and swipe.</p>
    <div id="build-meta" class="build-meta"></div>
  </header>
  <nav class="toolbar" aria-label="Gallery controls">
    <div class="filter-rows">
      <div class="theme-tabs" role="tablist" aria-label="Theme filter">
        <button class="theme-tab active" data-mode="all" onclick="setThemeFilter('all')">All Themes</button>
        <button class="theme-tab" data-mode="light" onclick="setThemeFilter('light')">Light</button>
        <button class="theme-tab" data-mode="dark" onclick="setThemeFilter('dark')">Dark</button>
        <button class="theme-tab" data-mode="light-2x" onclick="setThemeFilter('light-2x')">Light 2×</button>
      </div>
      <div class="device-tabs" role="tablist" aria-label="Device filter">
$deviceTabsHtml      </div>
    </div>
    <div class="jump-bar">
$jumpPillsHtml    </div>
  </nav>
  <main>
$sectionsHtml  </main>
  <div id="lightbox" onclick="if (event.target === this) closeLightbox()">
    <button id="lb-close" class="lb-btn" aria-label="Close" onclick="closeLightbox()">×</button>
    <div class="lightbox-stage">
      <img id="lightbox-img" src="" alt="" />
    </div>
    <div class="lb-controls">
      <button class="lb-btn" aria-label="Previous screenshot" onclick="stepLightbox(-1)">‹</button>
      <div id="lightbox-caption"></div>
      <button class="lb-btn" aria-label="Next screenshot" onclick="stepLightbox(1)">›</button>
    </div>
  </div>
  <script>
    var activeShots = [];
    var activeIndex = -1;
    var touchStartX = null;

    function frameMatchesFilters(frame) {
      if (!frame) return false;
      var themeMode = document.body.getAttribute('data-theme-filter') || 'all';
      var deviceMode = document.body.getAttribute('data-device-filter') || 'all';
      var themeOk = themeMode === 'all' || frame.getAttribute('data-theme') === themeMode;
      var deviceOk = deviceMode === 'all' || frame.getAttribute('data-device') === deviceMode;
      return themeOk && deviceOk;
    }

    function updateEmptyStepCards() {
      document.querySelectorAll('.step-card').forEach(function(card) {
        var hasVisible = Array.prototype.some.call(
          card.querySelectorAll('.shot-frame'),
          frameMatchesFilters
        );
        card.classList.toggle('empty-filter', !hasVisible);
      });
    }

    function visibleShots() {
      return Array.prototype.slice.call(document.querySelectorAll('.shot-img')).filter(function(img) {
        return frameMatchesFilters(img.closest('.shot-frame'));
      });
    }

    function setThemeFilter(mode) {
      document.body.setAttribute('data-theme-filter', mode);
      document.querySelectorAll('.theme-tab').forEach(function(btn) {
        btn.classList.toggle('active', btn.getAttribute('data-mode') === mode);
      });
      updateEmptyStepCards();
      try { sessionStorage.setItem('seshatGalleryTheme', mode); } catch (e) {}
    }

    function setDeviceFilter(device) {
      document.body.setAttribute('data-device-filter', device);
      document.querySelectorAll('.device-tab').forEach(function(btn) {
        btn.classList.toggle('active', btn.getAttribute('data-device') === device);
      });
      updateEmptyStepCards();
      try { sessionStorage.setItem('seshatGalleryDevice', device); } catch (e) {}
    }

    function renderLightbox() {
      if (activeIndex < 0 || activeIndex >= activeShots.length) return;
      var img = activeShots[activeIndex];
      document.getElementById('lightbox-img').src = img.getAttribute('src');
      document.getElementById('lightbox-caption').textContent =
        (activeIndex + 1) + ' / ' + activeShots.length + ' · ' + img.getAttribute('data-caption');
    }

    function openLightboxFor(imgEl) {
      activeShots = visibleShots();
      activeIndex = activeShots.indexOf(imgEl);
      if (activeIndex < 0) return;
      renderLightbox();
      document.getElementById('lightbox').classList.add('open');
      document.body.style.overflow = 'hidden';
    }

    function stepLightbox(delta) {
      if (!activeShots.length) return;
      activeIndex = (activeIndex + delta + activeShots.length) % activeShots.length;
      renderLightbox();
    }

    function closeLightbox() {
      document.getElementById('lightbox').classList.remove('open');
      document.body.style.overflow = '';
    }

    document.addEventListener('keydown', function(e) {
      if (!document.getElementById('lightbox').classList.contains('open')) return;
      if (e.key === 'Escape') closeLightbox();
      if (e.key === 'ArrowRight') stepLightbox(1);
      if (e.key === 'ArrowLeft') stepLightbox(-1);
    });

    var lb = document.getElementById('lightbox');
    lb.addEventListener('touchstart', function(e) {
      if (e.touches && e.touches.length === 1) touchStartX = e.touches[0].clientX;
    }, { passive: true });
    lb.addEventListener('touchend', function(e) {
      if (touchStartX === null || !e.changedTouches || !e.changedTouches.length) return;
      var dx = e.changedTouches[0].clientX - touchStartX;
      touchStartX = null;
      if (Math.abs(dx) > 48) stepLightbox(dx < 0 ? 1 : -1);
    }, { passive: true });

    try {
      var savedMode = sessionStorage.getItem('seshatGalleryTheme');
      if (savedMode === 'light' || savedMode === 'dark' || savedMode === 'light-2x' || savedMode === 'all') {
        setThemeFilter(savedMode);
      }
      var savedDevice = sessionStorage.getItem('seshatGalleryDevice');
      if (savedDevice) {
        var matchingTab = document.querySelector('.device-tab[data-device="' + savedDevice + '"]');
        if (matchingTab) setDeviceFilter(savedDevice);
      }
    } catch (e) {}

    if (location.protocol === 'http:' || location.protocol === 'https:') {
      fetch('build-meta.json', { cache: 'no-store' })
        .then(function(r) { return r.ok ? r.json() : null; })
        .then(function(meta) {
          if (!meta) return;
          var el = document.getElementById('build-meta');
          var parts = [];
          if (meta.branch) parts.push('branch: ' + meta.branch);
          if (meta.shortSha) parts.push('commit: ' + meta.shortSha);
          if (meta.publishedAt) parts.push(meta.publishedAt);
          el.textContent = parts.join(' · ');
          if (meta.runUrl) {
            var sep = document.createTextNode(' · ');
            var link = document.createElement('a');
            link.href = meta.runUrl;
            link.target = '_blank';
            link.rel = 'noopener noreferrer';
            link.textContent = 'View CI Run';
            el.appendChild(sep);
            el.appendChild(link);
          }
          el.classList.add('visible');
        })
        .catch(function() {});
    }
  </script>
</body>
</html>
"""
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

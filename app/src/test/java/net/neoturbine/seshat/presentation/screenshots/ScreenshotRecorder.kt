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
import androidx.test.ext.junit.rules.ActivityScenarioRule
import org.junit.Assert.assertTrue
import org.robolectric.Shadows
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ScreenshotThemeVariant(val dirName: String, val label: String) {
    LIGHT("light", "Light — Warm Paper & Ink"),
    DARK("dark", "Dark — Obsidian & Parchment")
}

data class ScreenshotEntry(
    val sequence: Int,
    val section: String,
    val stepKey: String,
    val title: String,
    val description: String,
    val simulatedDate: LocalDate,
    val theme: ScreenshotThemeVariant,
    val relativePath: String,
    val widthPx: Int,
    val heightPx: Int
)

/**
 * Captures full-window phone screenshots (compositing Activity + ModalBottomSheet + Dialog +
 * DropdownMenu popup windows in z-order) to the gitignored Gradle build directory and builds a
 * side-by-side Light/Dark HTML visual inspection gallery.
 */
object ScreenshotRecorder {
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    private val entries = mutableListOf<ScreenshotEntry>()

    fun outputRootDir(): File {
        val configured = System.getProperty("seshat.screenshotDir")
        val dir = if (!configured.isNullOrBlank()) {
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
        settleBeforeCapture: Boolean = true
    ): File {
        if (settleBeforeCapture) {
            composeRule.waitForIdle()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } else {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        val bitmap = renderAllVisibleWindows(composeRule)
            ?: composeRule.onRoot().captureToImage().asAndroidBitmap()

        val rootDir = outputRootDir()
        val themeDir = File(rootDir, theme.dirName).apply { mkdirs() }
        val fileName = "%02d_%s.png".format(Locale.US, sequence, stepKey)
        val outFile = File(themeDir, fileName)

        FileOutputStream(outFile).use { stream ->
            val encoded = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            assertTrue("Failed to encode screenshot PNG: ${outFile.absolutePath}", encoded)
        }
        assertTrue(
            "Screenshot file should be non-empty: ${outFile.absolutePath}",
            outFile.exists() && outFile.length() > 0L
        )

        synchronized(entries) {
            entries.removeAll { it.stepKey == stepKey && it.theme == theme }
            entries.add(
                ScreenshotEntry(
                    sequence = sequence,
                    section = section,
                    stepKey = stepKey,
                    title = title,
                    description = description,
                    simulatedDate = simulatedDate,
                    theme = theme,
                    relativePath = "${theme.dirName}/$fileName",
                    widthPx = bitmap.width,
                    heightPx = bitmap.height
                )
            )
        }

        return outFile
    }

    private fun renderAllVisibleWindows(
        composeRule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>
    ): Bitmap? {
        var result: Bitmap? = null
        composeRule.runOnUiThread {
            val decorView = composeRule.activity.window.decorView
            val width = decorView.width
            val height = decorView.height
            if (width <= 0 || height <= 0) return@runOnUiThread

            val globalViews = runCatching { WindowInspector.getGlobalWindowViews() }
                .getOrDefault(emptyList())
                .filter { it.visibility == View.VISIBLE && it.width > 0 && it.height > 0 }

            val viewsToDraw = if (globalViews.isEmpty()) listOf(decorView) else globalViews

            val baseLocation = IntArray(2)
            decorView.getLocationOnScreen(baseLocation)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            viewsToDraw.forEachIndexed { index, windowView ->
                val lp = windowView.layoutParams as? WindowManager.LayoutParams
                if (index > 0 && lp != null) {
                    val hasDimFlag = (lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0
                    val dimAmount = when {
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
                    val hGravity = lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK
                    val vGravity = lp.gravity and Gravity.VERTICAL_GRAVITY_MASK
                    dx = when (hGravity) {
                        Gravity.RIGHT, Gravity.END -> (width - windowView.width).toFloat()
                        Gravity.LEFT, Gravity.START -> 0f
                        else -> (width - windowView.width) / 2f
                    } + lp.x
                    dy = when (vGravity) {
                        Gravity.BOTTOM -> (height - windowView.height).toFloat()
                        Gravity.TOP -> 0f
                        else -> (height - windowView.height) / 2f
                    } + lp.y
                }

                canvas.save()
                canvas.translate(dx, dy)
                windowView.draw(canvas)
                canvas.restore()
            }

            result = bitmap
        }
        return result
    }

    fun writeHtmlGallery(): File {
        val snapshot = synchronized(entries) {
            entries.sortedWith(compareBy<ScreenshotEntry> { it.sequence }.thenBy { it.theme.ordinal })
        }
        val rootDir = outputRootDir()
        val indexFile = File(rootDir, "index.html")
        val manifestFile = File(rootDir, "manifest.json")

        manifestFile.writeText(buildManifestJson(snapshot))
        indexFile.writeText(buildGalleryHtml(snapshot))
        return indexFile
    }

    private fun buildManifestJson(items: List<ScreenshotEntry>): String {
        val rows = items.joinToString(",\n") { entry ->
            """  {
    "sequence": ${entry.sequence},
    "section": "${escapeJson(entry.section)}",
    "stepKey": "${escapeJson(entry.stepKey)}",
    "title": "${escapeJson(entry.title)}",
    "description": "${escapeJson(entry.description)}",
    "simulatedDate": "${entry.simulatedDate}",
    "theme": "${entry.theme.dirName}",
    "path": "${escapeJson(entry.relativePath)}",
    "widthPx": ${entry.widthPx},
    "heightPx": ${entry.heightPx}
  }"""
        }
        return "[\n$rows\n]\n"
    }

    private fun buildGalleryHtml(items: List<ScreenshotEntry>): String {
        val stepsByKey = linkedMapOf<String, MutableMap<ScreenshotThemeVariant, ScreenshotEntry>>()
        items.forEach { entry ->
            stepsByKey.getOrPut(entry.stepKey) { linkedMapOf() }[entry.theme] = entry
        }

        val sections = linkedMapOf<String, MutableList<Pair<String, Map<ScreenshotThemeVariant, ScreenshotEntry>>>>()
        stepsByKey.forEach { (stepKey, variants) ->
            val primary = variants[ScreenshotThemeVariant.LIGHT] ?: variants.values.first()
            sections.getOrPut(primary.section) { mutableListOf() }.add(stepKey to variants)
        }

        val sectionsHtml = buildString {
            sections.forEach { (sectionName, steps) ->
                appendLine("""    <section class="journey-section">""")
                appendLine("""      <h2 class="section-heading">${escapeHtml(sectionName)}</h2>""")
                steps.forEach { (_, variants) ->
                    val primary = variants[ScreenshotThemeVariant.LIGHT] ?: variants.values.first()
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
                    listOf(ScreenshotThemeVariant.LIGHT, ScreenshotThemeVariant.DARK).forEach { theme ->
                        val shot = variants[theme]
                        if (shot != null) {
                            appendLine("""          <figure class="shot-frame ${theme.dirName}">""")
                            appendLine("""            <figcaption>${escapeHtml(theme.label)} <span>${shot.widthPx}×${shot.heightPx}</span></figcaption>""")
                            appendLine(
                                """            <img src="${escapeHtml(shot.relativePath)}" alt="${escapeHtml("${shot.title} (${theme.dirName})")}" loading="lazy" onclick="openLightbox(this.src, '${escapeJs("$seqLabel · ${shot.title} — ${theme.label} ($formattedDate)")}')" />"""
                            )
                            appendLine("""          </figure>""")
                        }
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
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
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
      }
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      padding: 28px 24px 64px;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      background: var(--bg);
      color: var(--text);
      line-height: 1.45;
    }
    .page-header {
      max-width: 1120px;
      margin: 0 auto 28px;
      padding-bottom: 18px;
      border-bottom: 1px solid var(--border);
    }
    .page-header h1 {
      margin: 0 0 6px;
      font-size: 28px;
      letter-spacing: -0.02em;
    }
    .page-header p {
      margin: 0;
      color: var(--muted);
      font-size: 14px;
    }
    main {
      max-width: 1120px;
      margin: 0 auto;
    }
    .journey-section {
      margin-bottom: 36px;
    }
    .section-heading {
      font-size: 14px;
      text-transform: uppercase;
      letter-spacing: 0.08em;
      color: var(--muted);
      margin: 0 0 14px;
    }
    .step-card {
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 18px 20px 20px;
      margin-bottom: 20px;
    }
    .step-title-row {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 10px;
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
      font-size: 18px;
      flex: 1;
    }
    .date-pill {
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 12px;
      padding: 3px 10px;
      border-radius: 999px;
      border: 1px solid var(--border);
      color: var(--muted);
    }
    .step-desc {
      margin: 0 0 16px;
      font-size: 14px;
      color: var(--muted);
    }
    .pair-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
      gap: 18px;
    }
    .shot-frame {
      margin: 0;
      background: var(--surface-alt);
      border: 1px solid var(--border);
      border-radius: 14px;
      padding: 12px;
      display: flex;
      flex-direction: column;
      gap: 10px;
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
      background: rgba(10, 10, 10, 0.88);
      display: none;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      padding: 24px;
      z-index: 999;
    }
    #lightbox.open { display: flex; }
    #lightbox img {
      max-height: 86vh;
      max-width: 92vw;
      border-radius: 14px;
      box-shadow: 0 24px 64px rgba(0, 0, 0, 0.55);
    }
    #lightbox-caption {
      color: #f3efe7;
      margin-top: 14px;
      font-size: 14px;
      text-align: center;
    }
  </style>
</head>
<body>
  <header class="page-header">
    <h1>Seshat UI Screenshot Gallery</h1>
    <p>${stepsByKey.size} user-flow states captured across Light and Dark phone themes (${items.size} PNGs total). Click any screenshot to inspect full resolution.</p>
  </header>
  <main>
$sectionsHtml  </main>
  <div id="lightbox" onclick="closeLightbox()">
    <img id="lightbox-img" src="" alt="" />
    <div id="lightbox-caption"></div>
  </div>
  <script>
    function openLightbox(src, caption) {
      document.getElementById('lightbox-img').src = src;
      document.getElementById('lightbox-caption').textContent = caption;
      document.getElementById('lightbox').classList.add('open');
    }
    function closeLightbox() {
      document.getElementById('lightbox').classList.remove('open');
    }
    document.addEventListener('keydown', function(e) {
      if (e.key === 'Escape') closeLightbox();
    });
  </script>
</body>
</html>
"""
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    private fun escapeJs(text: String): String =
        text.replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", " ")

    private fun escapeJson(text: String): String =
        text.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
}

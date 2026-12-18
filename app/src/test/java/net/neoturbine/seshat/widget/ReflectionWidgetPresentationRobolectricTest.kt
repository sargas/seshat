package net.neoturbine.seshat.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import net.neoturbine.seshat.MainActivity
import net.neoturbine.seshat.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReflectionWidgetPresentationRobolectricTest {
    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h915dp-notnight-xxhdpi")
    fun `all widget states and preview render cleanly in light theme without exposing private data`() {
        verifyAllStates(themeDir = "light")
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h915dp-night-xxhdpi")
    fun `all widget states and preview render cleanly in dark theme without exposing private data`() {
        verifyAllStates(themeDir = "dark")
    }

    @SuppressLint("ThreadConstraint")
    private fun verifyAllStates(themeDir: String) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launchIntent = ReflectionWidgetRenderer.createLaunchPendingIntent(context, MainActivity::class.java)
        val widthPx = dpToPx(context, WIDGET_WIDTH_DP)
        val heightPx = dpToPx(context, WIDGET_HEIGHT_DP)
        val minWidthPx = dpToPx(context, WIDGET_MIN_WIDTH_DP)
        val minHeightPx = dpToPx(context, WIDGET_MIN_HEIGHT_DP)

        for (state in ReflectionWidgetState.entries) {
            val spec = ReflectionWidgetRenderer.visualSpecFor(state)
            val remoteViews = ReflectionWidgetRenderer.buildRemoteViews(context, state, launchIntent)
            val parent = FrameLayout(context)
            val view = remoteViews.apply(context, parent)

            val titleView = view.findViewById<TextView>(R.id.widget_title)
            val subtitleView = view.findViewById<TextView>(R.id.widget_subtitle)
            val badgeView = view.findViewById<View>(R.id.widget_badge)
            val title = titleView.text.toString()
            val subtitle = subtitleView.text.toString()
            val contentDescription = view.findViewById<View>(R.id.widget_root).contentDescription?.toString()

            assertEquals(context.getString(spec.titleRes), title)
            assertEquals(context.getString(spec.subtitleRes), subtitle)
            assertEquals(context.getString(spec.contentDescriptionRes), contentDescription)

            // Guard against accidental counts, emails, or private journal copy
            assertFalse("Widget title must not expose counts: $title", title.any(Char::isDigit))
            assertFalse("Widget subtitle must not expose counts: $subtitle", subtitle.any(Char::isDigit))
            assertFalse("Widget must not expose emails", title.contains("@") || subtitle.contains("@"))

            // Verify declared minimum resize bounds fit badge and text without clipping
            renderViewToBitmap(view, minWidthPx, minHeightPx)
            assertTrue("Badge clipped vertically at minHeight for $state", badgeView.bottom <= minHeightPx)
            assertTrue("Title clipped horizontally at minWidth for $state", titleView.width > 0)
            assertTrue("Subtitle clipped horizontally at minWidth for $state", subtitleView.width > 0)
            assertTrue("Title clipped vertically at minHeight for $state", titleView.measuredHeight <= minHeightPx)
            assertTrue(
                "Subtitle clipped vertically at minHeight for $state",
                subtitleView.measuredHeight <= minHeightPx,
            )

            val bitmap = renderViewToBitmap(view, widthPx, heightPx)
            assertNonBlankBitmap(bitmap, "${state.name} ($themeDir)")
            saveScreenshotIfEnabled(themeDir = themeDir, fileName = "${state.name.lowercase()}.png", bitmap = bitmap)
        }

        // Verify picker preview layout renders cleanly too
        val previewView =
            LayoutInflater.from(context).inflate(R.layout.widget_reflection_status_preview, FrameLayout(context), false)
        assertNotNull(previewView)
        val previewBitmap = renderViewToBitmap(previewView, widthPx, heightPx)
        assertNonBlankBitmap(previewBitmap, "preview ($themeDir)")
        saveScreenshotIfEnabled(themeDir = themeDir, fileName = "preview.png", bitmap = previewBitmap)
    }

    private fun renderViewToBitmap(
        view: View,
        widthPx: Int,
        heightPx: Int,
    ): Bitmap {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        view.measure(widthSpec, heightSpec)
        view.layout(0, 0, widthPx, heightPx)
        val bitmap = createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        return bitmap
    }

    private fun assertNonBlankBitmap(
        bitmap: Bitmap,
        label: String,
    ) {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val distinctColors = pixels.toSet()
        assertTrue("Expected visible rendered pixels for $label", distinctColors.size > 1)
    }

    private fun saveScreenshotIfEnabled(
        themeDir: String,
        fileName: String,
        bitmap: Bitmap,
    ) {
        val screenshotRoot = System.getProperty("seshat.screenshotDir") ?: return
        val outputDir = File(screenshotRoot, "widget/$themeDir").apply { mkdirs() }
        val outputFile = File(outputDir, fileName)
        FileOutputStream(outputFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, stream)
        }
        assertTrue("Widget screenshot should exist at ${outputFile.absolutePath}", outputFile.length() > 0L)
    }

    private fun dpToPx(
        context: Context,
        dp: Int,
    ): Int = (dp * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val WIDGET_MIN_WIDTH_DP = 180
        const val WIDGET_MIN_HEIGHT_DP = 60
        const val WIDGET_WIDTH_DP = 200
        const val WIDGET_HEIGHT_DP = 76
        const val PNG_QUALITY = 100
    }
}

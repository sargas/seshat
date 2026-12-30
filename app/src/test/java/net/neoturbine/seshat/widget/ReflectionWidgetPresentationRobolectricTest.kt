package net.neoturbine.seshat.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import net.neoturbine.seshat.R
import net.neoturbine.seshat.app.AppLaunchIntentContract
import net.neoturbine.seshat.testutil.WIDGET_HEIGHT_DP
import net.neoturbine.seshat.testutil.WIDGET_MIN_HEIGHT_DP
import net.neoturbine.seshat.testutil.WIDGET_MIN_WIDTH_DP
import net.neoturbine.seshat.testutil.WIDGET_WIDTH_DP
import net.neoturbine.seshat.testutil.dpToPx
import net.neoturbine.seshat.testutil.renderViewToBitmap
import net.neoturbine.seshat.testutil.withWidgetConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-notnight-xxhdpi")
class ReflectionWidgetPresentationRobolectricTest {
    @Test
    fun `initial and preview layouts use flattened badge ImageView and matching state defaults`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val initialView =
            LayoutInflater.from(context).inflate(R.layout.widget_reflection_status, FrameLayout(context), false)
        val initialIcon = initialView.findViewById<ImageView>(R.id.widget_icon)
        assertNotNull(initialIcon)
        assertNull(
            "Badge must be flattened without a FrameLayout wrapper",
            initialView.findViewById<ViewGroup>(R.id.widget_root).children.firstOrNull { it is FrameLayout },
        )
        assertEquals(R.drawable.ic_cloud_off, shadowOf(initialIcon.drawable).createdFromResId)
        assertEquals(
            context.getString(ReflectionWidgetState.UNAVAILABLE.titleRes),
            initialView.findViewById<TextView>(R.id.widget_title).text.toString(),
        )
        assertEquals(
            context.getString(ReflectionWidgetState.UNAVAILABLE.subtitleRes),
            initialView.findViewById<TextView>(R.id.widget_subtitle).text.toString(),
        )
        assertEquals(
            context.getString(ReflectionWidgetState.UNAVAILABLE.contentDescriptionRes),
            initialView.contentDescription.toString(),
        )

        val previewView =
            LayoutInflater.from(context).inflate(R.layout.widget_reflection_status_preview, FrameLayout(context), false)
        val previewIcon = previewView.findViewById<ImageView>(R.id.widget_icon)
        assertNotNull(previewIcon)
        assertNull(
            "Preview badge must be flattened without a FrameLayout wrapper",
            (previewView as ViewGroup).children.firstOrNull { it is FrameLayout },
        )
        assertEquals(R.drawable.ic_menu_book_outlined, shadowOf(previewIcon.drawable).createdFromResId)
        assertEquals(
            context.getString(ReflectionWidgetState.DAILY_PENDING.contentDescriptionRes),
            previewView.contentDescription.toString(),
        )
    }

    @Test
    fun `all widget states and preview render cleanly across light dark and 2x font scale without clipping`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val configurations =
            listOf(
                Triple("light", false, 1.0f),
                Triple("dark", true, 1.0f),
                Triple("light-2x", false, 2.0f),
            )
        configurations.forEach { (label, nightMode, fontScale) ->
            verifyAllStates(
                context = baseContext.withWidgetConfiguration(nightMode = nightMode, fontScale = fontScale),
                label = label,
            )
        }
    }

    @SuppressLint("ThreadConstraint")
    private fun verifyAllStates(
        context: Context,
        label: String,
    ) {
        val launchIntent = AppLaunchIntentContract.createLaunchPendingIntent(context, openReflection = false)
        val widthPx = dpToPx(context, WIDGET_WIDTH_DP)
        val heightPx = dpToPx(context, WIDGET_HEIGHT_DP)
        val minWidthPx = dpToPx(context, WIDGET_MIN_WIDTH_DP)
        val minHeightPx = dpToPx(context, WIDGET_MIN_HEIGHT_DP)

        for (state in ReflectionWidgetState.entries) {
            val expectedOpensReflection =
                state == ReflectionWidgetState.MONTHLY_PENDING || state == ReflectionWidgetState.DAILY_PENDING
            assertEquals(expectedOpensReflection, state.opensReflection)

            val remoteViews = ReflectionWidgetRenderer.buildRemoteViews(context, state, launchIntent)
            val parent = FrameLayout(context)
            val view = remoteViews.apply(context, parent)

            val titleView = view.findViewById<TextView>(R.id.widget_title)
            val subtitleView = view.findViewById<TextView>(R.id.widget_subtitle)
            val badgeView = view.findViewById<ImageView>(R.id.widget_icon)
            val textContainer = view.findViewById<View>(R.id.widget_text_container)
            val title = titleView.text.toString()
            val subtitle = subtitleView.text.toString()
            val contentDescription = view.findViewById<View>(R.id.widget_root).contentDescription?.toString()

            assertEquals(context.getString(state.titleRes), title)
            assertEquals(context.getString(state.subtitleRes), subtitle)
            assertEquals(context.getString(state.contentDescriptionRes), contentDescription)
            assertEquals(state.iconRes, shadowOf(badgeView.drawable).createdFromResId)

            // Guard against accidental counts, emails, or private journal copy
            assertFalse("Widget title must not expose counts: $title", title.any(Char::isDigit))
            assertFalse("Widget subtitle must not expose counts: $subtitle", subtitle.any(Char::isDigit))
            assertFalse("Widget must not expose emails", title.contains("@") || subtitle.contains("@"))

            // Verify declared minimum resize bounds fit badge and both text lines without clipping
            renderViewToBitmap(view, minWidthPx, minHeightPx)
            val verticalPadding = view.paddingTop + view.paddingBottom
            assertTrue("Badge clipped vertically at minHeight for $state ($label)", badgeView.bottom <= minHeightPx)
            assertTrue("Title clipped horizontally at minWidth for $state ($label)", titleView.width > 0)
            assertTrue("Subtitle clipped horizontally at minWidth for $state ($label)", subtitleView.width > 0)
            assertTrue(
                "Text container exceeded minHeight for $state ($label)",
                textContainer.measuredHeight + verticalPadding <= minHeightPx,
            )
            assertTrue(
                "Title clipped vertically at minHeight for $state ($label)",
                titleView.height >= titleView.lineHeight && titleView.bottom <= textContainer.height,
            )
            assertTrue(
                "Subtitle clipped vertically at minHeight for $state ($label)",
                subtitleView.height >= subtitleView.lineHeight && subtitleView.bottom <= textContainer.height,
            )

            val bitmap = renderViewToBitmap(view, widthPx, heightPx)
            assertNonBlankBitmap(bitmap, "${state.name} ($label)")
        }

        // Verify picker preview layout renders cleanly too
        val previewView =
            LayoutInflater.from(context).inflate(R.layout.widget_reflection_status_preview, FrameLayout(context), false)
        assertNotNull(previewView)
        val previewBitmap = renderViewToBitmap(previewView, widthPx, heightPx)
        assertNonBlankBitmap(previewBitmap, "preview ($label)")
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
}

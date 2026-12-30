package net.neoturbine.seshat.testutil

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.core.graphics.createBitmap

internal const val WIDGET_MIN_WIDTH_DP = 180
internal const val WIDGET_MIN_HEIGHT_DP = 60
internal const val WIDGET_WIDTH_DP = 200
internal const val WIDGET_HEIGHT_DP = 76

internal fun renderViewToBitmap(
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

internal fun dpToPx(
    context: Context,
    dp: Int,
): Int = (dp * context.resources.displayMetrics.density).toInt()

internal fun Context.withWidgetConfiguration(
    nightMode: Boolean,
    fontScale: Float = 1.0f,
): Context {
    val nightFlag =
        if (nightMode) {
            Configuration.UI_MODE_NIGHT_YES
        } else {
            Configuration.UI_MODE_NIGHT_NO
        }
    val config =
        Configuration(resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightFlag
            this.fontScale = fontScale
        }
    return createConfigurationContext(config)
}

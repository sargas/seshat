package net.neoturbine.seshat.ui.theme

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.ResourceFont
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import net.neoturbine.seshat.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Verifies that Seshat's bundled font resources are true OpenType variable fonts with a `wght`
 * axis covering every weight mapped in [SeshatTypography], that each [FontFamily] pairs every
 * declared [FontWeight] with a matching `FontVariation.Settings` `wght` value, and that Compose
 * resolves distinct [Typeface] weights cleanly at runtime.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ThemeTypographyTest {
    @Test
    fun `every bundled font family maps Normal Medium SemiBold and Bold with matching wght variation settings`() {
        val families =
            listOf(
                "Newsreader" to (NewsreaderFontFamily to R.font.newsreader),
                "Plus Jakarta Sans" to (PlusJakartaSansFontFamily to R.font.plus_jakarta_sans),
                "JetBrains Mono" to (JetBrainsMonoFontFamily to R.font.jetbrains_mono),
            )
        val expectedWeights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
        val density = Density(density = 1f, fontScale = 1f)

        families.forEach { (familyName, pair) ->
            val (family, expectedResId) = pair
            val fontList = family as? FontListFontFamily
            assertNotNull("$familyName must be a FontListFontFamily", fontList)

            val resourceFonts = fontList!!.fonts.filterIsInstance<ResourceFont>()
            assertEquals(
                "$familyName should declare ${expectedWeights.size} ResourceFont entries",
                expectedWeights.size,
                resourceFonts.size,
            )

            val mappedWeights = resourceFonts.map { it.weight }
            assertEquals("$familyName mapped weights mismatch", expectedWeights, mappedWeights)

            resourceFonts.forEach { font ->
                assertEquals("$familyName resource ID mismatch for ${font.weight}", expectedResId, font.resId)
                val wghtSetting =
                    font.variationSettings.settings.singleOrNull { it.axisName == WGHT_AXIS_TAG }
                assertNotNull(
                    "$familyName weight ${font.weight.weight} must define a '$WGHT_AXIS_TAG' variation setting",
                    wghtSetting,
                )
                assertEquals(
                    "$familyName weight ${font.weight.weight} must match its '$WGHT_AXIS_TAG' axis value",
                    font.weight.weight.toFloat(),
                    wghtSetting!!.toVariationValue(density),
                    0.01f,
                )
            }
        }
    }

    @Test
    fun `every SeshatTypography text style uses a weight explicitly registered in its font family`() {
        val styles =
            listOf(
                "displayLarge" to SeshatTypography.displayLarge,
                "displayMedium" to SeshatTypography.displayMedium,
                "displaySmall" to SeshatTypography.displaySmall,
                "headlineLarge" to SeshatTypography.headlineLarge,
                "headlineMedium" to SeshatTypography.headlineMedium,
                "headlineSmall" to SeshatTypography.headlineSmall,
                "titleLarge" to SeshatTypography.titleLarge,
                "titleMedium" to SeshatTypography.titleMedium,
                "titleSmall" to SeshatTypography.titleSmall,
                "bodyLarge" to SeshatTypography.bodyLarge,
                "bodyMedium" to SeshatTypography.bodyMedium,
                "bodySmall" to SeshatTypography.bodySmall,
                "labelLarge" to SeshatTypography.labelLarge,
                "labelMedium" to SeshatTypography.labelMedium,
                "labelSmall" to SeshatTypography.labelSmall,
            )

        styles.forEach { (styleName, style) ->
            val family = style.fontFamily as? FontListFontFamily
            assertNotNull("$styleName must reference a bundled FontListFontFamily", family)

            val declaredWeights = family!!.fonts.map { it.weight }.toSet()
            val styleWeight = style.fontWeight ?: FontWeight.Normal
            assertTrue(
                "$styleName requests weight ${styleWeight.weight}, but family only declares $declaredWeights",
                styleWeight in declaredWeights,
            )
        }
    }

    @Test
    fun `bundled TTF resources are OpenType variable fonts whose wght axis covers 400 to 700`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bundledFonts =
            listOf(
                "newsreader.ttf" to R.font.newsreader,
                "plus_jakarta_sans.ttf" to R.font.plus_jakarta_sans,
                "jetbrains_mono.ttf" to R.font.jetbrains_mono,
            )

        bundledFonts.forEach { (fileName, resId) ->
            val wghtRange = readVariableWghtAxisRange(context, resId)
            assertNotNull("$fileName must include an OpenType fvar '$WGHT_AXIS_TAG' axis", wghtRange)
            val (minWeight, maxWeight) = wghtRange!!
            assertTrue(
                "$fileName '$WGHT_AXIS_TAG' min ($minWeight) must be <= ${FontWeight.Normal.weight}",
                minWeight <= FontWeight.Normal.weight.toFloat(),
            )
            assertTrue(
                "$fileName '$WGHT_AXIS_TAG' max ($maxWeight) must be >= ${FontWeight.Bold.weight}",
                maxWeight >= FontWeight.Bold.weight.toFloat(),
            )
        }
    }

    @Test
    fun `Compose FontFamily Resolver resolves distinct Typeface weights for each bundled family`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = createFontFamilyResolver(context)
        val families =
            listOf(
                "Newsreader" to NewsreaderFontFamily,
                "Plus Jakarta Sans" to PlusJakartaSansFontFamily,
                "JetBrains Mono" to JetBrainsMonoFontFamily,
            )
        val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

        families.forEach { (familyName, family) ->
            val resolvedTypefaces =
                weights.map { weight ->
                    val resolved =
                        resolver
                            .resolve(fontFamily = family, fontWeight = weight)
                            .value as? Typeface
                    assertNotNull("$familyName failed to resolve Typeface for weight ${weight.weight}", resolved)
                    weight to resolved!!
                }

            val distinctTypefaces = resolvedTypefaces.map { it.second }.toSet()
            assertEquals(
                "$familyName should resolve distinct Typeface instances per mapped weight",
                weights.size,
                distinctTypefaces.size,
            )

            val inkByWeight = resolvedTypefaces.map { (w, tf) -> w to measureInkPixels(tf) }
            val details = inkByWeight.joinToString { (w, ink) -> "w=${w.weight}(ink=$ink)" }
            assertTrue(
                "$familyName expected rendered glyphs with non-zero ink, got: $details",
                inkByWeight.all { (_, ink) -> ink > 0 },
            )
            assertTrue(
                "$familyName expected strictly heavier rendered ink across weights, got: $details",
                inkByWeight.zipWithNext().all { (lighter, heavier) -> heavier.second > lighter.second },
            )
        }
    }

    private fun measureInkPixels(typeface: Typeface): Int {
        val bitmap = createBitmap(RENDER_WIDTH_PX, RENDER_HEIGHT_PX)
        try {
            val canvas = Canvas(bitmap)
            val paint =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = SAMPLE_TEXT_SIZE_PX
                    this.typeface = typeface
                }
            canvas.drawText(SAMPLE_GLYPH_TEXT, SAMPLE_ORIGIN_X, SAMPLE_BASELINE_Y, paint)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return pixels.sumOf { (it ushr ALPHA_SHIFT) and BYTE_MASK }
        } finally {
            bitmap.recycle()
        }
    }

    @SuppressLint("ResourceType")
    private fun readVariableWghtAxisRange(
        context: Context,
        @FontRes resId: Int,
    ): Pair<Float, Float>? {
        val bytes = context.resources.openRawResource(resId).use { it.readBytes() }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val numTables = buffer.getShort(SFNT_NUM_TABLES_OFFSET).toInt() and UNSIGNED_SHORT_MASK

        var fvarOffset = -1
        for (i in 0 until numTables) {
            val recordOffset = SFNT_HEADER_SIZE + (i * SFNT_TABLE_RECORD_SIZE)
            val tag = readAsciiTag(bytes, recordOffset)
            if (tag == FVAR_TABLE_TAG) {
                fvarOffset = buffer.getInt(recordOffset + SFNT_RECORD_OFFSET_FIELD)
                break
            }
        }
        if (fvarOffset < 0) return null

        val axesArrayOffset = buffer.getShort(fvarOffset + FVAR_AXES_OFFSET_FIELD).toInt() and UNSIGNED_SHORT_MASK
        val axisCount = buffer.getShort(fvarOffset + FVAR_AXIS_COUNT_FIELD).toInt() and UNSIGNED_SHORT_MASK
        val axisSize = buffer.getShort(fvarOffset + FVAR_AXIS_SIZE_FIELD).toInt() and UNSIGNED_SHORT_MASK

        for (axisIndex in 0 until axisCount) {
            val axisOffset = fvarOffset + axesArrayOffset + (axisIndex * axisSize)
            if (readAsciiTag(bytes, axisOffset) == WGHT_AXIS_TAG) {
                val minFixed = buffer.getInt(axisOffset + FVAR_AXIS_MIN_FIELD)
                val maxFixed = buffer.getInt(axisOffset + FVAR_AXIS_MAX_FIELD)
                return (minFixed / FIXED_16_16_SCALE) to (maxFixed / FIXED_16_16_SCALE)
            }
        }
        return null
    }

    private fun readAsciiTag(
        bytes: ByteArray,
        offset: Int,
    ): String = String(bytes, offset, TAG_BYTE_LENGTH, Charsets.US_ASCII)

    private companion object {
        const val FVAR_TABLE_TAG = "fvar"
        const val WGHT_AXIS_TAG = "wght"
        const val TAG_BYTE_LENGTH = 4
        const val SFNT_NUM_TABLES_OFFSET = 4
        const val SFNT_HEADER_SIZE = 12
        const val SFNT_TABLE_RECORD_SIZE = 16
        const val SFNT_RECORD_OFFSET_FIELD = 8
        const val FVAR_AXES_OFFSET_FIELD = 4
        const val FVAR_AXIS_COUNT_FIELD = 8
        const val FVAR_AXIS_SIZE_FIELD = 10
        const val FVAR_AXIS_MIN_FIELD = 4
        const val FVAR_AXIS_MAX_FIELD = 12
        const val UNSIGNED_SHORT_MASK = 0xFFFF
        const val FIXED_16_16_SCALE = 65_536f
        const val RENDER_WIDTH_PX = 320
        const val RENDER_HEIGHT_PX = 96
        const val SAMPLE_TEXT_SIZE_PX = 48f
        const val SAMPLE_ORIGIN_X = 8f
        const val SAMPLE_BASELINE_Y = 64f
        const val SAMPLE_GLYPH_TEXT = "Seshat 01"
        const val ALPHA_SHIFT = 24
        const val BYTE_MASK = 0xFF
    }
}

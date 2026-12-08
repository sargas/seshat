package net.neoturbine.seshat.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.ResourceFont
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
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

/**
 * Verifies that each bundled [FontFamily] pairs every declared [FontWeight] with a matching
 * `FontVariation.Settings` `wght` value, that every style in [SeshatTypography] uses a registered
 * weight, and that Compose resolves distinct [Typeface] weights cleanly at runtime.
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
                    resolved!!
                }

            val distinctTypefaces = resolvedTypefaces.toSet()
            assertEquals(
                "$familyName should resolve distinct Typeface instances per mapped weight",
                weights.size,
                distinctTypefaces.size,
            )
        }
    }

    private companion object {
        const val WGHT_AXIS_TAG = "wght"
    }
}

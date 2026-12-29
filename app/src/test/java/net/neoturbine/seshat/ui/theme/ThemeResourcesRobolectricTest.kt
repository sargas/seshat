package net.neoturbine.seshat.ui.theme

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.test.core.app.ApplicationProvider
import net.neoturbine.seshat.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ThemeResourcesRobolectricTest {
    @Test
    @Config(qualifiers = "notnight")
    fun `light theme windowBackground and splash screen match Archival Parchment`() {
        assertThemeBackgrounds(ParchmentBackground.toArgb())
    }

    @Test
    @Config(qualifiers = "night")
    fun `dark theme windowBackground and splash screen match Evening Desk`() {
        assertThemeBackgrounds(ObsidianBackground.toArgb())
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

    @Test
    fun `manifest defaults firebase_crashlytics_collection_enabled metadata to false`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfo =
            context.packageManager.getApplicationInfo(
                context.packageName,
                PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
            )
        val metaData = requireNotNull(appInfo.metaData)
        assertTrue(metaData.containsKey("firebase_crashlytics_collection_enabled"))
        assertFalse(metaData.getBoolean("firebase_crashlytics_collection_enabled", true))
    }

    private fun assertThemeBackgrounds(expectedArgb: Int) {
        val app = RuntimeEnvironment.getApplication()
        val themedContext = ContextThemeWrapper(app, R.style.Theme_Seshat)
        assertThemeColorAttr(themedContext, android.R.attr.windowBackground, expectedArgb)
        assertThemeColorAttr(themedContext, android.R.attr.windowSplashScreenBackground, expectedArgb)

        val startingContext = ContextThemeWrapper(app, R.style.Theme_Seshat_Starting)
        assertThemeColorAttr(
            startingContext,
            androidx.core.splashscreen.R.attr.windowSplashScreenBackground,
            expectedArgb,
        )
        assertThemeResourceAttr(
            startingContext,
            androidx.core.splashscreen.R.attr.postSplashScreenTheme,
            R.style.Theme_Seshat,
        )
    }

    private fun assertThemeColorAttr(
        context: Context,
        attrRes: Int,
        expectedArgb: Int,
    ) {
        val typedValue = TypedValue()
        val resolved = context.theme.resolveAttribute(attrRes, typedValue, true)
        assertTrue("Expected theme attribute $attrRes to resolve", resolved)
        assertEquals(expectedArgb, typedValue.data)
    }

    private fun assertThemeResourceAttr(
        context: Context,
        attrRes: Int,
        expectedResId: Int,
    ) {
        val typedValue = TypedValue()
        val resolved = context.theme.resolveAttribute(attrRes, typedValue, true)
        assertTrue("Expected theme attribute $attrRes to resolve", resolved)
        assertEquals(expectedResId, typedValue.resourceId)
    }
}

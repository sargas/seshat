package net.neoturbine.seshat.ui.theme

import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import androidx.compose.ui.graphics.toArgb
import net.neoturbine.seshat.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ThemeResourcesRobolectricTest {
    @Test
    @Config(sdk = [36], qualifiers = "notnight")
    fun `light theme windowBackground and splash screen match Archival Parchment`() {
        val app = RuntimeEnvironment.getApplication()
        val themedContext = ContextThemeWrapper(app, R.style.Theme_Seshat)
        assertThemeColorAttr(themedContext, android.R.attr.windowBackground, ParchmentBackground.toArgb())
        assertThemeColorAttr(
            themedContext,
            android.R.attr.windowSplashScreenBackground,
            ParchmentBackground.toArgb(),
        )

        val startingContext = ContextThemeWrapper(app, R.style.Theme_Seshat_Starting)
        assertThemeColorAttr(
            startingContext,
            androidx.core.splashscreen.R.attr.windowSplashScreenBackground,
            ParchmentBackground.toArgb(),
        )
        assertThemeResourceAttr(
            startingContext,
            androidx.core.splashscreen.R.attr.postSplashScreenTheme,
            R.style.Theme_Seshat,
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "night")
    fun `dark theme windowBackground and splash screen match Evening Desk`() {
        val app = RuntimeEnvironment.getApplication()
        val themedContext = ContextThemeWrapper(app, R.style.Theme_Seshat)
        assertThemeColorAttr(themedContext, android.R.attr.windowBackground, ObsidianBackground.toArgb())
        assertThemeColorAttr(
            themedContext,
            android.R.attr.windowSplashScreenBackground,
            ObsidianBackground.toArgb(),
        )

        val startingContext = ContextThemeWrapper(app, R.style.Theme_Seshat_Starting)
        assertThemeColorAttr(
            startingContext,
            androidx.core.splashscreen.R.attr.windowSplashScreenBackground,
            ObsidianBackground.toArgb(),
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

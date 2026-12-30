package net.neoturbine.seshat.presentation

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.navigation.compose.rememberNavController
import net.neoturbine.seshat.presentation.adaptive.SeshatWindowLayout
import net.neoturbine.seshat.testutil.SeshatUiTestHarness
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SeshatNavigationTransitionsRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private data class PredictiveBackEdge(
        val label: String,
        val swipeEdge: Int,
        val startX: Float,
        val midX: Float,
        val expectPositiveDelta: Boolean,
    )

    private fun navigateToSettingsFromFeed() {
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }

    private fun assertPredictiveBackSlidesHorizontally(edge: PredictiveBackEdge) {
        val initialBounds = composeTestRule.onNodeWithTag("settings_screen").getUnclippedBoundsInRoot()

        composeTestRule.runOnUiThread {
            val dispatcher = composeTestRule.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(
                BackEventCompat(
                    touchX = edge.startX,
                    touchY = 200f,
                    progress = 0f,
                    swipeEdge = edge.swipeEdge,
                ),
            )
            dispatcher.dispatchOnBackProgressed(
                BackEventCompat(
                    touchX = edge.midX,
                    touchY = 200f,
                    progress = 0.5f,
                    swipeEdge = edge.swipeEdge,
                ),
            )
        }
        composeTestRule.waitForIdle()

        val midSwipeBounds = composeTestRule.onNodeWithTag("settings_screen").getUnclippedBoundsInRoot()

        assertEquals(
            "${edge.label} predictive back should not scale down Settings width",
            initialBounds.width.value,
            midSwipeBounds.width.value,
            1f,
        )
        assertEquals(
            "${edge.label} predictive back should not scale down Settings height",
            initialBounds.height.value,
            midSwipeBounds.height.value,
            1f,
        )
        if (edge.expectPositiveDelta) {
            assertTrue(
                "${edge.label} predictive back should slide Settings to the right " +
                    "(was ${initialBounds.left}, now ${midSwipeBounds.left})",
                midSwipeBounds.left > initialBounds.left + 1.dp,
            )
        } else {
            assertTrue(
                "${edge.label} predictive back should slide Settings to the left " +
                    "(was ${initialBounds.left}, now ${midSwipeBounds.left})",
                midSwipeBounds.left < initialBounds.left - 1.dp,
            )
        }

        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `predictive back from left and right edges slides settings horizontally without shrinking`() {
        val harness = SeshatUiTestHarness()
        composeTestRule.setContent {
            SeshatTheme {
                SeshatApp(
                    viewModelFactory = harness.viewModelFactory,
                    viewModel = harness.journalViewModel,
                )
            }
        }
        composeTestRule.waitForIdle()

        val edges =
            listOf(
                PredictiveBackEdge(
                    label = "Left-edge",
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    startX = 0f,
                    midX = 120f,
                    expectPositiveDelta = true,
                ),
                PredictiveBackEdge(
                    label = "Right-edge",
                    swipeEdge = BackEventCompat.EDGE_RIGHT,
                    startX = 400f,
                    midX = 280f,
                    expectPositiveDelta = false,
                ),
            )
        edges.forEach { edge ->
            navigateToSettingsFromFeed()
            assertPredictiveBackSlidesHorizontally(edge)
        }
    }

    @Test
    fun `settings destination paints an opaque theme background over underlying content`() {
        val harness = SeshatUiTestHarness()
        val backdropColor = Color.Magenta
        var expectedBackgroundColor: Color = Color.Unspecified

        composeTestRule.setContent {
            SeshatTheme(darkTheme = false, dynamicColor = false) {
                expectedBackgroundColor = MaterialTheme.colorScheme.background
                val navController = rememberNavController()
                val snackbarHostState = remember { SnackbarHostState() }
                val coroutineScope = rememberCoroutineScope()
                val snackbarController = rememberSeshatSnackbarController(snackbarHostState, coroutineScope)
                val navigator = rememberSeshatNavigator(navController)

                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(backdropColor),
                ) {
                    SeshatNavigationGraph(
                        navController = navController,
                        viewModelFactory = harness.viewModelFactory,
                        journalUiStateFlow = harness.journalViewModel.uiState,
                        captureTextFlow = harness.journalViewModel.captureText,
                        onJournalIntent = harness.journalViewModel::onIntent,
                        windowLayout = SeshatWindowLayout.CompactPortrait,
                        navigator = navigator,
                        snackbarController = snackbarController,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("header_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("menu_settings").performClick()
        composeTestRule.waitForIdle()

        val pixelMap = composeTestRule.onNodeWithTag("settings_screen").captureToImage().toPixelMap()
        val topLeftPixel = pixelMap[2, 2]
        assertNotEquals(
            "Settings destination should not let underlying backdrop bleed through",
            backdropColor,
            topLeftPixel,
        )
        assertEquals(
            "Settings destination should paint MaterialTheme.colorScheme.background",
            expectedBackgroundColor,
            topLeftPixel,
        )
    }
}

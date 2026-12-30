package net.neoturbine.seshat.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalProvidableLocaleList
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.intl.LocaleList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class JournalDateFormattersRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val sampleDate = LocalDate.of(2026, Month.DECEMBER, 3)
    private val sampleMonth = YearMonth.of(2026, Month.NOVEMBER)

    @Test
    fun `formats dates and months in US English order`() {
        assertEquals("Dec 3", formatShortMonthDay(sampleDate, Locale.US))
        assertEquals("Dec 3, 2026", formatMediumDate(sampleDate, Locale.US))
        assertEquals("November 2026", formatMonthHeader(sampleMonth, Locale.US))
        assertEquals("November", formatMonthName(sampleMonth, Locale.US))
        assertEquals("Thu, Dec 3", formatDayHeader(sampleDate, Locale.US))
        assertEquals("Thu, Dec 3, 2026", formatFullDayDate(sampleDate, Locale.US))
    }

    @Test
    fun `formats dates in UK English day-before-month order`() {
        assertEquals("3 Dec", formatShortMonthDay(sampleDate, Locale.UK))
        assertEquals("3 Dec 2026", formatMediumDate(sampleDate, Locale.UK))
        assertEquals("November 2026", formatMonthHeader(sampleMonth, Locale.UK))
        assertEquals("November", formatMonthName(sampleMonth, Locale.UK))
        assertEquals("Thu 3 Dec", formatDayHeader(sampleDate, Locale.UK))
        assertEquals("Thu, 3 Dec 2026", formatFullDayDate(sampleDate, Locale.UK))
    }

    @Test
    fun `adapts patterns and punctuation for non-English locales`() {
        val germanShort = formatShortMonthDay(sampleDate, Locale.GERMANY)
        assertTrue("Expected German day-before-month format, got '$germanShort'", germanShort.startsWith("3."))

        val japaneseMedium = formatMediumDate(sampleDate, Locale.JAPAN)
        assertTrue("Expected Japanese year marker in '$japaneseMedium'", japaneseMedium.contains("2026年"))
        assertTrue("Expected Japanese month marker in '$japaneseMedium'", japaneseMedium.contains("12月"))

        val japaneseMonthHeader = formatMonthHeader(sampleMonth, Locale.JAPAN)
        assertTrue("Expected Japanese month header in '$japaneseMonthHeader'", japaneseMonthHeader.contains("2026年"))
        assertNotEquals(formatMonthHeader(sampleMonth, Locale.US), japaneseMonthHeader)
    }

    @Test
    fun `honors explicit locale parameter independent of JVM default locale`() {
        val originalDefault = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("3 Dec", formatShortMonthDay(sampleDate, Locale.UK))
            assertEquals("3 Dec 2026", formatMediumDate(sampleDate, Locale.UK))
            assertEquals("Thu 3 Dec", formatDayHeader(sampleDate, Locale.UK))
            assertEquals("Thu, 3 Dec 2026", formatFullDayDate(sampleDate, Locale.UK))

            Locale.setDefault(Locale.UK)
            assertEquals("Dec 3", formatShortMonthDay(sampleDate, Locale.US))
            assertEquals("Dec 3, 2026", formatMediumDate(sampleDate, Locale.US))
            assertEquals("Thu, Dec 3", formatDayHeader(sampleDate, Locale.US))
            assertEquals("Thu, Dec 3, 2026", formatFullDayDate(sampleDate, Locale.US))
        } finally {
            Locale.setDefault(originalDefault)
        }
    }

    @Test
    fun `rememberFormatted composables format all patterns and update when LocalLocale changes`() {
        var activeLocales by mutableStateOf(LocaleList("en-US"))
        var values by mutableStateOf<List<String>>(emptyList())

        composeTestRule.setContent {
            CompositionLocalProvider(LocalProvidableLocaleList provides activeLocales) {
                values =
                    listOf(
                        rememberFormattedShortMonthDay(sampleDate),
                        rememberFormattedMediumDate(sampleDate),
                        rememberFormattedMonthHeader(sampleMonth),
                        rememberFormattedMonthName(sampleMonth),
                        rememberFormattedDayHeader(sampleDate),
                        rememberFormattedFullDayDate(sampleDate),
                    )
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(
            listOf("Dec 3", "Dec 3, 2026", "November 2026", "November", "Thu, Dec 3", "Thu, Dec 3, 2026"),
            values,
        )

        composeTestRule.runOnUiThread {
            activeLocales = LocaleList("en-GB")
        }
        composeTestRule.waitForIdle()
        assertEquals(
            listOf("3 Dec", "3 Dec 2026", "November 2026", "November", "Thu 3 Dec", "Thu, 3 Dec 2026"),
            values,
        )
    }

    @Test
    fun `recreates cached formatters cleanly after exceeding LRU cache capacity`() {
        val locales =
            listOf(
                Locale.US,
                Locale.UK,
                Locale.GERMANY,
                Locale.FRANCE,
                Locale.ITALY,
                Locale.JAPAN,
                Locale.KOREA,
                Locale.CANADA,
                Locale.CANADA_FRENCH,
                Locale.forLanguageTag("es-ES"),
            )
        locales.forEach { locale ->
            assertTrue(formatShortMonthDay(sampleDate, locale).isNotBlank())
            assertTrue(formatMediumDate(sampleDate, locale).isNotBlank())
            assertTrue(formatMonthHeader(sampleMonth, locale).isNotBlank())
            assertTrue(formatMonthName(sampleMonth, locale).isNotBlank())
            assertTrue(formatDayHeader(sampleDate, locale).isNotBlank())
            assertTrue(formatFullDayDate(sampleDate, locale).isNotBlank())
        }
        // Re-query evicted first locale to verify clean EnumMap recreation
        assertEquals("Dec 3", formatShortMonthDay(sampleDate, Locale.US))
        assertEquals("Thu, Dec 3, 2026", formatFullDayDate(sampleDate, Locale.US))
    }
}

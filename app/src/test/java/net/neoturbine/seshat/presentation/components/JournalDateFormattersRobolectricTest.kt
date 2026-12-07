package net.neoturbine.seshat.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JournalDateFormattersRobolectricTest {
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
}

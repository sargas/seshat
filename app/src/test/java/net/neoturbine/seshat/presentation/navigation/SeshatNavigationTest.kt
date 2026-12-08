package net.neoturbine.seshat.presentation.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.YearMonth

class SeshatNavigationTest {
    @Test
    fun `archive month route round-trips valid YearMonth values`() {
        val month = YearMonth.of(2026, 11)
        val route = SeshatRoute.ArchiveMonth.from(month)

        assertEquals("2026-11", route.yearMonth)
        assertEquals(month, parseArchiveYearMonthOrNull(route.yearMonth))
    }

    @Test
    fun `archive month parser returns null for malformed or out-of-range values`() {
        assertNull(parseArchiveYearMonthOrNull(""))
        assertNull(parseArchiveYearMonthOrNull("not-a-month"))
        assertNull(parseArchiveYearMonthOrNull("2026-13"))
        assertNull(parseArchiveYearMonthOrNull("2026-00"))
        assertNull(parseArchiveYearMonthOrNull("2026/11"))
    }
}

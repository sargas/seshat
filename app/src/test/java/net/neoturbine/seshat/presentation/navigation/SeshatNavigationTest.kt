package net.neoturbine.seshat.presentation.navigation

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class SeshatNavigationTest {
    @Test
    fun `archive month route round-trips valid YearMonth values`() {
        val month = YearMonth.of(2026, 11)
        val route = SeshatRoute.ArchiveMonth.from(month)

        assertEquals("2026-11", route.yearMonth)
        assertEquals(month, YearMonth.parse(route.yearMonth))
    }
}

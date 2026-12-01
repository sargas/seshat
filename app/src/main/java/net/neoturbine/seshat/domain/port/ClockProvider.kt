package net.neoturbine.seshat.domain.port

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Outbound port abstracting current date/time for deterministic testing across days and months.
 */
interface ClockProvider {
    fun today(): LocalDate

    fun currentYearMonth(): YearMonth

    fun now(): Instant
}

class SystemClockProvider : ClockProvider {
    override fun today(): LocalDate = LocalDate.now()

    override fun currentYearMonth(): YearMonth = YearMonth.now()

    override fun now(): Instant = Instant.now()
}

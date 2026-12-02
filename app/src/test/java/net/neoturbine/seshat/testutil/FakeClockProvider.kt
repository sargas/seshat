package net.neoturbine.seshat.testutil

import net.neoturbine.seshat.domain.port.ClockProvider
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Deterministic, mutable [ClockProvider] for unit and UI tests.
 */
class FakeClockProvider(
    var today: LocalDate,
    var now: Instant = today.atStartOfDay(ZoneOffset.UTC).plusHours(12).toInstant(),
) : ClockProvider {
    override fun today(): LocalDate = today

    override fun currentYearMonth(): YearMonth = YearMonth.from(today)

    override fun now(): Instant = now
}

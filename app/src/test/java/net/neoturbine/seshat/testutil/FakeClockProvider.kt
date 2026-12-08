package net.neoturbine.seshat.testutil

import net.neoturbine.seshat.domain.port.ClockProvider
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Deterministic, mutable [ClockProvider] for unit, ViewModel, and Robolectric UI/screenshot tests.
 *
 * When [monotonicIncrementSeconds] is greater than zero, each call to [now] advances the instant
 * monotonically, allowing multi-step user journeys to produce strictly ordered timestamps.
 */
class FakeClockProvider(
    var today: LocalDate,
    var now: Instant = today.atStartOfDay(ZoneOffset.UTC).plusHours(12).toInstant(),
    private val monotonicIncrementSeconds: Long = 0L,
) : ClockProvider {
    init {
        require(monotonicIncrementSeconds >= 0L) {
            "monotonicIncrementSeconds must be non-negative"
        }
    }

    override fun today(): LocalDate = today

    override fun currentYearMonth(): YearMonth = YearMonth.from(today)

    override fun now(): Instant {
        val current = now
        if (monotonicIncrementSeconds > 0L) {
            now = current.plusSeconds(monotonicIncrementSeconds)
        }
        return current
    }

    fun jumpTo(date: LocalDate) {
        require(!date.isBefore(today)) {
            "Test clock only moves forward: attempted jump from $today to $date"
        }
        if (date != today) {
            today = date
            now = date.atStartOfDay(ZoneOffset.UTC).plusHours(DEFAULT_JUMP_HOUR_UTC).toInstant()
        }
    }

    fun advanceDays(days: Long) {
        require(days >= 0L) { "Days to advance must be non-negative" }
        jumpTo(today.plusDays(days))
    }

    fun advanceMonths(
        months: Long,
        dayOfMonth: Int = today.dayOfMonth,
    ) {
        require(months >= 0L) { "Months to advance must be non-negative" }
        val targetMonth = YearMonth.from(today).plusMonths(months)
        val clampedDay = dayOfMonth.coerceIn(1, targetMonth.lengthOfMonth())
        jumpTo(targetMonth.atDay(clampedDay))
    }

    private companion object {
        const val DEFAULT_JUMP_HOUR_UTC = 9L
    }
}

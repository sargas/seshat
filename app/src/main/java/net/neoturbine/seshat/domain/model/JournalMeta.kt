package net.neoturbine.seshat.domain.model

import java.time.LocalDate
import java.time.YearMonth

/**
 * Synced per-user rolling bullet-journal metadata.
 *
 * [lastDailyReflectionDate] stores only the most recent calendar day marked reflected (never a
 * streak or missed-day count), preserving Seshat's zero-guilt philosophy.
 */
data class JournalMeta(
    val activeYearMonth: YearMonth,
    val lastDailyReflectionDate: LocalDate? = null,
)

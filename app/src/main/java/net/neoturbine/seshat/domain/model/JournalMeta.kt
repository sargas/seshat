package net.neoturbine.seshat.domain.model

import java.time.LocalDate
import java.time.YearMonth

/**
 * Synced per-user journal metadata stored in `users/{uid}/journal_meta/state`.
 */
data class JournalMeta(
    val activeYearMonth: YearMonth,
    val lastDailyReflectionDate: LocalDate? = null,
)

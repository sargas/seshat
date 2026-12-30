package net.neoturbine.seshat.presentation.components

import android.text.format.DateFormat
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLocale
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.EnumMap
import java.util.Locale

private const val LOCALE_FORMATTER_CACHE_SIZE = 8

private enum class JournalDatePattern(
    val skeleton: String,
    val fallbackPattern: String,
) {
    SHORT_MONTH_DAY("MMMd", "MMM d"),
    MEDIUM_DATE("yMMMd", "MMM d, yyyy"),
    MONTH_HEADER("yMMMM", "MMMM yyyy"),
    MONTH_NAME("LLLL", "MMMM"),
    DAY_HEADER("EMMMd", "EEE, MMM d"),
    FULL_DAY_DATE("yEMMMd", "EEE, MMM d, yyyy"),
}

private val localeFormattersCache =
    object : LruCache<Locale, EnumMap<JournalDatePattern, DateTimeFormatter>>(LOCALE_FORMATTER_CACHE_SIZE) {
        override fun create(locale: Locale): EnumMap<JournalDatePattern, DateTimeFormatter> =
            EnumMap<JournalDatePattern, DateTimeFormatter>(JournalDatePattern::class.java).apply {
                JournalDatePattern.entries.forEach { pattern ->
                    put(pattern, bestDateTimeFormatter(locale, pattern.skeleton, pattern.fallbackPattern))
                }
            }
    }

private fun formatterFor(
    locale: Locale,
    pattern: JournalDatePattern,
): DateTimeFormatter =
    checkNotNull(localeFormattersCache[locale]?.get(pattern)) {
        "DateTimeFormatter cache returned null for $locale and $pattern"
    }

// Single centralized DateTimeFormatter.ofPattern builder for locale-aware journal dates.
@Suppress("ForbiddenMethodCall")
private fun bestDateTimeFormatter(
    locale: Locale,
    skeleton: String,
    fallbackPattern: String,
): DateTimeFormatter {
    val bestPattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    if (bestPattern.isNullOrBlank()) {
        return DateTimeFormatter.ofPattern(fallbackPattern, locale)
    }
    return try {
        DateTimeFormatter.ofPattern(bestPattern, locale)
    } catch (_: IllegalArgumentException) {
        DateTimeFormatter.ofPattern(fallbackPattern, locale)
    }
}

fun formatShortMonthDay(
    date: LocalDate,
    locale: Locale,
): String = date.format(formatterFor(locale, JournalDatePattern.SHORT_MONTH_DAY))

fun formatMediumDate(
    date: LocalDate,
    locale: Locale,
): String = date.format(formatterFor(locale, JournalDatePattern.MEDIUM_DATE))

fun formatMonthHeader(
    yearMonth: YearMonth,
    locale: Locale,
): String = yearMonth.format(formatterFor(locale, JournalDatePattern.MONTH_HEADER))

fun formatMonthName(
    yearMonth: YearMonth,
    locale: Locale,
): String = yearMonth.format(formatterFor(locale, JournalDatePattern.MONTH_NAME))

fun formatDayHeader(
    date: LocalDate,
    locale: Locale,
): String = date.format(formatterFor(locale, JournalDatePattern.DAY_HEADER))

fun formatFullDayDate(
    date: LocalDate,
    locale: Locale,
): String = date.format(formatterFor(locale, JournalDatePattern.FULL_DAY_DATE))

@Composable
private fun <T> rememberFormattedDate(
    value: T,
    format: (T, Locale) -> String,
): String {
    val locale = LocalLocale.current.platformLocale
    return remember(value, locale) { format(value, locale) }
}

@Composable
fun rememberFormattedShortMonthDay(date: LocalDate): String = rememberFormattedDate(date, ::formatShortMonthDay)

@Composable
fun rememberFormattedMediumDate(date: LocalDate): String = rememberFormattedDate(date, ::formatMediumDate)

@Composable
fun rememberFormattedMonthHeader(yearMonth: YearMonth): String = rememberFormattedDate(yearMonth, ::formatMonthHeader)

@Composable
fun rememberFormattedMonthName(yearMonth: YearMonth): String = rememberFormattedDate(yearMonth, ::formatMonthName)

@Composable
fun rememberFormattedDayHeader(date: LocalDate): String = rememberFormattedDate(date, ::formatDayHeader)

@Composable
fun rememberFormattedFullDayDate(date: LocalDate): String = rememberFormattedDate(date, ::formatFullDayDate)

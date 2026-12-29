package net.neoturbine.seshat.presentation.components

import android.text.format.DateFormat
import android.util.LruCache
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val LOCALE_FORMATTER_CACHE_SIZE = 8

private const val SKELETON_SHORT_MONTH_DAY = "MMMd"
private const val SKELETON_MEDIUM_DATE = "yMMMd"
private const val SKELETON_MONTH_HEADER = "yMMMM"
private const val SKELETON_MONTH_NAME = "LLLL"
private const val SKELETON_DAY_HEADER = "EMMMd"
private const val SKELETON_FULL_DAY_DATE = "yEMMMd"

private const val FALLBACK_SHORT_MONTH_DAY = "MMM d"
private const val FALLBACK_MEDIUM_DATE = "MMM d, yyyy"
private const val FALLBACK_MONTH_HEADER = "MMMM yyyy"
private const val FALLBACK_MONTH_NAME = "MMMM"
private const val FALLBACK_DAY_HEADER = "EEE, MMM d"
private const val FALLBACK_FULL_DAY_DATE = "EEE, MMM d, yyyy"

private class LocaleDateFormatters(
    val shortMonthDay: DateTimeFormatter,
    val mediumDate: DateTimeFormatter,
    val monthHeader: DateTimeFormatter,
    val monthName: DateTimeFormatter,
    val dayHeader: DateTimeFormatter,
    val fullDayDate: DateTimeFormatter,
)

private val localeFormattersCache =
    object : LruCache<Locale, LocaleDateFormatters>(LOCALE_FORMATTER_CACHE_SIZE) {
        override fun create(locale: Locale): LocaleDateFormatters =
            LocaleDateFormatters(
                shortMonthDay = bestDateTimeFormatter(locale, SKELETON_SHORT_MONTH_DAY, FALLBACK_SHORT_MONTH_DAY),
                mediumDate = bestDateTimeFormatter(locale, SKELETON_MEDIUM_DATE, FALLBACK_MEDIUM_DATE),
                monthHeader = bestDateTimeFormatter(locale, SKELETON_MONTH_HEADER, FALLBACK_MONTH_HEADER),
                monthName = bestDateTimeFormatter(locale, SKELETON_MONTH_NAME, FALLBACK_MONTH_NAME),
                dayHeader = bestDateTimeFormatter(locale, SKELETON_DAY_HEADER, FALLBACK_DAY_HEADER),
                fullDayDate = bestDateTimeFormatter(locale, SKELETON_FULL_DAY_DATE, FALLBACK_FULL_DAY_DATE),
            )
    }

private fun formattersFor(locale: Locale): LocaleDateFormatters =
    checkNotNull(localeFormattersCache[locale]) {
        "LocaleDateFormatters cache returned null for $locale"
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
): String = date.format(formattersFor(locale).shortMonthDay)

fun formatMediumDate(
    date: LocalDate,
    locale: Locale,
): String = date.format(formattersFor(locale).mediumDate)

fun formatMonthHeader(
    yearMonth: YearMonth,
    locale: Locale,
): String = yearMonth.format(formattersFor(locale).monthHeader)

fun formatMonthName(
    yearMonth: YearMonth,
    locale: Locale,
): String = yearMonth.format(formattersFor(locale).monthName)

fun formatDayHeader(
    date: LocalDate,
    locale: Locale,
): String = date.format(formattersFor(locale).dayHeader)

fun formatFullDayDate(
    date: LocalDate,
    locale: Locale,
): String = date.format(formattersFor(locale).fullDayDate)

package net.neoturbine.seshat.presentation.components

import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val ShortMonthDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
internal val MediumDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")
internal val MonthHeaderFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
internal val MonthNameFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM")
internal val DayHeaderFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")
internal val FullDayDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")

fun formatMonthHeader(yearMonth: YearMonth): String =
    yearMonth.format(MonthHeaderFormatter.withLocale(Locale.getDefault()))

fun formatMonthName(yearMonth: YearMonth): String = yearMonth.format(MonthNameFormatter.withLocale(Locale.getDefault()))

package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.neoturbine.seshat.R
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MonthHeaderFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
private val MonthNameFormatter = DateTimeFormatter.ofPattern("MMMM")
private val DayHeaderFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

fun formatMonthHeader(yearMonth: YearMonth): String =
    yearMonth.format(MonthHeaderFormatter.withLocale(Locale.getDefault()))

fun formatMonthName(yearMonth: YearMonth): String = yearMonth.format(MonthNameFormatter.withLocale(Locale.getDefault()))

@Composable
fun DailyLogDateHeader(
    date: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val locale = Locale.getDefault()
    val formattedDay =
        remember(date, locale) {
            date.format(DayHeaderFormatter.withLocale(locale))
        }
    val label =
        if (date == today) {
            stringResource(R.string.section_today_prefix, formattedDay)
        } else {
            formattedDay
        }
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color =
                if (date == today) {
                    colorScheme.onSurface
                } else {
                    colorScheme.onSurfaceVariant
                },
        )
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(
            thickness = 0.75.dp,
            color = colorScheme.outlineVariant.copy(alpha = 0.7f),
        )
    }
}

@Composable
fun MonthlySpreadHeader(
    itemCount: Int,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(top = 24.dp, bottom = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = stringResource(R.string.section_monthly_spread),
                style = MaterialTheme.typography.titleMedium,
                color = colorScheme.primary,
            )
            Text(
                text = "${stringResource(R.string.section_monthly_spread_subtitle)} · $itemCount",
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(
            thickness = 1.dp,
            color = colorScheme.primary.copy(alpha = 0.25f),
        )
    }
}

@Composable
fun EmptyJournalState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Minimal editorial dot-and-rule motif
        Canvas(modifier = Modifier.size(width = 64.dp, height = 24.dp)) {
            val cy = size.height / 2f
            drawCircle(
                color = colorScheme.primary.copy(alpha = 0.75f),
                radius = 4.dp.toPx(),
                center = Offset(10.dp.toPx(), cy),
            )
            drawLine(
                color = colorScheme.outlineVariant,
                start = Offset(22.dp.toPx(), cy),
                end = Offset(size.width - 4.dp.toPx(), cy),
                strokeWidth = 2.dp.toPx(),
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

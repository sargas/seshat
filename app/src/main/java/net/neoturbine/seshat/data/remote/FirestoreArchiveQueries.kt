package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import net.neoturbine.seshat.domain.model.ArchivedMonthsPage
import java.time.YearMonth

internal suspend fun fetchArchivedMonthsPage(
    archivedMonthsCol: CollectionReference,
    beforeMonth: YearMonth,
    pageSize: Int,
    source: Source,
): ArchivedMonthsPage {
    val snapshot =
        archivedMonthsCol
            .whereLessThan(FirestoreSchema.ArchivedMonthFields.YEAR_MONTH, beforeMonth.toString())
            .orderBy(FirestoreSchema.ArchivedMonthFields.YEAR_MONTH, Query.Direction.DESCENDING)
            .limit(pageSize.toLong() + 1L)
            .get(source)
            .await()
    val docs = snapshot.documents
    val hasMore = docs.size > pageSize
    val months =
        docs
            .take(pageSize)
            .mapNotNull { it.toArchivedYearMonthOrNull() }
            .filter { it.isBefore(beforeMonth) }
    return ArchivedMonthsPage(
        months = months,
        hasMore = hasMore,
    )
}

internal suspend fun fetchNonEmptyMonthsInRange(
    tasksCol: CollectionReference,
    startInclusive: YearMonth,
    endExclusive: YearMonth,
    knownNonEmptyMonths: Set<YearMonth>,
    source: Source,
): Set<YearMonth> {
    val discovered = mutableSetOf<YearMonth>()
    var cursor = nextUnknownMonth(startInclusive, endExclusive, knownNonEmptyMonths)
    while (cursor != null) {
        val foundMonth =
            queryEarliestMonthInRange(
                tasksCol = tasksCol,
                startInclusive = cursor,
                endExclusive = endExclusive,
                source = source,
            )
        if (foundMonth == null || foundMonth.isBefore(cursor) || !foundMonth.isBefore(endExclusive)) {
            cursor = null
        } else {
            discovered += foundMonth
            cursor = nextUnknownMonth(foundMonth.plusMonths(1), endExclusive, knownNonEmptyMonths)
        }
    }
    return discovered
}

internal fun nextUnknownMonth(
    startInclusive: YearMonth,
    endExclusive: YearMonth,
    knownMonths: Set<YearMonth>,
): YearMonth? {
    var candidate = startInclusive
    while (candidate.isBefore(endExclusive) && candidate in knownMonths) {
        candidate = candidate.plusMonths(1)
    }
    return candidate.takeIf { it.isBefore(endExclusive) }
}

private suspend fun queryEarliestMonthInRange(
    tasksCol: CollectionReference,
    startInclusive: YearMonth,
    endExclusive: YearMonth,
    source: Source,
): YearMonth? {
    val snapshot =
        tasksCol
            .whereGreaterThanOrEqualTo(FirestoreSchema.TaskFields.ACTIVE_MONTH, startInclusive.toString())
            .whereLessThan(FirestoreSchema.TaskFields.ACTIVE_MONTH, endExclusive.toString())
            .orderBy(FirestoreSchema.TaskFields.ACTIVE_MONTH, Query.Direction.ASCENDING)
            .limit(1L)
            .get(source)
            .await()
    return snapshot.documents
        .firstOrNull()
        ?.getString(FirestoreSchema.TaskFields.ACTIVE_MONTH)
        ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
}

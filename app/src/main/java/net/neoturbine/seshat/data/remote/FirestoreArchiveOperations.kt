package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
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
            .whereLessThan(FIELD_ARCHIVED_YEAR_MONTH, beforeMonth.toString())
            .orderBy(FIELD_ARCHIVED_YEAR_MONTH, Query.Direction.DESCENDING)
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

private const val FIELD_ARCHIVED_YEAR_MONTH = "yearMonth"

internal suspend fun fetchNonEmptyMonthsInRange(
    tasksCol: CollectionReference,
    startInclusive: YearMonth,
    endExclusive: YearMonth,
    knownNonEmptyMonths: Set<YearMonth>,
    source: Source,
    activeMonthField: String,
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
                activeMonthField = activeMonthField,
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
    activeMonthField: String,
): YearMonth? {
    val snapshot =
        tasksCol
            .whereGreaterThanOrEqualTo(activeMonthField, startInclusive.toString())
            .whereLessThan(activeMonthField, endExclusive.toString())
            .orderBy(activeMonthField, Query.Direction.ASCENDING)
            .limit(1L)
            .get(source)
            .await()
    return snapshot.documents
        .firstOrNull()
        ?.getString(activeMonthField)
        ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
}

internal suspend fun <T> fetchPaginatedServerDocuments(
    collectionRef: CollectionReference,
    pageSize: Long,
    stepTimeoutMillis: Long,
    mapPage: (QuerySnapshot) -> List<T>,
): List<T> {
    val ordered = collectionRef.orderBy(FieldPath.documentId())
    val collected = mutableListOf<T>()
    var lastDoc: DocumentSnapshot? = null
    var hasMore = true
    while (hasMore) {
        val pageQuery =
            if (lastDoc == null) {
                ordered.limit(pageSize)
            } else {
                ordered.startAfter(lastDoc).limit(pageSize)
            }
        val page =
            withTimeout(stepTimeoutMillis) {
                pageQuery.get(Source.SERVER).await()
            }
        val docs = page.documents
        if (page.isEmpty) {
            hasMore = false
        } else {
            collected += mapPage(page)
            hasMore = docs.size >= pageSize
            lastDoc = docs.lastOrNull()
        }
    }
    return collected
}

internal suspend fun deleteCollectionInServerBatches(
    db: FirebaseFirestore,
    collectionRef: CollectionReference,
    batchSize: Long,
    stepTimeoutMillis: Long,
) {
    var hasMore = true
    while (hasMore) {
        val page =
            withTimeout(stepTimeoutMillis) {
                collectionRef.limit(batchSize).get(Source.SERVER).await()
            }
        if (page.isEmpty) {
            hasMore = false
        } else {
            val batch = db.batch()
            page.documents.forEach { doc ->
                batch.delete(doc.reference)
            }
            withTimeout(stepTimeoutMillis) {
                batch.commit().await()
            }
        }
    }
}

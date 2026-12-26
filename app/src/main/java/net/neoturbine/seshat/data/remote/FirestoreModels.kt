package net.neoturbine.seshat.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.ServerTimestamp
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@Keep
@IgnoreExtraProperties
data class FirestoreJournalMetaDto(
    @DocumentId val id: String = "",
    val activeYearMonth: String = "",
    val lastDailyReflectionDate: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
data class FirestoreTaskDto(
    @DocumentId val id: String = "",
    val title: String = "",
    val status: String = "",
    val loggedDate: String = "",
    val activeMonth: String = "",
    val targetDate: String? = null,
    val carryoverCount: Long = -1L,
    val originTaskId: String? = null,
    val resolvedAtEpochMillis: Long? = null,
    val sortOrder: Long = -1L,
    val clientCreatedAtEpochMillis: Long = -1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

fun FirestoreTaskDto.toDomainOrNull(): Task? {
    if (carryoverCount !in 0L..Task.MAX_CARRYOVER_COUNT.toLong()) return null
    if (sortOrder !in 0L..Task.MAX_SORT_ORDER.toLong()) return null
    if (clientCreatedAtEpochMillis < 0L) return null
    if (resolvedAtEpochMillis != null && resolvedAtEpochMillis < 0L) return null
    if (createdAt == null || updatedAt == null) return null

    val parsedStatus = TaskStatus.entries.firstOrNull { it.name == status } ?: return null
    val parsedLoggedDate = runCatching { LocalDate.parse(loggedDate) }.getOrNull() ?: return null
    val parsedActiveMonth = runCatching { YearMonth.parse(activeMonth) }.getOrNull() ?: return null
    val parsedTargetDate =
        targetDate?.let { value ->
            runCatching { LocalDate.parse(value) }.getOrNull() ?: return null
        }
    val parsedResolvedAt = resolvedAtEpochMillis?.let(Instant::ofEpochMilli)

    return runCatching {
        Task(
            id = id,
            title = title,
            status = parsedStatus,
            loggedDate = parsedLoggedDate,
            activeMonth = parsedActiveMonth,
            targetDate = parsedTargetDate,
            carryoverCount = carryoverCount.toInt(),
            originTaskId = originTaskId,
            resolvedAt = parsedResolvedAt,
            createdAt = Instant.ofEpochMilli(clientCreatedAtEpochMillis),
            sortOrder = sortOrder.toInt(),
        )
    }.getOrNull()
}

internal fun DocumentSnapshot.toJournalMeta(fallbackMonth: YearMonth): JournalMeta {
    val dto = toJournalMetaDto()
    return JournalMeta(
        activeYearMonth = dto?.parseActiveYearMonth() ?: fallbackMonth,
        lastDailyReflectionDate = dto?.parseLastDailyReflectionDate(),
    )
}

internal fun DocumentSnapshot.toJournalMetaOrNull(): JournalMeta? {
    if (!exists()) return null
    val dto = toJournalMetaDto() ?: return null
    val activeMonth = dto.parseActiveYearMonth() ?: return null
    return JournalMeta(
        activeYearMonth = activeMonth,
        lastDailyReflectionDate = dto.parseLastDailyReflectionDate(),
    )
}

private fun DocumentSnapshot.toJournalMetaDto(): FirestoreJournalMetaDto? =
    toObject(
        FirestoreJournalMetaDto::class.java,
        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
    )

private fun FirestoreJournalMetaDto.parseActiveYearMonth(): YearMonth? =
    activeYearMonth
        .takeIf { it.isNotBlank() }
        ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }

private fun FirestoreJournalMetaDto.parseLastDailyReflectionDate(): LocalDate? =
    lastDailyReflectionDate
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

internal fun QuerySnapshot.toDomainTasks(): List<Task> =
    toObjects(
        FirestoreTaskDto::class.java,
        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
    ).mapNotNull { it.toDomainOrNull() }

internal fun requireValidFirestoreDocumentId(id: String) {
    require(Task.isValidId(id)) {
        "Firestore document IDs must contain 1-128 letters, digits, underscores, or hyphens"
    }
}

/**
 * Serializes a [Task] into a Firestore create payload map aligned 1:1 with `firestore.rules`.
 * Never includes `@DocumentId` `"id"`, strips all `null` optional keys, and uses server timestamps.
 */
fun Task.toFirestoreCreateMap(): Map<String, Any> {
    require(status != TaskStatus.MIGRATED) { "Cannot create a task directly in MIGRATED status" }

    val resolvedAtEpochMillis = resolvedAt?.toFirestoreEpochMillis("resolvedAt")
    val clientCreatedAtEpochMillis = createdAt.toFirestoreEpochMillis("createdAt")

    val raw: Map<String, Any?> =
        mapOf(
            "title" to title,
            "status" to status.name,
            "loggedDate" to loggedDate.toString(),
            "activeMonth" to activeMonth.toString(),
            "targetDate" to targetDate?.toString(),
            "carryoverCount" to carryoverCount.toLong(),
            "originTaskId" to originTaskId,
            "resolvedAtEpochMillis" to resolvedAtEpochMillis,
            "sortOrder" to sortOrder.toLong(),
            "clientCreatedAtEpochMillis" to clientCreatedAtEpochMillis,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
        )
    @Suppress("UNCHECKED_CAST")
    return raw.filterValues { it != null } as Map<String, Any>
}

/**
 * Builds a single atomic partial update payload matching `firestore.rules` while preserving
 * immutable creation fields (`createdAt`, `loggedDate`, `activeMonth`, etc.).
 *
 * Returns `null` when no mutable task fields changed.
 */
fun buildFirestoreTaskUpdateMap(
    existing: Task,
    updated: Task,
): Map<String, Any>? {
    require(updated.id == existing.id) { "Updated task ID must match the existing task ID" }
    require(existing.status != TaskStatus.MIGRATED) {
        "Cannot update a terminal MIGRATED task"
    }

    val detailsChanged =
        updated.title != existing.title ||
            updated.targetDate != existing.targetDate ||
            updated.sortOrder != existing.sortOrder
    val statusChanged = updated.status != existing.status || updated.resolvedAt != existing.resolvedAt
    if (!detailsChanged && !statusChanged) return null

    val payload = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
    if (detailsChanged) {
        payload["title"] = updated.title
        payload["sortOrder"] = updated.sortOrder.toLong()
        if (updated.targetDate != null) {
            payload["targetDate"] = updated.targetDate.toString()
        } else if (existing.targetDate != null) {
            payload["targetDate"] = FieldValue.delete()
        }
    }
    if (statusChanged) {
        payload["status"] = updated.status.name
        if (updated.resolvedAt != null) {
            payload["resolvedAtEpochMillis"] = updated.resolvedAt.toFirestoreEpochMillis("resolvedAt")
        } else if (existing.resolvedAt != null) {
            payload["resolvedAtEpochMillis"] = FieldValue.delete()
        }
    }
    return payload
}

/**
 * Serializes a `users/{uid}/journal_meta/state` creation payload matching `firestore.rules`.
 */
fun buildJournalMetaCreateMap(
    activeYearMonth: YearMonth,
    lastDailyReflectionDate: LocalDate? = null,
): Map<String, Any> =
    buildMap {
        put("activeYearMonth", activeYearMonth.toString())
        if (lastDailyReflectionDate != null) {
            put("lastDailyReflectionDate", lastDailyReflectionDate.toString())
        }
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

/**
 * Serializes a partial `users/{uid}/journal_meta/state` update payload matching `firestore.rules`.
 */
fun buildJournalMetaUpdateMap(
    activeYearMonth: YearMonth? = null,
    updateLastDailyReflectionDate: Boolean = false,
    lastDailyReflectionDate: LocalDate? = null,
): Map<String, Any> =
    buildMap {
        if (activeYearMonth != null) {
            put("activeYearMonth", activeYearMonth.toString())
        }
        if (updateLastDailyReflectionDate) {
            put(
                "lastDailyReflectionDate",
                lastDailyReflectionDate?.toString() ?: FieldValue.delete(),
            )
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }

fun buildRolloverCloseUpdateMap(closingTask: Task): Map<String, Any> {
    val map =
        mutableMapOf<String, Any>(
            "status" to closingTask.status.name,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
    val resolvedAt = closingTask.resolvedAt
    if (resolvedAt != null) {
        map["resolvedAtEpochMillis"] = resolvedAt.toFirestoreEpochMillis("resolvedAt")
    } else {
        map["resolvedAtEpochMillis"] = FieldValue.delete()
    }
    return map
}

fun buildArchivedMonthCreateMap(yearMonth: YearMonth): Map<String, Any> =
    mapOf(
        "yearMonth" to yearMonth.toString(),
        "archivedAt" to FieldValue.serverTimestamp(),
    )

internal fun DocumentSnapshot.toArchivedYearMonthOrNull(): YearMonth? {
    val parsedId = runCatching { YearMonth.parse(id) }.getOrNull() ?: return null
    val fieldValue = getString("yearMonth")
    if (fieldValue != null && fieldValue != id) return null
    return parsedId
}

private fun Instant.toFirestoreEpochMillis(fieldName: String): Long =
    toEpochMilli().also { epochMillis ->
        require(epochMillis >= 0L) { "$fieldName must not be before the Unix epoch" }
    }

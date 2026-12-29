package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.QuerySnapshot
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

internal fun DocumentSnapshot.toDomainTaskOrNull(): Task? {
    if (!exists()) return null
    return toObject(
        FirestoreTaskDto::class.java,
        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
    )?.toDomainOrNull()
}

internal fun DocumentSnapshot.toJournalMeta(fallbackMonth: YearMonth): JournalMeta {
    if (!exists()) {
        return JournalMeta(
            activeYearMonth = fallbackMonth,
            lastDailyReflectionDate = null,
        )
    }
    return JournalMeta(
        activeYearMonth = parseMetaActiveYearMonth() ?: fallbackMonth,
        lastDailyReflectionDate = parseMetaLastDailyReflectionDate(),
    )
}

internal fun DocumentSnapshot.toJournalMetaOrNull(): JournalMeta? {
    if (!exists()) return null
    val activeMonth = parseMetaActiveYearMonth() ?: return null
    return JournalMeta(
        activeYearMonth = activeMonth,
        lastDailyReflectionDate = parseMetaLastDailyReflectionDate(),
    )
}

private fun DocumentSnapshot.parseMetaActiveYearMonth(): YearMonth? =
    readStringFieldOrNull(FirestoreSchema.MetaFields.ACTIVE_YEAR_MONTH)
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }

private fun DocumentSnapshot.parseMetaLastDailyReflectionDate(): LocalDate? =
    readStringFieldOrNull(FirestoreSchema.MetaFields.LAST_DAILY_REFLECTION_DATE)
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private fun DocumentSnapshot.readStringFieldOrNull(field: String): String? =
    runCatching {
        getString(field)
    }.getOrNull()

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
            FirestoreSchema.TaskFields.TITLE to title,
            FirestoreSchema.TaskFields.STATUS to status.name,
            FirestoreSchema.TaskFields.LOGGED_DATE to loggedDate.toString(),
            FirestoreSchema.TaskFields.ACTIVE_MONTH to activeMonth.toString(),
            FirestoreSchema.TaskFields.TARGET_DATE to targetDate?.toString(),
            FirestoreSchema.TaskFields.CARRYOVER_COUNT to carryoverCount.toLong(),
            FirestoreSchema.TaskFields.ORIGIN_TASK_ID to originTaskId,
            FirestoreSchema.TaskFields.RESOLVED_AT_EPOCH_MILLIS to resolvedAtEpochMillis,
            FirestoreSchema.TaskFields.SORT_ORDER to sortOrder.toLong(),
            FirestoreSchema.TaskFields.CLIENT_CREATED_AT_EPOCH_MILLIS to clientCreatedAtEpochMillis,
            FirestoreSchema.TaskFields.CREATED_AT to FieldValue.serverTimestamp(),
            FirestoreSchema.TaskFields.UPDATED_AT to FieldValue.serverTimestamp(),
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

    val payload =
        mutableMapOf<String, Any>(FirestoreSchema.TaskFields.UPDATED_AT to FieldValue.serverTimestamp())
    if (detailsChanged) {
        payload[FirestoreSchema.TaskFields.TITLE] = updated.title
        payload[FirestoreSchema.TaskFields.SORT_ORDER] = updated.sortOrder.toLong()
        if (updated.targetDate != null) {
            payload[FirestoreSchema.TaskFields.TARGET_DATE] = updated.targetDate.toString()
        } else if (existing.targetDate != null) {
            payload[FirestoreSchema.TaskFields.TARGET_DATE] = FieldValue.delete()
        }
    }
    if (statusChanged) {
        payload[FirestoreSchema.TaskFields.STATUS] = updated.status.name
        if (updated.resolvedAt != null) {
            payload[FirestoreSchema.TaskFields.RESOLVED_AT_EPOCH_MILLIS] =
                updated.resolvedAt.toFirestoreEpochMillis(FirestoreSchema.TaskFields.RESOLVED_AT_EPOCH_MILLIS)
        } else if (existing.resolvedAt != null) {
            payload[FirestoreSchema.TaskFields.RESOLVED_AT_EPOCH_MILLIS] = FieldValue.delete()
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
        put(FirestoreSchema.MetaFields.ACTIVE_YEAR_MONTH, activeYearMonth.toString())
        if (lastDailyReflectionDate != null) {
            put(FirestoreSchema.MetaFields.LAST_DAILY_REFLECTION_DATE, lastDailyReflectionDate.toString())
        }
        put(FirestoreSchema.MetaFields.CREATED_AT, FieldValue.serverTimestamp())
        put(FirestoreSchema.MetaFields.UPDATED_AT, FieldValue.serverTimestamp())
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
            put(FirestoreSchema.MetaFields.ACTIVE_YEAR_MONTH, activeYearMonth.toString())
        }
        if (updateLastDailyReflectionDate) {
            put(
                FirestoreSchema.MetaFields.LAST_DAILY_REFLECTION_DATE,
                lastDailyReflectionDate?.toString() ?: FieldValue.delete(),
            )
        }
        put(FirestoreSchema.MetaFields.UPDATED_AT, FieldValue.serverTimestamp())
    }

fun buildRolloverCloseUpdateMap(closingTask: Task): Map<String, Any> {
    val map =
        mutableMapOf<String, Any>(
            FirestoreSchema.TaskFields.STATUS to closingTask.status.name,
            FirestoreSchema.TaskFields.UPDATED_AT to FieldValue.serverTimestamp(),
        )
    val resolvedAt = closingTask.resolvedAt
    if (resolvedAt != null) {
        map[FirestoreSchema.TaskFields.RESOLVED_AT_EPOCH_MILLIS] =
            resolvedAt.toFirestoreEpochMillis("resolvedAt")
    } else {
        map[FirestoreSchema.TaskFields.RESOLVED_AT_EPOCH_MILLIS] = FieldValue.delete()
    }
    return map
}

fun buildArchivedMonthCreateMap(yearMonth: YearMonth): Map<String, Any> =
    mapOf(
        FirestoreSchema.ArchivedMonthFields.YEAR_MONTH to yearMonth.toString(),
        FirestoreSchema.ArchivedMonthFields.ARCHIVED_AT to FieldValue.serverTimestamp(),
    )

internal fun DocumentSnapshot.toArchivedYearMonthOrNull(): YearMonth? {
    val parsedId = runCatching { YearMonth.parse(id) }.getOrNull() ?: return null
    val fieldValue = getString(FirestoreSchema.ArchivedMonthFields.YEAR_MONTH)
    if (fieldValue != null && fieldValue != id) return null
    return parsedId
}

private fun Instant.toFirestoreEpochMillis(fieldName: String): Long =
    toEpochMilli().also { epochMillis ->
        require(epochMillis >= 0L) { "$fieldName must not be before the Unix epoch" }
    }

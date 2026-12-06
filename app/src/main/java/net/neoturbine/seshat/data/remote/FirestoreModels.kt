package net.neoturbine.seshat.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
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

private val FIRESTORE_DOCUMENT_ID_PATTERN = Regex("""^[a-zA-Z0-9_-]{1,128}$""")

internal fun requireValidFirestoreDocumentId(id: String) {
    require(FIRESTORE_DOCUMENT_ID_PATTERN.matches(id)) {
        "Firestore document IDs must contain 1-128 letters, digits, underscores, or hyphens"
    }
}

/**
 * Serializes a [Task] into a Firestore create payload map aligned 1:1 with `firestore.rules`.
 * Never includes `@DocumentId` `"id"`, strips all `null` optional keys, and uses server timestamps.
 */
fun Task.toFirestoreCreateMap(): Map<String, Any> {
    requireValidFirestoreDocumentId(id)
    require(status != TaskStatus.MIGRATED) { "Cannot create a task directly in MIGRATED status" }

    originTaskId?.let(::requireValidFirestoreDocumentId)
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
 * Builds ordered action-scoped partial update payloads matching `firestore.rules` update actions
 * while preserving immutable creation fields (`createdAt`, `loggedDate`, `activeMonth`, etc.).
 *
 * When both details and status change together, emits Action 1 (details) before Action 2 (status)
 * so transitioning into terminal `MIGRATED` never locks out the simultaneous details update.
 */
fun buildFirestoreTaskUpdateMaps(
    existing: Task,
    updated: Task,
): List<Map<String, Any>> {
    requireValidFirestoreDocumentId(existing.id)
    require(updated.id == existing.id) { "Updated task ID must match the existing task ID" }
    require(existing.status != TaskStatus.MIGRATED) {
        "Cannot update a terminal MIGRATED task"
    }

    val detailsChanged =
        updated.title != existing.title ||
            updated.targetDate != existing.targetDate ||
            updated.sortOrder != existing.sortOrder
    val statusChanged = updated.status != existing.status || updated.resolvedAt != existing.resolvedAt

    val updates = mutableListOf<Map<String, Any>>()

    if (detailsChanged) {
        val detailsMap =
            mutableMapOf<String, Any>(
                "title" to updated.title,
                "sortOrder" to updated.sortOrder.toLong(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        if (updated.targetDate != null) {
            detailsMap["targetDate"] = updated.targetDate.toString()
        } else if (existing.targetDate != null) {
            detailsMap["targetDate"] = FieldValue.delete()
        }
        updates.add(detailsMap)
    }

    if (statusChanged) {
        val statusMap =
            mutableMapOf<String, Any>(
                "status" to updated.status.name,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
        if (updated.resolvedAt != null) {
            statusMap["resolvedAtEpochMillis"] = updated.resolvedAt.toFirestoreEpochMillis("resolvedAt")
        } else if (existing.resolvedAt != null) {
            statusMap["resolvedAtEpochMillis"] = FieldValue.delete()
        }
        updates.add(statusMap)
    }

    return updates
}

fun buildRolloverCloseUpdateMap(closingTask: Task): Map<String, Any> {
    requireValidFirestoreDocumentId(closingTask.id)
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

private fun Instant.toFirestoreEpochMillis(fieldName: String): Long =
    toEpochMilli().also { epochMillis ->
        require(epochMillis >= 0L) { "$fieldName must not be before the Unix epoch" }
    }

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
@IgnoreExtraProperties
data class FirestoreTaskDto(
    @DocumentId val id: String = "",
    val title: String = "",
    val status: String = TaskStatus.OPEN.name,
    val loggedDate: String = "",
    val activeMonth: String = "",
    val targetDate: String? = null,
    val carryoverCount: Long = 0L,
    val originTaskId: String? = null,
    val resolvedAtEpochMillis: Long? = null,
    val sortOrder: Long = 0L,
    val clientCreatedAtEpochMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

fun FirestoreTaskDto.toDomainOrNull(): Task? {
    if (id.isBlank() || title.isBlank()) return null
    val parsedLoggedDate = runCatching { LocalDate.parse(loggedDate) }.getOrNull() ?: return null
    val parsedActiveMonth = runCatching { YearMonth.parse(activeMonth) }.getOrNull() ?: return null
    val parsedStatus = TaskStatus.entries.firstOrNull { it.name == status } ?: TaskStatus.OPEN
    val parsedTargetDate =
        targetDate
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val parsedOriginTaskId = originTaskId?.takeIf { it.isNotBlank() }
    val parsedResolvedAt =
        resolvedAtEpochMillis
            ?.takeIf { it >= 0L }
            ?.let { Instant.ofEpochMilli(it) }
    val createdInstant =
        when {
            clientCreatedAtEpochMillis > 0L -> Instant.ofEpochMilli(clientCreatedAtEpochMillis)
            createdAt != null -> createdAt.toDate().toInstant()
            else -> Instant.EPOCH
        }

    return Task(
        id = id,
        title = title,
        status = parsedStatus,
        loggedDate = parsedLoggedDate,
        activeMonth = parsedActiveMonth,
        targetDate = parsedTargetDate,
        carryoverCount = carryoverCount.toInt().coerceAtLeast(0),
        originTaskId = parsedOriginTaskId,
        resolvedAt = parsedResolvedAt,
        createdAt = createdInstant,
        sortOrder = sortOrder.toInt().coerceAtLeast(0),
    )
}

private const val MAX_CARRYOVER_COUNT = 1000
private const val MAX_SORT_ORDER = 1_000_000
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
    val safeTitle = title.trim().take(Task.MAX_TITLE_LENGTH)
    require(safeTitle.isNotEmpty()) { "Task title must not be blank" }
    require(status != TaskStatus.MIGRATED) { "Cannot create a task directly in MIGRATED status" }

    val safeCarryoverCount = carryoverCount.coerceIn(0, MAX_CARRYOVER_COUNT)
    val safeOriginTaskId = originTaskId?.takeIf { it.isNotBlank() }
    if (safeCarryoverCount == 0) {
        require(safeOriginTaskId == null) {
            "Tasks with carryoverCount == 0 must not set originTaskId"
        }
    } else {
        val requiredOriginTaskId =
            requireNotNull(safeOriginTaskId) {
                "Carried-over tasks must include an originTaskId"
            }
        requireValidFirestoreDocumentId(requiredOriginTaskId)
        require(requiredOriginTaskId != id) {
            "Task originTaskId must differ from task id"
        }
    }

    val raw: Map<String, Any?> =
        mapOf(
            "title" to safeTitle,
            "status" to status.name,
            "loggedDate" to loggedDate.toString(),
            "activeMonth" to activeMonth.toString(),
            "targetDate" to targetDate?.toString(),
            "carryoverCount" to safeCarryoverCount.toLong(),
            "originTaskId" to safeOriginTaskId,
            "resolvedAtEpochMillis" to resolvedAt?.toEpochMilli()?.coerceAtLeast(0L),
            "sortOrder" to sortOrder.coerceIn(0, MAX_SORT_ORDER).toLong(),
            "clientCreatedAtEpochMillis" to createdAt.toEpochMilli().coerceAtLeast(0L),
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
        val safeTitle = updated.title.trim().take(Task.MAX_TITLE_LENGTH)
        require(safeTitle.isNotEmpty()) { "Task title must not be blank" }
        val detailsMap =
            mutableMapOf<String, Any>(
                "title" to safeTitle,
                "sortOrder" to updated.sortOrder.coerceIn(0, MAX_SORT_ORDER).toLong(),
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
            statusMap["resolvedAtEpochMillis"] = updated.resolvedAt.toEpochMilli().coerceAtLeast(0L)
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
        map["resolvedAtEpochMillis"] = resolvedAt.toEpochMilli().coerceAtLeast(0L)
    } else {
        map["resolvedAtEpochMillis"] = FieldValue.delete()
    }
    return map
}

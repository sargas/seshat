package net.neoturbine.seshat.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.ServerTimestamp
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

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

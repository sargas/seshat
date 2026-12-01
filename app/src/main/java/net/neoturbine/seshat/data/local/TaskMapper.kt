package net.neoturbine.seshat.data.local

import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException

/**
 * Maps a persisted [TaskEntity] into the domain [Task] model.
 *
 * Intentionally fail-fast on corrupted enum or date columns so serialization bugs surface loudly
 * with an actionable stack trace rather than silently hiding user tasks. Error messages identify
 * only the failing column name and never include private user task text.
 */
internal fun TaskEntity.toDomain(): Task =
    Task(
        id = id,
        title = title,
        status = parseColumn("status") { TaskStatus.valueOf(status) },
        loggedDate = parseColumn("logged_date") { LocalDate.parse(loggedDate) },
        activeMonth = parseColumn("active_month") { YearMonth.parse(activeMonth) },
        targetDate = targetDate?.let { raw -> parseColumn("target_date") { LocalDate.parse(raw) } },
        carryoverCount = carryoverCount,
        originTaskId = originTaskId,
        resolvedAt = resolvedAt?.let(Instant::ofEpochMilli),
        createdAt = Instant.ofEpochMilli(createdAt),
        sortOrder = sortOrder,
    )

internal fun Task.toEntity(): TaskEntity =
    TaskEntity(
        id = id,
        title = title,
        status = status.name,
        loggedDate = loggedDate.toString(),
        activeMonth = activeMonth.toString(),
        targetDate = targetDate?.toString(),
        carryoverCount = carryoverCount,
        originTaskId = originTaskId,
        resolvedAt = resolvedAt?.toEpochMilli(),
        createdAt = createdAt.toEpochMilli(),
        sortOrder = sortOrder,
    )

private inline fun <T> parseColumn(
    columnName: String,
    parser: () -> T,
): T =
    try {
        parser()
    } catch (e: IllegalArgumentException) {
        throw IllegalStateException("Corrupted task row: invalid '$columnName' column value", e)
    } catch (e: DateTimeParseException) {
        throw IllegalStateException("Corrupted task row: invalid '$columnName' column value", e)
    }

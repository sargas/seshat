package net.neoturbine.seshat.data.local

import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

internal fun TaskEntity.toDomain(): Task = Task(
    id = id,
    title = title,
    status = TaskStatus.valueOf(status),
    loggedDate = LocalDate.parse(loggedDate),
    activeMonth = YearMonth.parse(activeMonth),
    targetDate = targetDate?.let(LocalDate::parse),
    carryoverCount = carryoverCount,
    originTaskId = originTaskId,
    resolvedAt = resolvedAt?.let(Instant::ofEpochMilli),
    createdAt = Instant.ofEpochMilli(createdAt),
    sortOrder = sortOrder
)

internal fun Task.toEntity(): TaskEntity = TaskEntity(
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
    sortOrder = sortOrder
)

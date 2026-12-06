package net.neoturbine.seshat.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class FirestoreModelsTest {
    private val baseTask =
        Task(
            id = "task-1",
            title = "Draft monthly goals",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 29),
            activeMonth = YearMonth.of(2026, 11),
            targetDate = LocalDate.of(2026, 12, 5),
            carryoverCount = 0,
            originTaskId = null,
            resolvedAt = null,
            createdAt = Instant.ofEpochMilli(1_700_000_000_000L),
            sortOrder = 1,
        )

    private val baseDto =
        FirestoreTaskDto(
            id = "task-1",
            title = "Draft monthly goals",
            status = TaskStatus.OPEN.name,
            loggedDate = "2026-11-29",
            activeMonth = "2026-11",
            targetDate = "2026-12-05",
            carryoverCount = 2L,
            originTaskId = "task-origin",
            resolvedAtEpochMillis = 1_700_000_050_000L,
            sortOrder = 4L,
            clientCreatedAtEpochMillis = 1_700_000_000_000L,
            createdAt = Timestamp(1_600_000_000L, 0),
        )

    // --- toDomainOrNull ---

    @Test
    fun `toDomainOrNull maps valid full DTO and prefers clientCreatedAtEpochMillis over server createdAt`() {
        val domain = baseDto.toDomainOrNull()

        assertNotNull(domain)
        assertEquals(
            Task(
                id = "task-1",
                title = "Draft monthly goals",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 11, 29),
                activeMonth = YearMonth.of(2026, 11),
                targetDate = LocalDate.of(2026, 12, 5),
                carryoverCount = 2,
                originTaskId = "task-origin",
                resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L),
                createdAt = Instant.ofEpochMilli(1_700_000_000_000L),
                sortOrder = 4,
            ),
            domain,
        )
    }

    @Test
    fun `toDomainOrNull falls back to server createdAt and then Instant EPOCH when clientCreatedAt is non-positive`() {
        val fromServerTimestamp =
            baseDto
                .copy(
                    clientCreatedAtEpochMillis = 0L,
                    createdAt = Timestamp(1_650_000_000L, 0),
                ).toDomainOrNull()
        assertEquals(Instant.ofEpochSecond(1_650_000_000L), fromServerTimestamp?.createdAt)

        val fromEpochFallback =
            baseDto
                .copy(
                    clientCreatedAtEpochMillis = -50L,
                    createdAt = null,
                ).toDomainOrNull()
        assertEquals(Instant.EPOCH, fromEpochFallback?.createdAt)
    }

    @Test
    fun `toDomainOrNull returns null when required fields are blank or malformed`() {
        assertNull(baseDto.copy(id = "").toDomainOrNull())
        assertNull(baseDto.copy(id = "   ").toDomainOrNull())
        assertNull(baseDto.copy(title = "").toDomainOrNull())
        assertNull(baseDto.copy(title = " \t ").toDomainOrNull())
        assertNull(baseDto.copy(loggedDate = "not-a-date").toDomainOrNull())
        assertNull(baseDto.copy(loggedDate = "2026-13-40").toDomainOrNull())
        assertNull(baseDto.copy(activeMonth = "2026-13").toDomainOrNull())
        assertNull(baseDto.copy(activeMonth = "").toDomainOrNull())
    }

    @Test
    fun `toDomainOrNull sanitizes unknown status blank or invalid optionals and negative counters`() {
        val domain =
            baseDto
                .copy(
                    status = "FUTURE_UNKNOWN_STATUS",
                    targetDate = "not-a-date",
                    originTaskId = "   ",
                    resolvedAtEpochMillis = -1L,
                    carryoverCount = -3L,
                    sortOrder = -10L,
                ).toDomainOrNull()

        assertNotNull(domain)
        assertEquals(TaskStatus.OPEN, domain?.status)
        assertNull(domain?.targetDate)
        assertNull(domain?.originTaskId)
        assertNull(domain?.resolvedAt)
        assertEquals(0, domain?.carryoverCount)
        assertEquals(0, domain?.sortOrder)

        val blankTargetZeroResolved =
            baseDto
                .copy(
                    targetDate = "  ",
                    resolvedAtEpochMillis = 0L,
                ).toDomainOrNull()
        assertNull(blankTargetZeroResolved?.targetDate)
        assertEquals(Instant.EPOCH, blankTargetZeroResolved?.resolvedAt)
    }

    // --- toFirestoreCreateMap ---

    @Test
    fun `toFirestoreCreateMap serializes valid fresh, resolved, and carried-over tasks`() {
        val freshMap = baseTask.toFirestoreCreateMap()
        assertEquals("Draft monthly goals", freshMap["title"])
        assertEquals(TaskStatus.OPEN.name, freshMap["status"])
        assertEquals("2026-11-29", freshMap["loggedDate"])
        assertEquals("2026-11", freshMap["activeMonth"])
        assertEquals("2026-12-05", freshMap["targetDate"])
        assertEquals(0L, freshMap["carryoverCount"])
        assertEquals(1L, freshMap["sortOrder"])
        assertEquals(1_700_000_000_000L, freshMap["clientCreatedAtEpochMillis"])
        assertEquals(FieldValue.serverTimestamp(), freshMap["createdAt"])
        assertEquals(FieldValue.serverTimestamp(), freshMap["updatedAt"])
        assertFalse(freshMap.containsKey("originTaskId"))
        assertFalse(freshMap.containsKey("resolvedAtEpochMillis"))
        assertFalse(freshMap.containsKey("id"))

        val doneRestoreMap =
            baseTask
                .copy(
                    status = TaskStatus.DONE,
                    resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L),
                    targetDate = null,
                ).toFirestoreCreateMap()
        assertEquals(TaskStatus.DONE.name, doneRestoreMap["status"])
        assertEquals(1_700_000_050_000L, doneRestoreMap["resolvedAtEpochMillis"])
        assertFalse(doneRestoreMap.containsKey("targetDate"))

        val carriedMap =
            baseTask
                .copy(
                    id = "task-2",
                    carryoverCount = 1,
                    originTaskId = "task-1",
                ).toFirestoreCreateMap()
        assertEquals(1L, carriedMap["carryoverCount"])
        assertEquals("task-1", carriedMap["originTaskId"])
    }

    @Test
    fun `toFirestoreCreateMap trims and truncates title clamps numeric bounds and treats blank origin as null`() {
        val oversizedTitle = "  " + "a".repeat(Task.MAX_TITLE_LENGTH + 25) + "  "
        val clampedFresh =
            baseTask
                .copy(
                    title = oversizedTitle,
                    carryoverCount = -5,
                    originTaskId = "   ",
                    sortOrder = -10,
                    createdAt = Instant.ofEpochMilli(-500L),
                    resolvedAt = Instant.ofEpochMilli(-100L),
                ).toFirestoreCreateMap()

        assertEquals(Task.MAX_TITLE_LENGTH, (clampedFresh["title"] as String).length)
        assertEquals(0L, clampedFresh["carryoverCount"])
        assertFalse(clampedFresh.containsKey("originTaskId"))
        assertEquals(0L, clampedFresh["sortOrder"])
        assertEquals(0L, clampedFresh["clientCreatedAtEpochMillis"])
        assertEquals(0L, clampedFresh["resolvedAtEpochMillis"])

        val clampedMax =
            baseTask
                .copy(
                    id = "task-2",
                    carryoverCount = 5_000,
                    originTaskId = "task-1",
                    sortOrder = 9_999_999,
                ).toFirestoreCreateMap()
        assertEquals(1000L, clampedMax["carryoverCount"])
        assertEquals(1_000_000L, clampedMax["sortOrder"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects whitespace-only titles`() {
        baseTask.copy(title = "  \t\n  ").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects creating tasks directly in MIGRATED status`() {
        baseTask.copy(status = TaskStatus.MIGRATED).toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects carryoverCount greater than zero without originTaskId`() {
        baseTask.copy(carryoverCount = 1, originTaskId = null).toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects carryoverCount greater than zero with blank originTaskId`() {
        baseTask.copy(carryoverCount = 1, originTaskId = "   ").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects carryoverCount zero with originTaskId`() {
        baseTask.copy(carryoverCount = 0, originTaskId = "task-origin").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects self-referential originTaskId`() {
        baseTask.copy(id = "task-1", carryoverCount = 1, originTaskId = "task-1").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects document IDs outside firestore rule bounds`() {
        baseTask.copy(id = "task.with.dot").toFirestoreCreateMap()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects origin IDs outside firestore rule bounds`() {
        baseTask
            .copy(
                id = "task-2",
                carryoverCount = 1,
                originTaskId = "origin.with.dot",
            ).toFirestoreCreateMap()
    }

    // --- buildFirestoreTaskUpdateMaps ---

    @Test
    fun `buildFirestoreTaskUpdateMaps returns empty list when nothing changed`() {
        val updates = buildFirestoreTaskUpdateMaps(baseTask, baseTask.copy())
        assertTrue(updates.isEmpty())
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps emits single Action 1 map when only details change`() {
        val updated =
            baseTask.copy(
                title = "  Refine Q4 goals  ",
                targetDate = null,
                sortOrder = 3,
            )

        val updates = buildFirestoreTaskUpdateMaps(baseTask, updated)

        assertEquals(1, updates.size)
        val detailsMap = updates.single()
        assertEquals("Refine Q4 goals", detailsMap["title"])
        assertEquals(3L, detailsMap["sortOrder"])
        assertEquals(FieldValue.delete(), detailsMap["targetDate"])
        assertEquals(FieldValue.serverTimestamp(), detailsMap["updatedAt"])
        assertFalse(detailsMap.containsKey("status"))
        assertFalse(detailsMap.containsKey("resolvedAtEpochMillis"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps truncates oversized title clamps sortOrder and omits null targetDate delete`() {
        val noTargetBase = baseTask.copy(targetDate = null)
        val updated =
            noTargetBase.copy(
                title = "  " + "b".repeat(Task.MAX_TITLE_LENGTH + 40) + "  ",
                sortOrder = 2_000_000,
            )

        val detailsMap = buildFirestoreTaskUpdateMaps(noTargetBase, updated).single()
        assertEquals(Task.MAX_TITLE_LENGTH, (detailsMap["title"] as String).length)
        assertEquals(1_000_000L, detailsMap["sortOrder"])
        assertFalse(detailsMap.containsKey("targetDate"))

        val negativeSortMap = buildFirestoreTaskUpdateMaps(noTargetBase, noTargetBase.copy(sortOrder = -5)).single()
        assertEquals(0L, negativeSortMap["sortOrder"])
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps emits single Action 2 map when only status changes`() {
        val resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L)
        val updated = baseTask.copy(status = TaskStatus.DONE, resolvedAt = resolvedAt)

        val updates = buildFirestoreTaskUpdateMaps(baseTask, updated)

        assertEquals(1, updates.size)
        val statusMap = updates.single()
        assertEquals(TaskStatus.DONE.name, statusMap["status"])
        assertEquals(resolvedAt.toEpochMilli(), statusMap["resolvedAtEpochMillis"])
        assertEquals(FieldValue.serverTimestamp(), statusMap["updatedAt"])
        assertFalse(statusMap.containsKey("title"))
        assertFalse(statusMap.containsKey("targetDate"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps clamps negative resolvedAt and omits delete when resolvedAt stays null`() {
        val negativeResolvedMap =
            buildFirestoreTaskUpdateMaps(
                existing = baseTask,
                updated = baseTask.copy(status = TaskStatus.DONE, resolvedAt = Instant.ofEpochMilli(-10L)),
            ).single()
        assertEquals(0L, negativeResolvedMap["resolvedAtEpochMillis"])

        val nullResolvedStatusMap =
            buildFirestoreTaskUpdateMaps(
                existing = baseTask,
                updated = baseTask.copy(status = TaskStatus.CROSSED_OUT, resolvedAt = null),
            ).single()
        assertEquals(TaskStatus.CROSSED_OUT.name, nullResolvedStatusMap["status"])
        assertFalse(nullResolvedStatusMap.containsKey("resolvedAtEpochMillis"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps emits Action 1 before Action 2 when both details and status change`() {
        val resolvedAt = Instant.ofEpochMilli(1_700_000_099_000L)
        val updated =
            baseTask.copy(
                title = "Finalized title",
                targetDate = LocalDate.of(2026, 12, 10),
                sortOrder = 5,
                status = TaskStatus.MIGRATED,
                resolvedAt = resolvedAt,
            )

        val updates = buildFirestoreTaskUpdateMaps(baseTask, updated)

        assertEquals(2, updates.size)

        val action1 = updates[0]
        assertEquals(setOf("title", "sortOrder", "targetDate", "updatedAt"), action1.keys)
        assertEquals("Finalized title", action1["title"])
        assertEquals(5L, action1["sortOrder"])
        assertEquals("2026-12-10", action1["targetDate"])

        val action2 = updates[1]
        assertEquals(setOf("status", "resolvedAtEpochMillis", "updatedAt"), action2.keys)
        assertEquals(TaskStatus.MIGRATED.name, action2["status"])
        assertEquals(resolvedAt.toEpochMilli(), action2["resolvedAtEpochMillis"])
    }

    @Test
    fun `buildFirestoreTaskUpdateMaps deletes resolvedAtEpochMillis when reopening resolved task`() {
        val doneTask =
            baseTask.copy(
                status = TaskStatus.DONE,
                resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L),
            )
        val reopened = doneTask.copy(status = TaskStatus.OPEN, resolvedAt = null)

        val updates = buildFirestoreTaskUpdateMaps(doneTask, reopened)

        assertEquals(1, updates.size)
        assertEquals(TaskStatus.OPEN.name, updates.single()["status"])
        assertEquals(FieldValue.delete(), updates.single()["resolvedAtEpochMillis"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `buildFirestoreTaskUpdateMaps rejects updating terminal MIGRATED task`() {
        val migrated = baseTask.copy(status = TaskStatus.MIGRATED)
        buildFirestoreTaskUpdateMaps(migrated, migrated.copy(title = "Edited archived task"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `buildFirestoreTaskUpdateMaps rejects updating title to whitespace-only`() {
        buildFirestoreTaskUpdateMaps(baseTask, baseTask.copy(title = " \t\n "))
    }

    // --- buildRolloverCloseUpdateMap ---

    @Test
    fun `buildRolloverCloseUpdateMap emits Action 2 fields with resolved timestamp and clamps negative timestamps`() {
        val resolvedAt = Instant.ofEpochMilli(1_700_000_123_000L)
        val migratedMap =
            buildRolloverCloseUpdateMap(
                baseTask.copy(
                    status = TaskStatus.MIGRATED,
                    resolvedAt = resolvedAt,
                ),
            )

        assertEquals(setOf("status", "resolvedAtEpochMillis", "updatedAt"), migratedMap.keys)
        assertEquals(TaskStatus.MIGRATED.name, migratedMap["status"])
        assertEquals(resolvedAt.toEpochMilli(), migratedMap["resolvedAtEpochMillis"])
        assertEquals(FieldValue.serverTimestamp(), migratedMap["updatedAt"])

        val clampedMap =
            buildRolloverCloseUpdateMap(
                baseTask.copy(
                    status = TaskStatus.CROSSED_OUT,
                    resolvedAt = Instant.ofEpochMilli(-250L),
                ),
            )
        assertEquals(TaskStatus.CROSSED_OUT.name, clampedMap["status"])
        assertEquals(0L, clampedMap["resolvedAtEpochMillis"])
    }

    @Test
    fun `buildRolloverCloseUpdateMap deletes resolvedAtEpochMillis when closing task has null resolvedAt`() {
        val map =
            buildRolloverCloseUpdateMap(
                baseTask.copy(
                    status = TaskStatus.DONE,
                    resolvedAt = null,
                ),
            )

        assertEquals(setOf("status", "resolvedAtEpochMillis", "updatedAt"), map.keys)
        assertEquals(TaskStatus.DONE.name, map["status"])
        assertEquals(FieldValue.delete(), map["resolvedAtEpochMillis"])
        assertEquals(FieldValue.serverTimestamp(), map["updatedAt"])
    }
}

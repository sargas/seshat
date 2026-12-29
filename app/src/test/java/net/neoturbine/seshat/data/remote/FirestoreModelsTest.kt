package net.neoturbine.seshat.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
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
            updatedAt = Timestamp(1_600_000_100L, 0),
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
    fun `toDomainOrNull preserves a zero client creation timestamp`() {
        val domain = baseDto.copy(clientCreatedAtEpochMillis = 0L).toDomainOrNull()

        assertEquals(Instant.EPOCH, domain?.createdAt)
    }

    @Test
    fun `toDomainOrNull returns null when required fields are blank or malformed`() {
        assertNull(baseDto.copy(id = "").toDomainOrNull())
        assertNull(baseDto.copy(id = "   ").toDomainOrNull())
        assertNull(baseDto.copy(id = "task.with.dot").toDomainOrNull())
        assertNull(baseDto.copy(title = "").toDomainOrNull())
        assertNull(baseDto.copy(title = " \t ").toDomainOrNull())
        assertNull(baseDto.copy(title = "a".repeat(Task.MAX_TITLE_LENGTH + 1)).toDomainOrNull())
        assertNull(baseDto.copy(loggedDate = "not-a-date").toDomainOrNull())
        assertNull(baseDto.copy(loggedDate = "2026-13-40").toDomainOrNull())
        assertNull(baseDto.copy(activeMonth = "2026-13").toDomainOrNull())
        assertNull(baseDto.copy(activeMonth = "").toDomainOrNull())
    }

    @Test
    fun `toDomainOrNull rejects unknown status malformed optionals and out of range values`() {
        assertNull(baseDto.copy(status = "FUTURE_UNKNOWN_STATUS").toDomainOrNull())
        assertNull(baseDto.copy(status = "").toDomainOrNull())
        assertNull(baseDto.copy(targetDate = "not-a-date").toDomainOrNull())
        assertNull(baseDto.copy(targetDate = "  ").toDomainOrNull())
        assertNull(baseDto.copy(originTaskId = "   ").toDomainOrNull())
        assertNull(baseDto.copy(resolvedAtEpochMillis = -1L).toDomainOrNull())
        assertNull(baseDto.copy(carryoverCount = -1L).toDomainOrNull())
        assertNull(baseDto.copy(carryoverCount = 1001L).toDomainOrNull())
        assertNull(baseDto.copy(sortOrder = -1L).toDomainOrNull())
        assertNull(baseDto.copy(sortOrder = 1_000_001L).toDomainOrNull())
        assertNull(baseDto.copy(clientCreatedAtEpochMillis = -1L).toDomainOrNull())
        assertNull(baseDto.copy(createdAt = null).toDomainOrNull())
        assertNull(baseDto.copy(updatedAt = null).toDomainOrNull())
    }

    @Test
    fun `toDomainOrNull rejects missing required Firestore counters`() {
        assertNull(baseDto.copy(carryoverCount = FirestoreTaskDto().carryoverCount).toDomainOrNull())
        assertNull(baseDto.copy(sortOrder = FirestoreTaskDto().sortOrder).toDomainOrNull())
        assertNull(
            baseDto.copy(clientCreatedAtEpochMillis = FirestoreTaskDto().clientCreatedAtEpochMillis).toDomainOrNull(),
        )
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
    fun `toFirestoreCreateMap preserves valid title and rule boundary values`() {
        val title = "  " + "a".repeat(Task.MAX_TITLE_LENGTH - 4) + "  "
        val boundaryTask =
            baseTask.copy(
                id = "task-2",
                title = title,
                carryoverCount = 1000,
                originTaskId = "task-1",
                sortOrder = 1_000_000,
            )

        val map = boundaryTask.toFirestoreCreateMap()

        assertEquals(title, map["title"])
        assertEquals(1000L, map["carryoverCount"])
        assertEquals("task-1", map["originTaskId"])
        assertEquals(1_000_000L, map["sortOrder"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toFirestoreCreateMap rejects creating tasks directly in MIGRATED status`() {
        baseTask.copy(status = TaskStatus.MIGRATED).toFirestoreCreateMap()
    }

    // --- buildFirestoreTaskUpdateMap ---

    @Test
    fun `buildFirestoreTaskUpdateMap returns null when nothing changed`() {
        assertNull(buildFirestoreTaskUpdateMap(baseTask, baseTask.copy()))
    }

    @Test
    fun `buildFirestoreTaskUpdateMap emits detail fields when only details change`() {
        val updated =
            baseTask.copy(
                title = "  Refine Q4 goals  ",
                targetDate = null,
                sortOrder = 3,
            )

        val detailsMap = checkNotNull(buildFirestoreTaskUpdateMap(baseTask, updated))
        assertEquals("  Refine Q4 goals  ", detailsMap["title"])
        assertEquals(3L, detailsMap["sortOrder"])
        assertEquals(FieldValue.delete(), detailsMap["targetDate"])
        assertEquals(FieldValue.serverTimestamp(), detailsMap["updatedAt"])
        assertFalse(detailsMap.containsKey("status"))
        assertFalse(detailsMap.containsKey("resolvedAtEpochMillis"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMap preserves valid boundary values and omits null targetDate delete`() {
        val noTargetBase = baseTask.copy(targetDate = null)
        val title = "b".repeat(Task.MAX_TITLE_LENGTH)
        val updated =
            noTargetBase.copy(
                title = title,
                sortOrder = 1_000_000,
            )

        val detailsMap = checkNotNull(buildFirestoreTaskUpdateMap(noTargetBase, updated))
        assertEquals(title, detailsMap["title"])
        assertEquals(1_000_000L, detailsMap["sortOrder"])
        assertFalse(detailsMap.containsKey("targetDate"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMap emits status fields when only status changes`() {
        val resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L)
        val updated = baseTask.copy(status = TaskStatus.DONE, resolvedAt = resolvedAt)

        val statusMap = checkNotNull(buildFirestoreTaskUpdateMap(baseTask, updated))
        assertEquals(TaskStatus.DONE.name, statusMap["status"])
        assertEquals(resolvedAt.toEpochMilli(), statusMap["resolvedAtEpochMillis"])
        assertEquals(FieldValue.serverTimestamp(), statusMap["updatedAt"])
        assertFalse(statusMap.containsKey("title"))
        assertFalse(statusMap.containsKey("targetDate"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMap rejects negative resolvedAt and omits delete when resolvedAt stays null`() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            buildFirestoreTaskUpdateMap(
                existing = baseTask,
                updated = baseTask.copy(status = TaskStatus.DONE, resolvedAt = Instant.ofEpochMilli(-10L)),
            )
        }
        val nullResolvedStatusMap =
            checkNotNull(
                buildFirestoreTaskUpdateMap(
                    existing = baseTask,
                    updated = baseTask.copy(status = TaskStatus.CROSSED_OUT, resolvedAt = null),
                ),
            )
        assertEquals(TaskStatus.CROSSED_OUT.name, nullResolvedStatusMap["status"])
        assertFalse(nullResolvedStatusMap.containsKey("resolvedAtEpochMillis"))
    }

    @Test
    fun `buildFirestoreTaskUpdateMap merges details and status into one atomic update payload`() {
        val resolvedAt = Instant.ofEpochMilli(1_700_000_099_000L)
        val updated =
            baseTask.copy(
                title = "Finalized title",
                targetDate = LocalDate.of(2026, 12, 10),
                sortOrder = 5,
                status = TaskStatus.MIGRATED,
                resolvedAt = resolvedAt,
            )

        val combined = checkNotNull(buildFirestoreTaskUpdateMap(baseTask, updated))

        assertEquals(
            setOf("title", "sortOrder", "targetDate", "status", "resolvedAtEpochMillis", "updatedAt"),
            combined.keys,
        )
        assertEquals("Finalized title", combined["title"])
        assertEquals(5L, combined["sortOrder"])
        assertEquals("2026-12-10", combined["targetDate"])
        assertEquals(TaskStatus.MIGRATED.name, combined["status"])
        assertEquals(resolvedAt.toEpochMilli(), combined["resolvedAtEpochMillis"])
        assertEquals(FieldValue.serverTimestamp(), combined["updatedAt"])
    }

    @Test
    fun `buildFirestoreTaskUpdateMap deletes resolvedAtEpochMillis when reopening resolved task`() {
        val doneTask =
            baseTask.copy(
                status = TaskStatus.DONE,
                resolvedAt = Instant.ofEpochMilli(1_700_000_050_000L),
            )
        val reopened = doneTask.copy(status = TaskStatus.OPEN, resolvedAt = null)

        val update = checkNotNull(buildFirestoreTaskUpdateMap(doneTask, reopened))
        assertEquals(TaskStatus.OPEN.name, update["status"])
        assertEquals(FieldValue.delete(), update["resolvedAtEpochMillis"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `buildFirestoreTaskUpdateMap rejects updating terminal MIGRATED task`() {
        val migrated = baseTask.copy(status = TaskStatus.MIGRATED)
        buildFirestoreTaskUpdateMap(migrated, migrated.copy(title = "Edited archived task"))
    }

    // --- buildJournalMetaCreateMap & buildJournalMetaUpdateMap ---

    @Test
    fun `buildJournalMetaCreateMap serializes optional reflection date and server timestamps`() {
        val minimal = buildJournalMetaCreateMap(activeYearMonth = YearMonth.of(2026, 11))
        assertEquals(setOf("activeYearMonth", "createdAt", "updatedAt"), minimal.keys)
        assertEquals("2026-11", minimal["activeYearMonth"])
        assertEquals(FieldValue.serverTimestamp(), minimal["createdAt"])
        assertEquals(FieldValue.serverTimestamp(), minimal["updatedAt"])

        val withReflection =
            buildJournalMetaCreateMap(
                activeYearMonth = YearMonth.of(2026, 12),
                lastDailyReflectionDate = LocalDate.of(2026, 12, 1),
            )
        assertEquals(
            setOf("activeYearMonth", "lastDailyReflectionDate", "createdAt", "updatedAt"),
            withReflection.keys,
        )
        assertEquals("2026-12", withReflection["activeYearMonth"])
        assertEquals("2026-12-01", withReflection["lastDailyReflectionDate"])
    }

    @Test
    fun `buildJournalMetaUpdateMap serializes active month and set or deleted reflection date`() {
        val clearReflection =
            buildJournalMetaUpdateMap(
                updateLastDailyReflectionDate = true,
                lastDailyReflectionDate = null,
            )
        assertEquals(setOf("lastDailyReflectionDate", "updatedAt"), clearReflection.keys)
        assertEquals(FieldValue.delete(), clearReflection["lastDailyReflectionDate"])
        assertEquals(FieldValue.serverTimestamp(), clearReflection["updatedAt"])

        val rolloverAdvance =
            buildJournalMetaUpdateMap(
                activeYearMonth = YearMonth.of(2026, 12),
                updateLastDailyReflectionDate = true,
                lastDailyReflectionDate = LocalDate.of(2026, 12, 1),
            )
        assertEquals(setOf("activeYearMonth", "lastDailyReflectionDate", "updatedAt"), rolloverAdvance.keys)
        assertEquals("2026-12", rolloverAdvance["activeYearMonth"])
        assertEquals("2026-12-01", rolloverAdvance["lastDailyReflectionDate"])
        assertEquals(FieldValue.serverTimestamp(), rolloverAdvance["updatedAt"])
    }

    // --- buildRolloverCloseUpdateMap ---

    @Test
    fun `buildRolloverCloseUpdateMap emits Action 2 fields and rejects negative timestamps`() {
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

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            buildRolloverCloseUpdateMap(
                baseTask.copy(
                    status = TaskStatus.CROSSED_OUT,
                    resolvedAt = Instant.ofEpochMilli(-250L),
                ),
            )
        }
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

    // --- buildArchivedMonthCreateMap & toArchivedYearMonthOrNull ---

    @Test
    fun `buildArchivedMonthCreateMap serializes yearMonth and archivedAt server timestamp`() {
        val map = buildArchivedMonthCreateMap(YearMonth.of(2026, 11))

        assertEquals(setOf("yearMonth", "archivedAt"), map.keys)
        assertEquals("2026-11", map["yearMonth"])
        assertEquals(FieldValue.serverTimestamp(), map["archivedAt"])
    }

    @Test
    fun `toArchivedYearMonthOrNull validates document ID and matching yearMonth field`() {
        fun snap(
            id: String,
            yearMonthField: String?,
        ): DocumentSnapshot =
            Mockito.mock(DocumentSnapshot::class.java).also {
                Mockito.`when`(it.id).thenReturn(id)
                Mockito.`when`(it.getString("yearMonth")).thenReturn(yearMonthField)
            }

        assertEquals(YearMonth.of(2026, 11), snap("2026-11", "2026-11").toArchivedYearMonthOrNull())
        assertEquals(YearMonth.of(2026, 11), snap("2026-11", null).toArchivedYearMonthOrNull())
        assertNull(snap("2026-13", "2026-13").toArchivedYearMonthOrNull())
        assertNull(snap("bad-id", "bad-id").toArchivedYearMonthOrNull())
        assertNull(snap("2026-11", "2026-10").toArchivedYearMonthOrNull())
    }

    // --- toJournalMeta, toJournalMetaOrNull & toDomainTaskOrNull ---

    @Test
    fun `toJournalMeta reads fields directly and falls back on missing malformed or wrong-typed values`() {
        val fallback = YearMonth.of(2026, 11)
        assertEquals(
            JournalMeta(activeYearMonth = fallback, lastDailyReflectionDate = null),
            stubMetaSnapshot(exists = false).toJournalMeta(fallback),
        )
        assertEquals(
            JournalMeta(activeYearMonth = YearMonth.of(2026, 12), lastDailyReflectionDate = LocalDate.of(2026, 12, 5)),
            stubMetaSnapshot(
                activeYearMonth = "2026-12",
                lastDailyReflectionDate = "2026-12-05",
            ).toJournalMeta(fallback),
        )
        assertEquals(
            JournalMeta(activeYearMonth = fallback, lastDailyReflectionDate = null),
            stubMetaSnapshot(
                activeYearMonth = "bad-month",
                lastDailyReflectionDate = "bad-date",
            ).toJournalMeta(fallback),
        )
        val wrongTypeSnap =
            Mockito.mock(DocumentSnapshot::class.java).also {
                Mockito.`when`(it.exists()).thenReturn(true)
                Mockito.`when`(it.getString("activeYearMonth")).thenThrow(RuntimeException("not a string"))
                Mockito.`when`(it.getString("lastDailyReflectionDate")).thenThrow(RuntimeException("not a string"))
            }
        assertEquals(
            JournalMeta(activeYearMonth = fallback, lastDailyReflectionDate = null),
            wrongTypeSnap.toJournalMeta(fallback),
        )
    }

    @Test
    fun `toJournalMetaOrNull returns null when absent or activeYearMonth is invalid or wrong-typed`() {
        assertNull(stubMetaSnapshot(exists = false).toJournalMetaOrNull())
        assertNull(stubMetaSnapshot(activeYearMonth = null).toJournalMetaOrNull())
        assertNull(stubMetaSnapshot(activeYearMonth = "2026-13").toJournalMetaOrNull())
        val wrongTypeSnap =
            Mockito.mock(DocumentSnapshot::class.java).also {
                Mockito.`when`(it.exists()).thenReturn(true)
                Mockito.`when`(it.getString("activeYearMonth")).thenThrow(RuntimeException("not a string"))
                Mockito.`when`(it.getString("lastDailyReflectionDate")).thenThrow(RuntimeException("not a string"))
            }
        assertNull(wrongTypeSnap.toJournalMetaOrNull())
        assertEquals(
            JournalMeta(activeYearMonth = YearMonth.of(2026, 12), lastDailyReflectionDate = null),
            stubMetaSnapshot(activeYearMonth = "2026-12", lastDailyReflectionDate = "not-a-date").toJournalMetaOrNull(),
        )
    }

    @Test
    fun `toDomainTaskOrNull returns null when snapshot is absent or invalid and maps valid snapshot`() {
        val missing = Mockito.mock(DocumentSnapshot::class.java).also { Mockito.`when`(it.exists()).thenReturn(false) }
        assertNull(missing.toDomainTaskOrNull())

        val invalid =
            Mockito.mock(DocumentSnapshot::class.java).also {
                Mockito.`when`(it.exists()).thenReturn(true)
                Mockito
                    .`when`(
                        it.toObject(FirestoreTaskDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    ).thenReturn(baseDto.copy(status = "UNKNOWN"))
            }
        assertNull(invalid.toDomainTaskOrNull())

        val valid =
            Mockito.mock(DocumentSnapshot::class.java).also {
                Mockito.`when`(it.exists()).thenReturn(true)
                Mockito
                    .`when`(
                        it.toObject(FirestoreTaskDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                    ).thenReturn(baseDto)
            }
        assertEquals(baseDto.toDomainOrNull(), valid.toDomainTaskOrNull())
    }
}

package net.neoturbine.seshat.data.export

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.neoturbine.seshat.domain.model.JournalExportSnapshot
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class JsonJournalExportSerializerTest {
    private val serializer = JsonJournalExportSerializer()

    @Test
    fun `encodes schemaVersion account journalMeta and tasks with intuitive fields and explicit nulls`() {
        val specialTitle =
            """
            Review "Q4" notes
            with Café ☕ & <tags>
            """.trimIndent()
        val migratedOrigin =
            testTask(
                id = "task-origin",
                title = specialTitle,
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 10, 12),
                activeMonth = YearMonth.of(2026, 10),
                targetDate = LocalDate.of(2026, 10, 20),
                carryoverCount = 0,
                originTaskId = null,
                createdAt = Instant.parse("2026-10-12T08:30:00Z"),
                resolvedAt = Instant.parse("2026-11-01T10:00:00Z"),
                sortOrder = 2,
            )
        val carriedTask =
            testTask(
                id = "task-carried",
                title = "Follow up on Q4 notes",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 10, 12),
                activeMonth = YearMonth.of(2026, 11),
                targetDate = null,
                carryoverCount = 1,
                originTaskId = "task-origin",
                createdAt = Instant.parse("2026-11-01T10:00:00Z"),
                resolvedAt = null,
                sortOrder = 0,
            )

        val snapshot =
            JournalExportSnapshot(
                exportedAt = Instant.parse("2026-12-25T16:15:00Z"),
                account =
                    UserAccount(
                        uid = "alice_uid_123",
                        displayName = "Example User",
                        email = "example@example.com",
                    ),
                journalMeta =
                    JournalMeta(
                        activeYearMonth = YearMonth.of(2026, 12),
                        lastDailyReflectionDate = LocalDate.of(2026, 12, 24),
                    ),
                archivedMonths = listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
                tasks = listOf(migratedOrigin, carriedTask),
            )

        val jsonText = serializer.encodeJson(snapshot)

        assertTrue("Expected trailing newline", jsonText.endsWith("\n"))
        val expectedPrettyLine = "\n" + """  "schemaVersion": 1"""
        assertTrue("Expected pretty-printed indentation", jsonText.contains(expectedPrettyLine))

        val root = Json.parseToJsonElement(jsonText).jsonObject
        assertEquals(1, root.getValue("schemaVersion").jsonPrimitive.int)
        assertEquals("2026-12-25T16:15:00Z", root.getValue("exportedAt").jsonPrimitive.content)

        val account = root.getValue("account").jsonObject
        assertEquals("alice_uid_123", account.getValue("uid").jsonPrimitive.content)
        assertEquals("example@example.com", account.getValue("email").jsonPrimitive.content)
        assertEquals("Example User", account.getValue("displayName").jsonPrimitive.content)

        val meta = root.getValue("journalMeta").jsonObject
        assertEquals("2026-12", meta.getValue("activeYearMonth").jsonPrimitive.content)
        assertEquals("2026-12-24", meta.getValue("lastDailyReflectionDate").jsonPrimitive.content)

        val archivedMonths = root.getValue("archivedMonths").jsonArray
        assertEquals(listOf("2026-10", "2026-11"), archivedMonths.map { it.jsonPrimitive.content })

        val tasks = root.getValue("tasks").jsonArray
        assertEquals(2, tasks.size)

        val first = tasks[0].jsonObject
        assertEquals("task-origin", first.getValue("id").jsonPrimitive.content)
        assertEquals(specialTitle, first.getValue("title").jsonPrimitive.content)
        assertEquals("MIGRATED", first.getValue("status").jsonPrimitive.content)
        assertEquals("2026-10-12", first.getValue("loggedDate").jsonPrimitive.content)
        assertEquals("2026-10", first.getValue("activeMonth").jsonPrimitive.content)
        assertEquals("2026-10-20", first.getValue("targetDate").jsonPrimitive.content)
        assertEquals(0, first.getValue("carryoverCount").jsonPrimitive.int)
        assertEquals(JsonNull, first.getValue("originTaskId"))
        assertEquals("2026-10-12T08:30:00Z", first.getValue("createdAt").jsonPrimitive.content)
        assertEquals("2026-11-01T10:00:00Z", first.getValue("resolvedAt").jsonPrimitive.content)
        assertEquals(2, first.getValue("sortOrder").jsonPrimitive.int)

        val second = tasks[1].jsonObject
        assertEquals("task-carried", second.getValue("id").jsonPrimitive.content)
        assertEquals(JsonNull, second.getValue("targetDate"))
        assertEquals(1, second.getValue("carryoverCount").jsonPrimitive.int)
        assertEquals("task-origin", second.getValue("originTaskId").jsonPrimitive.content)
        assertEquals(JsonNull, second.getValue("resolvedAt"))
    }

    @Test
    fun `encodes null journalMeta nullable account properties and empty task list cleanly`() {
        val snapshot =
            JournalExportSnapshot(
                exportedAt = Instant.parse("2026-12-25T16:15:00Z"),
                account = UserAccount(uid = "uid-empty", displayName = null, email = null),
                journalMeta = null,
                tasks = emptyList(),
            )

        val root = Json.parseToJsonElement(serializer.encodeJson(snapshot)).jsonObject
        val account = root.getValue("account").jsonObject
        assertEquals("uid-empty", account.getValue("uid").jsonPrimitive.content)
        assertEquals(JsonNull, account.getValue("email"))
        assertEquals(JsonNull, account.getValue("displayName"))
        assertEquals(JsonNull, root.getValue("journalMeta"))
        assertEquals(0, root.getValue("archivedMonths").jsonArray.size)
        assertEquals(0, root.getValue("tasks").jsonArray.size)
    }
}

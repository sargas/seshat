package net.neoturbine.seshat.data.export

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.neoturbine.seshat.domain.model.JournalExportSnapshot
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.JournalExportSerializer
import java.time.YearMonth

/**
 * Serializes a [JournalExportSnapshot] to pretty-printed UTF-8 JSON with intuitive field names.
 */
class JsonJournalExportSerializer : JournalExportSerializer {
    @OptIn(ExperimentalSerializationApi::class)
    private val json =
        Json {
            prettyPrint = true
            prettyPrintIndent = "  "
            encodeDefaults = true
            explicitNulls = true
        }

    override fun encodeJson(snapshot: JournalExportSnapshot): String {
        val document =
            JournalExportDocumentDto(
                schemaVersion = SCHEMA_VERSION,
                exportedAt = snapshot.exportedAt.toString(),
                account = snapshot.account.toExportDto(),
                journalMeta = snapshot.journalMeta?.toExportDto(),
                archivedMonths = snapshot.archivedMonths.map(YearMonth::toString),
                tasks = snapshot.tasks.map(Task::toExportDto),
            )
        return json.encodeToString(document) + "\n"
    }

    private companion object {
        const val SCHEMA_VERSION = 1
    }
}

@Serializable
private data class JournalExportDocumentDto(
    val schemaVersion: Int,
    val exportedAt: String,
    val account: JournalExportAccountDto,
    val journalMeta: JournalExportMetaDto?,
    val archivedMonths: List<String>,
    val tasks: List<JournalExportTaskDto>,
)

@Serializable
private data class JournalExportAccountDto(
    val uid: String,
    val email: String?,
    val displayName: String?,
)

@Serializable
private data class JournalExportMetaDto(
    val activeYearMonth: String,
    val lastDailyReflectionDate: String?,
)

@Serializable
private data class JournalExportTaskDto(
    val id: String,
    val title: String,
    val status: String,
    val loggedDate: String,
    val activeMonth: String,
    val targetDate: String?,
    val carryoverCount: Int,
    val originTaskId: String?,
    val createdAt: String,
    val resolvedAt: String?,
    val sortOrder: Int,
)

private fun UserAccount.toExportDto(): JournalExportAccountDto =
    JournalExportAccountDto(
        uid = uid,
        email = email,
        displayName = displayName,
    )

private fun JournalMeta.toExportDto(): JournalExportMetaDto =
    JournalExportMetaDto(
        activeYearMonth = activeYearMonth.toString(),
        lastDailyReflectionDate = lastDailyReflectionDate?.toString(),
    )

private fun Task.toExportDto(): JournalExportTaskDto =
    JournalExportTaskDto(
        id = id,
        title = title,
        status = status.name,
        loggedDate = loggedDate.toString(),
        activeMonth = activeMonth.toString(),
        targetDate = targetDate?.toString(),
        carryoverCount = carryoverCount,
        originTaskId = originTaskId,
        createdAt = createdAt.toString(),
        resolvedAt = resolvedAt?.toString(),
        sortOrder = sortOrder,
    )

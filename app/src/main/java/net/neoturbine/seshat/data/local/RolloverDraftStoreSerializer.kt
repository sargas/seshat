package net.neoturbine.seshat.data.local

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.RolloverDraftEntry
import net.neoturbine.seshat.domain.model.Task
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

@Serializable
data class RolloverDraftEntryDto(
    val choice: String,
    val editedTitle: String? = null,
    val editedTargetDate: String? = null,
)

@Serializable
data class RolloverDraftStoreDto(
    val draftsByUser: Map<String, Map<String, RolloverDraftEntryDto>> = emptyMap(),
)

/**
 * Typed JSON [Serializer] for Jetpack [androidx.datastore.core.DataStore] storing per-user
 * uncommitted Monthly Reflection drafts.
 */
object RolloverDraftStoreSerializer : Serializer<RolloverDraftStoreDto> {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

    override val defaultValue: RolloverDraftStoreDto = RolloverDraftStoreDto()

    override suspend fun readFrom(input: InputStream): RolloverDraftStoreDto {
        val raw = input.readBytes().decodeToString()
        if (raw.isBlank()) return defaultValue
        return try {
            json.decodeFromString(RolloverDraftStoreDto.serializer(), raw)
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to read rollover draft store.", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Invalid rollover draft store payload.", e)
        }
    }

    override suspend fun writeTo(
        t: RolloverDraftStoreDto,
        output: OutputStream,
    ) {
        output.write(json.encodeToString(RolloverDraftStoreDto.serializer(), t).encodeToByteArray())
    }
}

internal fun RolloverDraftEntryDto.toDomainOrNull(): RolloverDraftEntry? {
    val parsedChoice = runCatching { RolloverDraftChoice.valueOf(choice) }.getOrNull() ?: return null
    return if (parsedChoice == RolloverDraftChoice.EDIT_AND_CARRY) {
        val parsedDate =
            editedTargetDate
                ?.takeIf { it.isNotBlank() }
                ?.let { rawDate -> runCatching { LocalDate.parse(rawDate) }.getOrNull() }
        RolloverDraftEntry(
            choice = parsedChoice,
            editedTitle = editedTitle?.take(Task.MAX_TITLE_LENGTH),
            editedTargetDate = parsedDate,
        )
    } else {
        RolloverDraftEntry(choice = parsedChoice)
    }
}

internal fun RolloverDraftEntry.toDto(): RolloverDraftEntryDto =
    if (choice == RolloverDraftChoice.EDIT_AND_CARRY) {
        RolloverDraftEntryDto(
            choice = choice.name,
            editedTitle = editedTitle?.take(Task.MAX_TITLE_LENGTH),
            editedTargetDate = editedTargetDate?.toString(),
        )
    } else {
        RolloverDraftEntryDto(choice = choice.name)
    }

internal fun Map<String, RolloverDraftEntryDto>.toDomainDraft(): RolloverDraft {
    val entries =
        buildMap {
            for ((taskId, dto) in this@toDomainDraft) {
                if (taskId.isNotBlank()) {
                    dto.toDomainOrNull()?.let { mapped -> put(taskId, mapped) }
                }
            }
        }
    return if (entries.isEmpty()) RolloverDraft.EMPTY else RolloverDraft(entries = entries)
}

internal fun RolloverDraft.toDtoMap(): Map<String, RolloverDraftEntryDto> =
    entries
        .filterKeys { it.isNotBlank() }
        .mapValues { (_, entry) -> entry.toDto() }

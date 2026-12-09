package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.RolloverDraftChoice
import net.neoturbine.seshat.domain.model.RolloverDraftEntry
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import java.time.LocalDate

/**
 * Local per-user [RolloverDraftRepository] backed by the shared local drafts Preferences
 * [DataStore].
 *
 * Excluded from Android Auto Backup and device-to-device transfers by `data_extraction_rules.xml`,
 * keeping uncommitted triage choices isolated by signed-in user ID and separate from
 * cold-start appearance preferences.
 */
class DataStoreRolloverDraftRepository(
    private val dataStore: DataStore<Preferences>,
    private val userId: String,
) : RolloverDraftRepository {
    init {
        require(userId.isNotBlank()) { "User ID must not be blank for rollover drafts." }
    }

    constructor(
        context: Context,
        userId: String,
    ) : this(
        dataStore = context.applicationContext.seshatDraftsDataStore,
        userId = userId,
    )

    private val draftKey = stringPreferencesKey("rollover_$userId")

    override fun observeDraft(): Flow<RolloverDraft> =
        dataStore.data
            .catchIoAsEmpty()
            .map { preferences -> decodeDraft(preferences[draftKey]) }
            .distinctUntilChanged()

    override suspend fun getDraft(): RolloverDraft = observeDraft().first()

    override suspend fun saveDraft(draft: RolloverDraft) {
        val dtoEntries = draft.toDtoMap()
        dataStore.edit { preferences ->
            if (dtoEntries.isEmpty()) {
                preferences.remove(draftKey)
            } else {
                preferences[draftKey] = draftJson.encodeToString(dtoEntries)
            }
        }
    }

    override suspend fun clearDraft() {
        dataStore.edit { preferences ->
            preferences.remove(draftKey)
        }
    }
}

@Serializable
private data class RolloverDraftEntryDto(
    val choice: String,
    val editedTitle: String? = null,
    val editedTargetDate: String? = null,
)

private fun decodeDraft(rawJson: String?): RolloverDraft {
    if (rawJson.isNullOrBlank()) return RolloverDraft.EMPTY
    val dtoMap =
        try {
            draftJson.decodeFromString<Map<String, RolloverDraftEntryDto>>(rawJson)
        } catch (_: SerializationException) {
            return RolloverDraft.EMPTY
        } catch (_: IllegalArgumentException) {
            return RolloverDraft.EMPTY
        }
    return dtoMap.toDomainDraft()
}

private val draftJson =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

private fun RolloverDraftEntryDto.toDomainOrNull(): RolloverDraftEntry? {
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

private fun RolloverDraftEntry.toDto(): RolloverDraftEntryDto =
    if (choice == RolloverDraftChoice.EDIT_AND_CARRY) {
        RolloverDraftEntryDto(
            choice = choice.name,
            editedTitle = editedTitle?.take(Task.MAX_TITLE_LENGTH),
            editedTargetDate = editedTargetDate?.toString(),
        )
    } else {
        RolloverDraftEntryDto(choice = choice.name)
    }

private fun Map<String, RolloverDraftEntryDto>.toDomainDraft(): RolloverDraft {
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

private fun RolloverDraft.toDtoMap(): Map<String, RolloverDraftEntryDto> =
    entries
        .filterKeys { it.isNotBlank() }
        .mapValues { (_, entry) -> entry.toDto() }

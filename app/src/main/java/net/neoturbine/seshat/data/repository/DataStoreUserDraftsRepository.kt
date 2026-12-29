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
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import java.time.LocalDate

/**
 * Local per-user [UserDraftsRepository] backed by the shared local drafts Preferences
 * [DataStore].
 *
 * Excluded from Android Auto Backup and device-to-device transfers by `data_extraction_rules.xml`,
 * keeping unfinished Quick Capture text and uncommitted Monthly Reflection choices isolated by
 * signed-in user ID and separate from cold-start appearance preferences.
 */
class DataStoreUserDraftsRepository(
    private val dataStore: DataStore<Preferences>,
    private val userId: String,
) : UserDraftsRepository {
    init {
        require(userId.isNotBlank()) { "User ID must not be blank for user drafts." }
    }

    constructor(
        context: Context,
        userId: String,
    ) : this(
        dataStore = context.applicationContext.seshatDraftsDataStore,
        userId = userId,
    )

    private val quickCaptureKey = stringPreferencesKey("quick_capture_$userId")
    private val rolloverKey = stringPreferencesKey("rollover_$userId")

    override suspend fun getQuickCaptureDraft(): String =
        dataStore.safeData
            .map { preferences ->
                preferences[quickCaptureKey]
                    ?.take(Task.MAX_TITLE_LENGTH)
                    ?.takeUnless { it.isBlank() }
                    .orEmpty()
            }.first()

    override suspend fun saveQuickCaptureDraft(text: String) {
        val sanitized = text.take(Task.MAX_TITLE_LENGTH)
        dataStore.edit { preferences ->
            if (sanitized.isBlank()) {
                preferences.remove(quickCaptureKey)
            } else if (preferences[quickCaptureKey] != sanitized) {
                preferences[quickCaptureKey] = sanitized
            }
        }
    }

    override suspend fun clearQuickCaptureDraft() {
        dataStore.edit { preferences ->
            preferences.remove(quickCaptureKey)
        }
    }

    override fun observeRolloverDraft(): Flow<RolloverDraft> =
        dataStore.safeData
            .map { preferences -> decodeDraft(preferences[rolloverKey]) }
            .distinctUntilChanged()

    override suspend fun getRolloverDraft(): RolloverDraft = observeRolloverDraft().first()

    override suspend fun saveRolloverDraft(draft: RolloverDraft) {
        val dtoEntries = draft.toDtoMap()
        dataStore.edit { preferences ->
            if (dtoEntries.isEmpty()) {
                preferences.remove(rolloverKey)
            } else {
                preferences[rolloverKey] = draftJson.encodeToString(dtoEntries)
            }
        }
    }

    override suspend fun clearRolloverDraft() {
        dataStore.edit { preferences ->
            preferences.remove(rolloverKey)
        }
    }

    override suspend fun clearAllDrafts() {
        dataStore.edit { preferences ->
            preferences.remove(quickCaptureKey)
            preferences.remove(rolloverKey)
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

private const val CHOICE_CARRY_OVER = "CARRY_OVER"
private const val CHOICE_EDIT_AND_CARRY = "EDIT_AND_CARRY"
private const val CHOICE_MARK_DONE = "MARK_DONE"
private const val CHOICE_CROSS_OUT = "CROSS_OUT"

private fun RolloverDraftEntryDto.toDomainOrNull(): RolloverDecision? =
    when (choice) {
        CHOICE_CARRY_OVER -> {
            RolloverDecision.CarryOver
        }

        CHOICE_MARK_DONE -> {
            RolloverDecision.MarkDone
        }

        CHOICE_CROSS_OUT -> {
            RolloverDecision.CrossOut
        }

        CHOICE_EDIT_AND_CARRY -> {
            val title = editedTitle ?: return null
            val parsedDate =
                editedTargetDate
                    ?.takeIf { it.isNotBlank() }
                    ?.let { rawDate -> runCatching { LocalDate.parse(rawDate) }.getOrNull() }
            RolloverDecision.EditAndCarryOver(
                newTitle = title.take(Task.MAX_TITLE_LENGTH),
                targetDate = parsedDate,
            )
        }

        else -> {
            null
        }
    }

private fun RolloverDecision.toDto(): RolloverDraftEntryDto =
    when (this) {
        RolloverDecision.CarryOver -> {
            RolloverDraftEntryDto(choice = CHOICE_CARRY_OVER)
        }

        RolloverDecision.MarkDone -> {
            RolloverDraftEntryDto(choice = CHOICE_MARK_DONE)
        }

        RolloverDecision.CrossOut -> {
            RolloverDraftEntryDto(choice = CHOICE_CROSS_OUT)
        }

        is RolloverDecision.EditAndCarryOver -> {
            RolloverDraftEntryDto(
                choice = CHOICE_EDIT_AND_CARRY,
                editedTitle = newTitle.take(Task.MAX_TITLE_LENGTH),
                editedTargetDate = targetDate?.toString(),
            )
        }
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

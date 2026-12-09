package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository

internal val Context.seshatDraftsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "seshat_drafts",
    // Unfinished drafts are ephemeral local scratchpad state; recover cleanly if corrupted.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * Local per-user [QuickCaptureDraftRepository] backed by the shared local drafts Preferences
 * [DataStore].
 *
 * Excluded from Android Auto Backup and device-to-device transfers by `data_extraction_rules.xml`,
 * keeping unfinished Quick Capture text isolated by signed-in user ID and separate from
 * cold-start appearance preferences.
 */
class DataStoreQuickCaptureDraftRepository(
    private val dataStore: DataStore<Preferences>,
    private val userId: String,
) : QuickCaptureDraftRepository {
    init {
        require(userId.isNotBlank()) { "User ID must not be blank for quick capture drafts." }
    }

    constructor(
        context: Context,
        userId: String,
    ) : this(
        dataStore = context.applicationContext.seshatDraftsDataStore,
        userId = userId,
    )

    private val draftKey = stringPreferencesKey("quick_capture_$userId")

    override suspend fun getDraft(): String =
        dataStore.data
            .catchIoAsEmpty()
            .map { preferences ->
                preferences[draftKey]
                    ?.take(Task.MAX_TITLE_LENGTH)
                    ?.takeUnless { it.isBlank() }
                    .orEmpty()
            }.first()

    override suspend fun saveDraft(text: String) {
        val sanitized = text.take(Task.MAX_TITLE_LENGTH)
        dataStore.edit { preferences ->
            if (sanitized.isBlank()) {
                preferences.remove(draftKey)
            } else if (preferences[draftKey] != sanitized) {
                preferences[draftKey] = sanitized
            }
        }
    }

    override suspend fun clearDraft() {
        dataStore.edit { preferences ->
            preferences.remove(draftKey)
        }
    }
}

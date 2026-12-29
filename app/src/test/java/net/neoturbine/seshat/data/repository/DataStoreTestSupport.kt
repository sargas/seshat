package net.neoturbine.seshat.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import org.junit.rules.TemporaryFolder
import java.io.File

internal fun TestScope.testPreferencesDataStore(
    tempFolder: TemporaryFolder,
    name: String,
): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        scope = backgroundScope,
        produceFile = { File(tempFolder.newFolder(), "$name.preferences_pb") },
    )

internal fun failingPreferencesDataStore(
    readError: Throwable? = null,
    writeError: Throwable? = null,
): DataStore<Preferences> =
    object : DataStore<Preferences> {
        override val data: Flow<Preferences> =
            if (readError != null) {
                flow { throw readError }
            } else {
                flowOf(emptyPreferences())
            }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (writeError != null) {
                throw writeError
            }
            return transform(emptyPreferences())
        }
    }

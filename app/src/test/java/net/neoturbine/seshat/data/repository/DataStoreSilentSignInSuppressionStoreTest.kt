package net.neoturbine.seshat.data.repository

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class DataStoreSilentSignInSuppressionStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `defaults to unsuppressed and round-trips suppression state`() =
        runTest {
            val store = DataStoreSilentSignInSuppressionStore(testPreferencesDataStore(tempFolder, "auth_state"))

            assertFalse(store.isSilentSignInSuppressed())
            store.setSilentSignInSuppressed(true)
            assertTrue(store.isSilentSignInSuppressed())
            store.setSilentSignInSuppressed(false)
            assertFalse(store.isSilentSignInSuppressed())
        }

    @Test
    fun `recovers from IOException on read stream by returning false`() =
        runTest {
            val store =
                DataStoreSilentSignInSuppressionStore(
                    failingPreferencesDataStore(readError = IOException("disk error")),
                )

            assertFalse(store.isSilentSignInSuppressed())
        }
}

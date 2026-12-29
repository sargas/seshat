package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.remote.CrashDiagnosticsCollectionHook
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DataStoreCorruptionRecoveryRobolectricTest {
    @Test
    fun `DataStorePreferencesRepository recovers cleanly from corrupted seshat_preferences file`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            writeCorruptDataStore(context, "seshat_preferences")

            val prefsRepo = DataStorePreferencesRepository(context)
            assertEquals(
                DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false),
                prefsRepo.observeDisplayPreferences().first(),
            )
        }

    @Test
    fun `DataStoreSilentSignInSuppressionStore recovers cleanly from corrupted seshat_auth_state file`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            writeCorruptDataStore(context, "seshat_auth_state")

            val authStore = DataStoreSilentSignInSuppressionStore(context)
            assertFalse(authStore.isSilentSignInSuppressed())
        }

    @Test
    fun `DataStoreUserDraftsRepository recovers cleanly from corrupted seshat_drafts file`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            writeCorruptDataStore(context, "seshat_drafts")

            val draftsRepo = DataStoreUserDraftsRepository(context = context, userId = "alice_uid_123")
            assertEquals("", draftsRepo.getQuickCaptureDraft())
            assertEquals(RolloverDraft.EMPTY, draftsRepo.getRolloverDraft())
        }

    @Test
    fun `DataStoreDiagnosticsConsentRepository fails closed on corrupted seshat_diagnostics_consent file`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            writeCorruptDataStore(context, "seshat_diagnostics_consent")

            val hook = RecordingCollectionHook()
            val consentRepo =
                DataStoreDiagnosticsConsentRepository(
                    context = context,
                    collectionHook = hook,
                )

            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.UNDECIDED,
                    hasCompletedOnboarding = false,
                ),
                consentRepo.observeConsentState().first(),
            )

            consentRepo.syncPersistedConsent()
            assertEquals(listOf(false), hook.persistedApplies)
            assertTrue(hook.userChanges.isEmpty())
        }

    private fun writeCorruptDataStore(
        context: Context,
        name: String,
    ) {
        val corruptFile = File(context.filesDir, "datastore/$name.preferences_pb")
        corruptFile.parentFile?.mkdirs()
        corruptFile.writeBytes(CORRUPT_PROTO_BYTES)
    }

    private class RecordingCollectionHook : CrashDiagnosticsCollectionHook {
        val persistedApplies = mutableListOf<Boolean>()
        val userChanges = mutableListOf<Boolean>()

        override fun applyPersistedConsent(enabled: Boolean) {
            persistedApplies += enabled
        }

        override fun onUserConsentChanged(enabled: Boolean) {
            userChanges += enabled
        }
    }

    private companion object {
        val CORRUPT_PROTO_BYTES = byteArrayOf(0x01, 0x02, 0x03, 0x7F, -0x01, 0x55)
    }
}

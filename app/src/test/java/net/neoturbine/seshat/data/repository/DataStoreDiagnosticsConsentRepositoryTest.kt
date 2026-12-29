package net.neoturbine.seshat.data.repository

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.remote.CrashDiagnosticsCollectionHook
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class DataStoreDiagnosticsConsentRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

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

    @Test
    fun `defaults to undecided opted-out and persists consent and markOnboardingCompleted with hook`() =
        runTest {
            val hook = RecordingCollectionHook()
            val repo =
                DataStoreDiagnosticsConsentRepository(
                    dataStore = testPreferencesDataStore(tempFolder, "diagnostics_consent"),
                    collectionHook = hook,
                )

            val initial = repo.observeConsentState().first()
            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.UNDECIDED,
                    hasCompletedOnboarding = false,
                ),
                initial,
            )
            assertFalse(initial.isEnabled)
            assertTrue(hook.userChanges.isEmpty())
            assertTrue(hook.persistedApplies.isEmpty())

            // Marking onboarding complete must preserve UNDECIDED (opted-out) decision and skip hook
            repo.markOnboardingCompleted()
            val afterOnboarding = repo.observeConsentState().first()
            assertEquals(CrashDiagnosticsDecision.UNDECIDED, afterOnboarding.decision)
            assertFalse(afterOnboarding.isEnabled)
            assertTrue(afterOnboarding.hasCompletedOnboarding)
            assertTrue(hook.userChanges.isEmpty())
            assertTrue(hook.persistedApplies.isEmpty())

            // Explicit opt-in
            repo.setCrashDiagnosticsOptIn(true)
            val optedIn = repo.observeConsentState().first()
            assertEquals(CrashDiagnosticsDecision.OPTED_IN, optedIn.decision)
            assertTrue(optedIn.isEnabled)
            assertTrue(optedIn.hasCompletedOnboarding)
            assertEquals(listOf(true), hook.userChanges)

            // Explicit opt-out
            repo.setCrashDiagnosticsOptIn(false)
            val optedOut = repo.observeConsentState().first()
            assertEquals(CrashDiagnosticsDecision.OPTED_OUT, optedOut.decision)
            assertFalse(optedOut.isEnabled)
            assertTrue(optedOut.hasCompletedOnboarding)
            assertEquals(listOf(true, false), hook.userChanges)
            assertTrue(hook.persistedApplies.isEmpty())
        }

    @Test
    fun `completeOnboarding atomically persists decision and onboarding flag and notifies collection hook`() =
        runTest {
            val hook = RecordingCollectionHook()
            val repo =
                DataStoreDiagnosticsConsentRepository(
                    dataStore = testPreferencesDataStore(tempFolder, "complete_onboarding"),
                    collectionHook = hook,
                )

            repo.completeOnboarding(crashDiagnosticsOptIn = true)
            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.OPTED_IN,
                    hasCompletedOnboarding = true,
                ),
                repo.observeConsentState().first(),
            )
            assertEquals(listOf(true), hook.userChanges)
            assertTrue(hook.persistedApplies.isEmpty())

            val optOutHook = RecordingCollectionHook()
            val optOutRepo =
                DataStoreDiagnosticsConsentRepository(
                    dataStore = testPreferencesDataStore(tempFolder, "complete_onboarding_opt_out"),
                    collectionHook = optOutHook,
                )
            assertFalse(optOutRepo.observeConsentState().first().hasCompletedOnboarding)

            optOutRepo.completeOnboarding(crashDiagnosticsOptIn = false)
            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.OPTED_OUT,
                    hasCompletedOnboarding = true,
                ),
                optOutRepo.observeConsentState().first(),
            )
            assertEquals(listOf(false), optOutHook.userChanges)
            assertTrue(optOutHook.persistedApplies.isEmpty())
        }

    @Test
    fun `syncPersistedConsent calls applyPersistedConsent before explicit update and skips afterwards`() =
        runTest {
            val hook = RecordingCollectionHook()
            val repo =
                DataStoreDiagnosticsConsentRepository(
                    dataStore = testPreferencesDataStore(tempFolder, "sync_consent"),
                    collectionHook = hook,
                )

            repo.syncPersistedConsent()
            assertEquals(listOf(false), hook.persistedApplies)
            assertTrue(hook.userChanges.isEmpty())

            repo.setCrashDiagnosticsOptIn(true)
            assertEquals(listOf(true), hook.userChanges)

            repo.syncPersistedConsent()
            assertEquals(listOf(false), hook.persistedApplies)
            assertEquals(listOf(true), hook.userChanges)
        }

    @Test
    fun `syncPersistedConsent is a no-op after completeOnboarding succeeds`() =
        runTest {
            val hook = RecordingCollectionHook()
            val repo =
                DataStoreDiagnosticsConsentRepository(
                    dataStore = testPreferencesDataStore(tempFolder, "sync_after_onboarding"),
                    collectionHook = hook,
                )

            repo.completeOnboarding(crashDiagnosticsOptIn = true)
            repo.syncPersistedConsent()

            assertEquals(listOf(true), hook.userChanges)
            assertTrue(hook.persistedApplies.isEmpty())
        }

    @Test
    fun `syncPersistedConsent still runs after setCrashDiagnosticsOptIn fails with IOException`() {
        val hook = RecordingCollectionHook()
        val repo =
            DataStoreDiagnosticsConsentRepository(
                dataStore = failingPreferencesDataStore(writeError = IOException("disk full")),
                collectionHook = hook,
            )

        assertThrows(IOException::class.java) {
            runTest {
                repo.setCrashDiagnosticsOptIn(true)
            }
        }
        assertTrue(hook.userChanges.isEmpty())

        runTest {
            repo.syncPersistedConsent()
        }
        assertEquals(listOf(false), hook.persistedApplies)
        assertTrue(hook.userChanges.isEmpty())
    }

    @Test
    fun `write IOException propagates loudly without mutating collection hook`() {
        val hook = RecordingCollectionHook()
        val repo =
            DataStoreDiagnosticsConsentRepository(
                dataStore = failingPreferencesDataStore(writeError = IOException("disk full")),
                collectionHook = hook,
            )

        assertThrows(IOException::class.java) {
            runTest {
                repo.setCrashDiagnosticsOptIn(true)
            }
        }
        assertThrows(IOException::class.java) {
            runTest {
                repo.completeOnboarding(crashDiagnosticsOptIn = true)
            }
        }
        assertTrue(hook.userChanges.isEmpty())
        assertTrue(hook.persistedApplies.isEmpty())
    }

    @Test
    fun `falls back to undecided opted-out on unrecognized decision value or read IOException`() =
        runTest {
            val dataStore = testPreferencesDataStore(tempFolder, "unknown_decision")
            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("crash_diagnostics_decision")] = "LEGACY_VALUE"
                preferences[booleanPreferencesKey("onboarding_completed")] = true
            }

            val repo = DataStoreDiagnosticsConsentRepository(dataStore)
            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.UNDECIDED,
                    hasCompletedOnboarding = true,
                ),
                repo.observeConsentState().first(),
            )

            val failingRepo =
                DataStoreDiagnosticsConsentRepository(
                    failingPreferencesDataStore(readError = IOException("disk error")),
                )
            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.UNDECIDED,
                    hasCompletedOnboarding = false,
                ),
                failingRepo.observeConsentState().first(),
            )
        }
}

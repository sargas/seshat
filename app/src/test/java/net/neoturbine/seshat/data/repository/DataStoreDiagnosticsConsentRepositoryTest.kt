package net.neoturbine.seshat.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DataStoreDiagnosticsConsentRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `defaults to undecided opted-out and persists opt-in opt-out and onboarding independently`() =
        runTest {
            val dataStore =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder(), "diagnostics_consent.preferences_pb") },
                )
            val repo = DataStoreDiagnosticsConsentRepository(dataStore)

            val initial = repo.observeConsentState().first()
            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.UNDECIDED,
                    hasCompletedOnboarding = false,
                ),
                initial,
            )
            assertFalse(initial.isEnabled)

            // Marking onboarding complete must preserve UNDECIDED (opted-out) decision
            repo.markOnboardingCompleted()
            val afterOnboarding = repo.observeConsentState().first()
            assertEquals(CrashDiagnosticsDecision.UNDECIDED, afterOnboarding.decision)
            assertFalse(afterOnboarding.isEnabled)
            assertTrue(afterOnboarding.hasCompletedOnboarding)

            // Explicit opt-in
            repo.setCrashDiagnosticsOptIn(true)
            val optedIn = repo.observeConsentState().first()
            assertEquals(CrashDiagnosticsDecision.OPTED_IN, optedIn.decision)
            assertTrue(optedIn.isEnabled)
            assertTrue(optedIn.hasCompletedOnboarding)

            // Explicit opt-out
            repo.setCrashDiagnosticsOptIn(false)
            val optedOut = repo.observeConsentState().first()
            assertEquals(CrashDiagnosticsDecision.OPTED_OUT, optedOut.decision)
            assertFalse(optedOut.isEnabled)
            assertTrue(optedOut.hasCompletedOnboarding)
        }

    @Test
    fun `consent state persists across DataStore recreation`() =
        runTest {
            val file = File(tempFolder.newFolder(), "consent_restart.preferences_pb")
            val firstJob = SupervisorJob()
            val firstScope = CoroutineScope(firstJob + Dispatchers.IO)
            val firstStore =
                PreferenceDataStoreFactory.create(
                    scope = firstScope,
                    produceFile = { file },
                )
            val firstRepo = DataStoreDiagnosticsConsentRepository(firstStore)
            firstRepo.setCrashDiagnosticsOptIn(true)
            firstRepo.markOnboardingCompleted()
            firstJob.cancelAndJoin()

            val restartedJob = SupervisorJob()
            val restartedScope = CoroutineScope(restartedJob + Dispatchers.IO)
            try {
                val restartedStore =
                    PreferenceDataStoreFactory.create(
                        scope = restartedScope,
                        produceFile = { file },
                    )
                val restartedRepo = DataStoreDiagnosticsConsentRepository(restartedStore)
                assertEquals(
                    DiagnosticsConsentState(
                        decision = CrashDiagnosticsDecision.OPTED_IN,
                        hasCompletedOnboarding = true,
                    ),
                    restartedRepo.observeConsentState().first(),
                )
            } finally {
                restartedJob.cancelAndJoin()
            }
        }

    @Test
    fun `falls back to undecided opted-out on unrecognized decision value or IOException`() =
        runTest {
            val dataStore =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder(), "unknown_decision.preferences_pb") },
                )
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
                DataStoreDiagnosticsConsentRepository(failingPreferencesDataStore(IOException("disk error")))
            assertEquals(
                DiagnosticsConsentState(
                    decision = CrashDiagnosticsDecision.UNDECIDED,
                    hasCompletedOnboarding = false,
                ),
                failingRepo.observeConsentState().first(),
            )
        }
}

package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.testutil.FakeDiagnosticsConsentRepository
import net.neoturbine.seshat.testutil.RecordingCrashDiagnosticsCollectionController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdateCrashDiagnosticsConsentUseCaseTest {
    @Test
    fun `persists opt-in and opt-out choices and forwards changes to collection controller`() =
        runTest {
            val repository = FakeDiagnosticsConsentRepository()
            val controller = RecordingCrashDiagnosticsCollectionController()
            val useCase = UpdateCrashDiagnosticsConsentUseCase(repository, controller)

            useCase(true)
            assertEquals(CrashDiagnosticsDecision.OPTED_IN, repository.consentState.value.decision)
            assertTrue(repository.consentState.value.isEnabled)
            assertEquals(listOf(true), controller.userChanges)

            useCase(false)
            assertEquals(CrashDiagnosticsDecision.OPTED_OUT, repository.consentState.value.decision)
            assertFalse(repository.consentState.value.isEnabled)
            assertEquals(listOf(true, false), controller.userChanges)
        }

    @Test
    fun `propagates repository write error without mutating collection controller`() {
        val repository = FakeDiagnosticsConsentRepository().apply { failWrites = true }
        val controller = RecordingCrashDiagnosticsCollectionController()
        val useCase = UpdateCrashDiagnosticsConsentUseCase(repository, controller)

        assertThrows(IOException::class.java) {
            runTest {
                useCase(true)
            }
        }
        assertTrue(controller.userChanges.isEmpty())
    }
}

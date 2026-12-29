package net.neoturbine.seshat.app

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.remote.LogcatDiagnosticReporter
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.presentation.licenses.OpenSourceLicensesViewModel
import net.neoturbine.seshat.testutil.FakeDiagnosticsConsentRepository
import net.neoturbine.seshat.testutil.FakeOpenSourceLicensesRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.createTestSeshatContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.YearMonth

class SeshatContainerTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class SpyViewModel : ViewModel() {
        var cleared: Boolean = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private fun mockContext(): Context =
        mock(Context::class.java).also { ctx ->
            `when`(ctx.applicationContext).thenReturn(ctx)
        }

    private fun createSpyViewModel(owner: ViewModelStoreOwner): SpyViewModel =
        ViewModelProvider(owner, viewModelFactory { initializer { SpyViewModel() } })[SpyViewModel::class.java]

    @Test
    fun `container reuses same user session and clears stores on switch and sign out`() {
        val container = SeshatContainer(mockContext())
        val aliceSession = container.activeSession("alice_uid_123")
        val aliceViewModel = createSpyViewModel(aliceSession)

        assertSame(aliceSession, container.activeSession("alice_uid_123"))
        assertFalse(aliceViewModel.cleared)

        val bobSession = container.activeSession("bob_uid_456")
        val bobViewModel = createSpyViewModel(bobSession)
        assertTrue(aliceViewModel.cleared)
        assertFalse(bobViewModel.cleared)
        assertNotSame(aliceSession, bobSession)

        container.clearActiveSession()
        assertTrue(bobViewModel.cleared)
        val reloggedAlice = container.activeSession("alice_uid_123")
        assertNotSame(aliceSession, reloggedAlice)
        assertEquals("alice_uid_123", reloggedAlice.userId)
    }

    @Test
    fun `taskRepositoryForUser and sign-out cleanup work without creating an active session`() =
        runTest {
            val aliceRepo = FakeTaskRepository(YearMonth.of(2026, 11))
            var firestoreCleared = false
            val container =
                createTestSeshatContainer(
                    context = mockContext(),
                    taskRepositoryFactory = { aliceRepo },
                    onClearFirestorePersistence = { firestoreCleared = true },
                )

            assertSame(aliceRepo, container.taskRepositoryForUser("alice_uid_123"))
            assertNull(container.activeSessionUserId)

            val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
            container.authSessionCoordinator.handleAccountChanged(alice)
            container.authSessionCoordinator.handleAccountChanged(null)

            assertTrue(firestoreCleared)
            assertNull(container.activeSessionUserId)
        }

    @Test
    fun `container uses LogcatDiagnosticReporter in debug builds without eager Firebase initialization`() {
        val container = SeshatContainer(mockContext())
        assertTrue(container.diagnosticReporter is LogcatDiagnosticReporter)
    }

    @Test
    fun `session viewModelFactory builds OpenSourceLicensesViewModel with overridden repository`() {
        val fakeLicenses = FakeOpenSourceLicensesRepository()
        val container =
            createTestSeshatContainer(
                context = mockContext(),
                openSourceLicensesRepository = fakeLicenses,
            )
        val session = container.activeSession("alice_uid_123")
        val viewModel =
            ViewModelProvider(session, session.scope.viewModelFactory)[OpenSourceLicensesViewModel::class.java]

        assertSame(fakeLicenses, container.openSourceLicensesRepository)
        assertTrue(
            viewModel.uiState.value.isLoading ||
                viewModel.uiState.value.libraries
                    .isNotEmpty(),
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `syncCrashDiagnosticsConsentOnStartup delegates to consent repository`() =
        runTest(mainDispatcherRule.testDispatcher) {
            listOf(
                CrashDiagnosticsDecision.UNDECIDED to false,
                CrashDiagnosticsDecision.OPTED_IN to true,
            ).forEach { (decision, expectedEnabled) ->
                val consentRepo =
                    FakeDiagnosticsConsentRepository(
                        DiagnosticsConsentState(decision = decision),
                    )
                val container =
                    createTestSeshatContainer(
                        context = mockContext(),
                        ioDispatcher = mainDispatcherRule.testDispatcher,
                        diagnosticsConsentRepository = consentRepo,
                    )

                container.syncCrashDiagnosticsConsentOnStartup()
                advanceUntilIdle()

                assertEquals(decision.name, listOf(expectedEnabled), consentRepo.syncedConsentValues)
            }
        }
}

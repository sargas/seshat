package net.neoturbine.seshat.app

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.remote.LogcatDiagnosticReporter
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.presentation.licenses.OpenSourceLicensesViewModel
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeDiagnosticsConsentRepository
import net.neoturbine.seshat.testutil.FakeOpenSourceLicensesRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.FakeUserDraftsRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.widget.ReflectionWidgetSurface
import net.neoturbine.seshat.widget.ReflectionWidgetWorkScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun `session retains account deletion state across reuse and clears coordinator state on clear`() {
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val deleteGate = CompletableDeferred<AccountDeletionOutcome>()
        val container =
            SeshatContainer(
                context = mockContext(),
                overrides =
                    SeshatContainerOverrides(
                        authSessionRepository = FakeAuthSessionRepository(alice),
                        connectivityRepository = FakeConnectivityRepository(),
                        taskRepositoryFactory = { FakeTaskRepository(YearMonth.of(2026, 11)) },
                        authController =
                            object : GoogleCredentialAuthController() {
                                override suspend fun deleteAccount(
                                    activity: Activity,
                                    taskRepository: TaskRepository,
                                    isOffline: () -> Boolean,
                                    onAccountDeleted: () -> Unit,
                                ): AccountDeletionOutcome = deleteGate.await()
                            },
                    ),
            )
        val session = container.activeSession("alice_uid_123")
        val coordinator = container.authSessionCoordinator

        coordinator.deleteAccount(activity = mock(Activity::class.java), userId = session.userId)
        assertTrue(coordinator.accountDeletionState.value.isDeleting)

        assertSame(session, container.activeSession("alice_uid_123"))
        assertTrue(coordinator.accountDeletionState.value.isDeleting)

        coordinator.markAccountDeleted()
        assertTrue(coordinator.accountDeletedConfirmation.value)

        container.clearActiveSession()
        assertFalse(coordinator.accountDeletionState.value.isDeleting)
        assertTrue(coordinator.accountDeletedConfirmation.value)

        coordinator.dismissAccountDeletedConfirmation()
        assertFalse(coordinator.accountDeletedConfirmation.value)
        deleteGate.complete(AccountDeletionOutcome.CANCELLED)
    }

    @Test
    fun `taskRepositoryForUser and cleanup work without creating an active session`() =
        runTest {
            val aliceRepo = FakeTaskRepository(YearMonth.of(2026, 11))
            var firestoreCleared = false
            val container =
                SeshatContainer(
                    context = mockContext(),
                    overrides =
                        SeshatContainerOverrides(
                            authSessionRepository = FakeAuthSessionRepository(),
                            taskRepositoryFactory = { aliceRepo },
                            userDraftsRepositoryFactory = { FakeUserDraftsRepository() },
                            widgetSurface = mock(ReflectionWidgetSurface::class.java),
                            widgetWorkScheduler = mock(ReflectionWidgetWorkScheduler::class.java),
                            firestoreManager =
                                object : FirestoreInstanceManager({ error("Unexpected Firestore creation") }) {
                                    override suspend fun clearPersistence() {
                                        firestoreCleared = true
                                    }
                                },
                        ),
                )

            assertSame(aliceRepo, container.taskRepositoryForUser("alice_uid_123"))
            assertNull(container.activeSessionUserId)

            val cleanup = container.createAuthSessionCleanup()
            cleanup.onAccountChanged("alice_uid_123")
            cleanup.onAccountChanged(null)

            assertTrue(firestoreCleared)
            assertNull(container.activeSessionUserId)
        }

    @Test
    fun `reflectionStatusObserverForUser fans out only when additional observers are configured`() {
        val observed = mutableListOf<ReflectionStatus>()
        val extraObserver = ReflectionStatusObserver { observed += it }
        val context = mockContext()
        val baseOverrides =
            SeshatContainerOverrides(
                authSessionRepository = FakeAuthSessionRepository(),
                widgetSurface = mock(ReflectionWidgetSurface::class.java),
                widgetWorkScheduler = mock(ReflectionWidgetWorkScheduler::class.java),
            )
        val baseContainer = SeshatContainer(context, baseOverrides)
        val fanOutContainer =
            SeshatContainer(
                context,
                baseOverrides.copy(additionalReflectionStatusObservers = listOf(extraObserver)),
            )

        val directObserver = baseContainer.reflectionStatusObserverForUser("alice_uid_123")
        val fanOutObserver = fanOutContainer.reflectionStatusObserverForUser("alice_uid_123")
        assertNotEquals(directObserver::class.java, fanOutObserver::class.java)

        fanOutObserver.onReflectionStatusChanged(ReflectionStatus.CLEAR)
        assertEquals(listOf(ReflectionStatus.CLEAR), observed)
    }

    @Test
    fun `container uses LogcatDiagnosticReporter in debug builds and honors override`() {
        val defaultContainer = SeshatContainer(mockContext())
        assertTrue(defaultContainer.diagnosticReporter is LogcatDiagnosticReporter)

        val customReporter = DiagnosticReporter { _, _, _, _ -> }
        val overriddenContainer =
            SeshatContainer(
                context = mockContext(),
                overrides = SeshatContainerOverrides(diagnosticReporter = customReporter),
            )
        assertSame(customReporter, overriddenContainer.diagnosticReporter)
    }

    @Test
    fun `container accepts overridden authController`() {
        val customController = object : GoogleCredentialAuthController() {}
        val container =
            SeshatContainer(
                context = mockContext(),
                overrides = SeshatContainerOverrides(authController = customController),
            )
        assertSame(customController, container.authController)
    }

    @Test
    fun `session viewModelFactory builds OpenSourceLicensesViewModel with overridden repository`() {
        val fakeLicenses = FakeOpenSourceLicensesRepository()
        val container =
            SeshatContainer(
                context = mockContext(),
                overrides = SeshatContainerOverrides(openSourceLicensesRepository = fakeLicenses),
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
            val optedOutRepo = FakeDiagnosticsConsentRepository(DiagnosticsConsentState())
            val optedOutContainer =
                SeshatContainer(
                    context = mockContext(),
                    overrides =
                        SeshatContainerOverrides(
                            ioDispatcher = mainDispatcherRule.testDispatcher,
                            diagnosticsConsentRepository = optedOutRepo,
                        ),
                )
            optedOutContainer.syncCrashDiagnosticsConsentOnStartup()
            advanceUntilIdle()
            assertEquals(listOf(false), optedOutRepo.syncedConsentValues)

            val optedInRepo =
                FakeDiagnosticsConsentRepository(
                    DiagnosticsConsentState(decision = CrashDiagnosticsDecision.OPTED_IN),
                )
            val optedInContainer =
                SeshatContainer(
                    context = mockContext(),
                    overrides =
                        SeshatContainerOverrides(
                            ioDispatcher = mainDispatcherRule.testDispatcher,
                            diagnosticsConsentRepository = optedInRepo,
                        ),
                )
            optedInContainer.syncCrashDiagnosticsConsentOnStartup()
            advanceUntilIdle()
            assertEquals(listOf(true), optedInRepo.syncedConsentValues)
        }
}

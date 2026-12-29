package net.neoturbine.seshat.testutil

import android.app.Activity
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import net.neoturbine.seshat.app.AccountDeletionOutcome
import net.neoturbine.seshat.app.FirestoreInstanceManager
import net.neoturbine.seshat.app.GoogleCredentialAuthController
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.app.SeshatContainerOverrides
import net.neoturbine.seshat.app.SignInOutcome
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.widget.ReflectionWidgetState
import net.neoturbine.seshat.widget.ReflectionWidgetSurface
import net.neoturbine.seshat.widget.ReflectionWidgetWorkScheduler
import java.time.LocalDate
import java.time.YearMonth

class FakeGoogleCredentialAuthController(
    var onAttemptAutoSignIn: suspend () -> Boolean = { false },
    var onSignInInteractively: suspend () -> SignInOutcome = { SignInOutcome.CANCELLED },
    var onSignOut: suspend () -> Unit = {},
    var onDeleteAccount: suspend (onAccountDeleted: () -> Unit) -> AccountDeletionOutcome = {
        AccountDeletionOutcome.SUCCESS
    },
) : GoogleCredentialAuthController() {
    override suspend fun attemptAutoSignIn(context: Context): Boolean = onAttemptAutoSignIn()

    override suspend fun signInInteractively(activity: Activity): SignInOutcome = onSignInInteractively()

    override suspend fun signOut(context: Context) = onSignOut()

    override suspend fun deleteAccount(
        activity: Activity,
        taskRepository: TaskRepository,
        isOffline: () -> Boolean,
        onAccountDeleted: () -> Unit,
    ): AccountDeletionOutcome = onDeleteAccount(onAccountDeleted)
}

internal object NoOpReflectionWidgetSurface : ReflectionWidgetSurface {
    override fun hasInstalledWidgets(): Boolean = false

    override fun renderIfInstalled(state: ReflectionWidgetState): Boolean = false

    override fun renderForIds(
        appWidgetIds: IntArray,
        state: ReflectionWidgetState,
    ) = Unit
}

internal object NoOpReflectionWidgetWorkScheduler : ReflectionWidgetWorkScheduler {
    override fun schedulePeriodicRefresh() = Unit

    override fun enqueueImmediateRefresh() = Unit

    override fun cancelImmediateRefresh() = Unit

    override fun cancelAllWork() = Unit
}

private val DEFAULT_TEST_CONTAINER_DATE: LocalDate = LocalDate.of(2026, 11, 15)

internal fun createTestSeshatContainer(
    context: Context,
    clockProvider: ClockProvider = FakeClockProvider(today = DEFAULT_TEST_CONTAINER_DATE),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    authController: GoogleCredentialAuthController = FakeGoogleCredentialAuthController(),
    preferencesRepository: JournalPreferencesRepository = FakeJournalPreferencesRepository(),
    diagnosticsConsentRepository: DiagnosticsConsentRepository = FakeDiagnosticsConsentRepository(),
    authSessionRepository: AuthSessionRepository = FakeAuthSessionRepository(),
    connectivityRepository: ConnectivityRepository = FakeConnectivityRepository(),
    openSourceLicensesRepository: OpenSourceLicensesRepository = FakeOpenSourceLicensesRepository(),
    taskRepositoryFactory: (String) -> TaskRepository = {
        FakeTaskRepository(YearMonth.from(clockProvider.today()))
    },
    userDraftsRepositoryFactory: (String) -> UserDraftsRepository = { FakeUserDraftsRepository() },
    onClearFirestorePersistence: suspend () -> Unit = {},
    widgetSurface: ReflectionWidgetSurface? = NoOpReflectionWidgetSurface,
    widgetWorkScheduler: ReflectionWidgetWorkScheduler? = NoOpReflectionWidgetWorkScheduler,
    archivePageSize: Int = ArchiveViewModel.DEFAULT_PAGE_SIZE,
    taskIdGenerator: (() -> String)? = null,
    journalSavedStateHandleProvider: (() -> SavedStateHandle)? = null,
): SeshatContainer =
    SeshatContainer(
        context = context,
        overrides =
            SeshatContainerOverrides(
                clockProvider = clockProvider,
                ioDispatcher = ioDispatcher,
                authController = authController,
                preferencesRepository = preferencesRepository,
                diagnosticsConsentRepository = diagnosticsConsentRepository,
                authSessionRepository = authSessionRepository,
                connectivityRepository = connectivityRepository,
                openSourceLicensesRepository = openSourceLicensesRepository,
                taskRepositoryFactory = taskRepositoryFactory,
                userDraftsRepositoryFactory = userDraftsRepositoryFactory,
                firestoreManager =
                    object : FirestoreInstanceManager({ error("Unexpected Firestore creation") }) {
                        override suspend fun clearPersistence() = onClearFirestorePersistence()
                    },
                widgetSurface = widgetSurface,
                widgetWorkScheduler = widgetWorkScheduler,
                archivePageSize = archivePageSize,
                taskIdGenerator = taskIdGenerator,
                journalSavedStateHandleProvider = journalSavedStateHandleProvider,
            ),
    )

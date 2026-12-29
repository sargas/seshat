package net.neoturbine.seshat.testutil

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.SeshatAuthenticatedRoot
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.app.SignInOutcome
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.ui.theme.SeshatTheme
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Full-app in-memory harness wired to the production [SeshatContainer] and root composables
 * with a [FakeClockProvider] for Robolectric UI, resilience, accessibility, and multi-month
 * screenshot tests.
 */
class SeshatUiTestHarness(
    today: LocalDate = LocalDate.of(2026, 11, 27),
    initialActiveMonth: YearMonth = YearMonth.from(today),
    initialTasks: List<Task> = emptyList(),
    initialTheme: ThemePreference = ThemePreference.SYSTEM,
    initialDynamicColor: Boolean = false,
    initialSignedIn: Boolean = true,
    initialConsentState: DiagnosticsConsentState = DiagnosticsConsentState(hasCompletedOnboarding = initialSignedIn),
    initialSavedStateHandle: SavedStateHandle = SavedStateHandle(),
    monotonicIncrementSeconds: Long = 60L,
    private val archivePageSize: Int = ArchiveViewModel.DEFAULT_PAGE_SIZE,
) {
    val defaultAccount =
        UserAccount(
            uid = "journal-user-1",
            displayName = "Example User",
            email = "example@example.com",
        )
    val clock =
        FakeClockProvider(
            today = today,
            now = today.atStartOfDay(ZoneOffset.UTC).plusHours(9).toInstant(),
            monotonicIncrementSeconds = monotonicIncrementSeconds,
        )
    val taskRepository =
        FakeTaskRepository(
            initialMonth = initialActiveMonth,
            initialTasks = initialTasks,
        )
    val userDraftsRepository = FakeUserDraftsRepository()
    val store: MutableStateFlow<Map<String, Task>> get() = taskRepository.store
    val activeMonth: MutableStateFlow<YearMonth> get() = taskRepository.activeMonth
    val lastDailyReflectionDate: MutableStateFlow<LocalDate?> get() = taskRepository.lastDailyReflectionDate
    val preferencesRepository =
        FakeJournalPreferencesRepository(
            DisplayPreferences(
                themePreference = initialTheme,
                dynamicColor = initialDynamicColor,
            ),
        )
    val diagnosticsConsentRepository = FakeDiagnosticsConsentRepository(initialConsentState)
    val authSessionRepository =
        FakeAuthSessionRepository(if (initialSignedIn) defaultAccount else null)
    val connectivityRepository = FakeConnectivityRepository(initialOffline = false)
    val openSourceLicensesRepository = FakeOpenSourceLicensesRepository()
    val displayPrefs: MutableStateFlow<DisplayPreferences> get() = preferencesRepository.displayPreferences
    val isOffline: MutableStateFlow<Boolean> get() = connectivityRepository.isOffline
    val signedInAccount: MutableStateFlow<UserAccount?> get() = authSessionRepository.accountFlow
    var nextSignInOutcome: SignInOutcome? = null

    val authController =
        FakeGoogleCredentialAuthController(
            onSignInInteractively = {
                val forcedOutcome = nextSignInOutcome
                if (forcedOutcome != null) {
                    nextSignInOutcome = null
                    forcedOutcome
                } else {
                    signedInAccount.value = defaultAccount
                    SignInOutcome.SUCCESS
                }
            },
            onSignOut = { signedInAccount.value = null },
        )

    private var nextTaskNumber = 1
    private var journalSavedStateHandle: SavedStateHandle = initialSavedStateHandle

    val container: SeshatContainer =
        createTestSeshatContainer(
            context = ApplicationProvider.getApplicationContext(),
            clockProvider = clock,
            authController = authController,
            preferencesRepository = preferencesRepository,
            diagnosticsConsentRepository = diagnosticsConsentRepository,
            authSessionRepository = authSessionRepository,
            connectivityRepository = connectivityRepository,
            openSourceLicensesRepository = openSourceLicensesRepository,
            taskRepositoryFactory = { taskRepository },
            userDraftsRepositoryFactory = { userDraftsRepository },
            archivePageSize = archivePageSize,
            taskIdGenerator = { "task-${nextTaskNumber++}" },
            journalSavedStateHandleProvider = { journalSavedStateHandle },
        )

    val viewModelFactory: ViewModelProvider.Factory
        get() = container.activeSession(defaultAccount.uid).scope.viewModelFactory

    val journalViewModel: JournalViewModel
        get() {
            val session = container.activeSession(defaultAccount.uid)
            return ViewModelProvider(session, session.scope.viewModelFactory)[
                session.userId,
                JournalViewModel::class.java,
            ]
        }

    fun simulateProcessDeathForJournalViewModel() {
        val savedEditingId = journalSavedStateHandle.get<String>(JournalViewModel.KEY_EDITING_TASK_ID)
        journalSavedStateHandle =
            SavedStateHandle(
                buildMap {
                    if (savedEditingId != null) {
                        put(JournalViewModel.KEY_EDITING_TASK_ID, savedEditingId)
                    }
                },
            )
        container.clearActiveSession()
    }

    /**
     * Jumps the simulated clock forward and dispatches [JournalIntent.RefreshClock],
     * mirroring `MainActivity`'s `ON_RESUME` foreground date check.
     */
    fun jumpTo(date: LocalDate) {
        clock.jumpTo(date)
        journalViewModel.onIntent(JournalIntent.RefreshClock)
    }

    fun advanceDays(days: Long) {
        clock.advanceDays(days)
        journalViewModel.onIntent(JournalIntent.RefreshClock)
    }

    fun advanceMonths(
        months: Long,
        dayOfMonth: Int = clock.today().dayOfMonth,
    ) {
        clock.advanceMonths(months, dayOfMonth)
        journalViewModel.onIntent(JournalIntent.RefreshClock)
    }

    @Composable
    fun AppContent(defaultDarkTheme: Boolean = false) {
        val activity = checkNotNull(LocalActivity.current) { "SeshatUiTestHarness.AppContent requires a host Activity" }
        val prefs by displayPrefs.collectAsStateWithLifecycle()
        val consent by diagnosticsConsentRepository.consentState.collectAsStateWithLifecycle()
        val isDarkTheme =
            when (prefs.themePreference) {
                ThemePreference.SYSTEM -> defaultDarkTheme
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
        SeshatTheme(
            darkTheme = isDarkTheme,
            dynamicColor = prefs.dynamicColor,
        ) {
            SeshatAuthenticatedRoot(
                activity = activity,
                container = container,
                initialConsentState = consent,
            )
        }
    }
}

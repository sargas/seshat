package net.neoturbine.seshat.testutil

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import net.neoturbine.seshat.data.export.JsonJournalExportSerializer
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildJournalExportUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.domain.usecase.UpdateCrashDiagnosticsConsentUseCase
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.archive.ArchiveMonthViewModel
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.licenses.OpenSourceLicensesViewModel
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.screens.OnboardingCrashDiagnosticsScreen
import net.neoturbine.seshat.presentation.screens.OnboardingWelcomeScreen
import net.neoturbine.seshat.presentation.settings.AccountManagementActions
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import net.neoturbine.seshat.ui.theme.SeshatTheme
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Full-app in-memory harness wired with real Seshat UseCases, ViewModels, and a [FakeClockProvider]
 * for Robolectric UI, resilience, accessibility, and multi-month screenshot tests.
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
    val rolloverDraftRepository = FakeRolloverDraftRepository()
    val quickCaptureDraftRepository = FakeQuickCaptureDraftRepository()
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
    val crashDiagnosticsCollectionController = RecordingCrashDiagnosticsCollectionController()
    val updateCrashDiagnosticsConsentUseCase =
        UpdateCrashDiagnosticsConsentUseCase(
            consentRepository = diagnosticsConsentRepository,
            collectionController = crashDiagnosticsCollectionController,
        )
    val authSessionRepository =
        FakeAuthSessionRepository(if (initialSignedIn) defaultAccount else null)
    val connectivityRepository = FakeConnectivityRepository(initialOffline = false)
    val openSourceLicensesRepository = FakeOpenSourceLicensesRepository()
    val displayPrefs: MutableStateFlow<DisplayPreferences> get() = preferencesRepository.displayPreferences
    val isOffline: MutableStateFlow<Boolean> get() = connectivityRepository.isOffline
    val signedInAccount: MutableStateFlow<UserAccount?> get() = authSessionRepository.accountFlow
    val authErrorMessage = MutableStateFlow<String?>(null)

    private var nextTaskNumber = 1
    private var nextCarryoverNumber = 1

    var journalSavedStateHandle: SavedStateHandle = initialSavedStateHandle
        private set

    var journalViewModel: JournalViewModel = createJournalViewModel(journalSavedStateHandle)
        private set

    fun createJournalViewModel(savedStateHandle: SavedStateHandle): JournalViewModel =
        JournalViewModel(
            taskRepository = taskRepository,
            buildMonthFeedUseCase = BuildMonthFeedUseCase(),
            clockProvider = clock,
            connectivityRepository = connectivityRepository,
            rolloverDraftRepository = rolloverDraftRepository,
            quickCaptureDraftRepository = quickCaptureDraftRepository,
            idGenerator = { "task-${nextTaskNumber++}" },
            savedStateHandle = savedStateHandle,
        )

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
        journalViewModel = createJournalViewModel(journalSavedStateHandle)
    }

    val viewModelFactory: ViewModelProvider.Factory =
        viewModelFactory {
            initializer { journalViewModel }
            initializer {
                val queueUseCase = BuildRolloverQueueUseCase()
                val executeUseCase =
                    ExecuteMonthlyReflectionUseCase(
                        taskRepository = taskRepository,
                        buildRolloverQueueUseCase = queueUseCase,
                        clockProvider = clock,
                        connectivityRepository = connectivityRepository,
                        idGenerator = { _, _ -> "carried-${nextCarryoverNumber++}" },
                    )
                MonthlyReflectionViewModel(
                    taskRepository = taskRepository,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    connectivityRepository = connectivityRepository,
                    rolloverDraftRepository = rolloverDraftRepository,
                )
            }
            initializer {
                ArchiveViewModel(
                    taskRepository = taskRepository,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = clock,
                    pageSize = archivePageSize,
                )
            }
            initializer {
                ArchiveMonthViewModel(
                    yearMonth = requireNotNull(this[ArchiveMonthViewModel.YEAR_MONTH_KEY]),
                    taskRepository = taskRepository,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                )
            }
            initializer {
                SettingsViewModel(
                    preferencesRepository = preferencesRepository,
                    authSessionRepository = authSessionRepository,
                    connectivityRepository = connectivityRepository,
                    buildJournalExportUseCase =
                        BuildJournalExportUseCase(
                            taskRepository = taskRepository,
                            authSessionRepository = authSessionRepository,
                            connectivityRepository = connectivityRepository,
                            clockProvider = clock,
                            serializer = JsonJournalExportSerializer(),
                        ),
                    diagnosticsConsentRepository = diagnosticsConsentRepository,
                    updateCrashDiagnosticsConsentUseCase = updateCrashDiagnosticsConsentUseCase,
                )
            }
            initializer {
                OpenSourceLicensesViewModel(
                    licensesRepository = openSourceLicensesRepository,
                )
            }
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
        val prefs by displayPrefs.collectAsStateWithLifecycle()
        val consent by diagnosticsConsentRepository.consentState.collectAsStateWithLifecycle()
        val account by signedInAccount.collectAsStateWithLifecycle()
        val authError by authErrorMessage.collectAsStateWithLifecycle()
        val coroutineScope = rememberCoroutineScope()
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
            if (account == null) {
                var onboardingStep by rememberSaveable {
                    mutableStateOf(if (consent.hasCompletedOnboarding) 2 else 0)
                }
                var canNavigateBackFromSignIn by rememberSaveable { mutableStateOf(false) }
                when (onboardingStep) {
                    0 -> {
                        OnboardingWelcomeScreen(
                            onContinue = { onboardingStep = 1 },
                        )
                    }

                    1 -> {
                        OnboardingCrashDiagnosticsScreen(
                            initialOptIn = consent.isEnabled,
                            onContinue = { optIn ->
                                coroutineScope.launch {
                                    updateCrashDiagnosticsConsentUseCase(optIn)
                                    diagnosticsConsentRepository.markOnboardingCompleted()
                                    canNavigateBackFromSignIn = true
                                    onboardingStep = 2
                                }
                            },
                            onBack = { onboardingStep = 0 },
                        )
                    }

                    else -> {
                        AuthScreen(
                            isLoading = false,
                            errorMessage = authError,
                            onContinueWithGoogle = {
                                authErrorMessage.value = null
                                signedInAccount.value = defaultAccount
                            },
                            onDismissError = { authErrorMessage.value = null },
                            onNavigateBack =
                                if (canNavigateBackFromSignIn) {
                                    { onboardingStep = 1 }
                                } else {
                                    null
                                },
                        )
                    }
                }
            } else {
                SeshatApp(
                    viewModelFactory = viewModelFactory,
                    viewModel = journalViewModel,
                    accountManagement =
                        AccountManagementActions(
                            onSignOut = {
                                rolloverDraftRepository.draftFlow.value = RolloverDraft.EMPTY
                                authErrorMessage.value = null
                                signedInAccount.value = null
                            },
                        ),
                )
            }
        }
    }
}

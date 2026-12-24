package net.neoturbine.seshat.testutil

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.archive.ArchiveMonthViewModel
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.AuthScreen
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
    initialSavedStateHandle: SavedStateHandle = SavedStateHandle(),
    monotonicIncrementSeconds: Long = 60L,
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
    val displayPrefs =
        MutableStateFlow(
            DisplayPreferences(
                themePreference = initialTheme,
                dynamicColor = initialDynamicColor,
            ),
        )
    val isOffline = MutableStateFlow(false)
    val signedInAccount =
        MutableStateFlow<UserAccount?>(
            if (initialSignedIn) defaultAccount else null,
        )
    val authErrorMessage = MutableStateFlow<String?>(null)

    private var nextTaskNumber = 1
    private var nextCarryoverNumber = 1

    val preferencesRepository: JournalPreferencesRepository =
        object : JournalPreferencesRepository {
            override fun observeDisplayPreferences(): Flow<DisplayPreferences> = displayPrefs

            override suspend fun setThemePreference(preference: ThemePreference) {
                displayPrefs.value = displayPrefs.value.copy(themePreference = preference)
            }

            override suspend fun setDynamicColor(enabled: Boolean) {
                displayPrefs.value = displayPrefs.value.copy(dynamicColor = enabled)
            }
        }

    val authSessionRepository: AuthSessionRepository =
        object : AuthSessionRepository {
            override fun observeSignedInAccount(): Flow<UserAccount?> = signedInAccount

            override fun currentAccount(): UserAccount? = signedInAccount.value
        }

    val connectivityRepository: ConnectivityRepository =
        object : ConnectivityRepository {
            override fun observeIsOffline(): Flow<Boolean> = isOffline

            override fun isCurrentlyOffline(): Boolean = isOffline.value
        }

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
        val account by signedInAccount.collectAsStateWithLifecycle()
        val authError by authErrorMessage.collectAsStateWithLifecycle()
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
                AuthScreen(
                    isLoading = false,
                    errorMessage = authError,
                    onContinueWithGoogle = {
                        authErrorMessage.value = null
                        signedInAccount.value = defaultAccount
                    },
                    onDismissError = { authErrorMessage.value = null },
                )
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

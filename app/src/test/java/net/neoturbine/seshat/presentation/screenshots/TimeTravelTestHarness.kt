package net.neoturbine.seshat.presentation.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalIntent
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.screens.AuthScreen
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import net.neoturbine.seshat.testutil.FakeRolloverDraftRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.ui.theme.SeshatTheme
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Deterministic, mutable [ClockProvider] that allows user-flow tests to advance days or jump
 * across multiple calendar months mid-journey while keeping `now()` strictly monotonic.
 */
class MutableTestClock(
    initialDate: LocalDate,
) : ClockProvider {
    private var currentDate: LocalDate = initialDate
    private var secondOffsetOnCurrentDate: Long = 9 * 3600L // 09:00 UTC baseline

    override fun today(): LocalDate = currentDate

    override fun currentYearMonth(): YearMonth = YearMonth.from(currentDate)

    override fun now(): Instant {
        val instant =
            currentDate
                .atStartOfDay(ZoneOffset.UTC)
                .plusSeconds(secondOffsetOnCurrentDate)
                .toInstant()
        secondOffsetOnCurrentDate += 60L
        return instant
    }

    fun jumpTo(date: LocalDate) {
        require(!date.isBefore(currentDate)) {
            "Test clock only moves forward: attempted jump from $currentDate to $date"
        }
        if (date != currentDate) {
            currentDate = date
            secondOffsetOnCurrentDate = 9 * 3600L
        }
    }

    fun advanceDays(days: Long) {
        require(days >= 0) { "Days to advance must be non-negative" }
        jumpTo(currentDate.plusDays(days))
    }

    fun advanceMonths(
        months: Long,
        dayOfMonth: Int = currentDate.dayOfMonth,
    ) {
        require(months >= 0) { "Months to advance must be non-negative" }
        val targetMonth = YearMonth.from(currentDate).plusMonths(months)
        val clampedDay = dayOfMonth.coerceIn(1, targetMonth.lengthOfMonth())
        jumpTo(targetMonth.atDay(clampedDay))
    }
}

/**
 * Full-app in-memory harness wired with real Seshat UseCases, ViewModels, and a [MutableTestClock]
 * so a single Compose flow test can live through multiple months and capture live UI states.
 */
class TimeTravelTestHarness(
    initialDate: LocalDate,
    initialTheme: ThemePreference,
    initialDynamicColor: Boolean = false,
    initialSignedIn: Boolean = true,
    initialTasks: List<Task> = emptyList(),
) {
    val defaultAccount =
        UserAccount(
            uid = "journal-user-1",
            displayName = "Example User",
            email = "example@example.com",
        )
    val clock = MutableTestClock(initialDate)
    val taskRepository =
        FakeTaskRepository(
            initialMonth = YearMonth.from(initialDate),
            initialTasks = initialTasks,
        )
    val rolloverDraftRepository = FakeRolloverDraftRepository()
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

    val dispatchers: DispatcherProvider =
        object : DispatcherProvider {
            override val default: CoroutineDispatcher = UnconfinedTestDispatcher()
        }

    val journalViewModel =
        JournalViewModel(
            taskRepository = taskRepository,
            buildMonthFeedUseCase = BuildMonthFeedUseCase(),
            clockProvider = clock,
            connectivityRepository = connectivityRepository,
            rolloverDraftRepository = rolloverDraftRepository,
            idGenerator = { "task-${nextTaskNumber++}" },
            dispatcherProvider = dispatchers,
        )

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
                        idGenerator = { "carried-${nextCarryoverNumber++}" },
                    )
                MonthlyReflectionViewModel(
                    taskRepository = taskRepository,
                    buildRolloverQueueUseCase = queueUseCase,
                    executeMonthlyReflectionUseCase = executeUseCase,
                    clockProvider = clock,
                    rolloverDraftRepository = rolloverDraftRepository,
                )
            }
            initializer {
                ArchiveViewModel(
                    taskRepository = taskRepository,
                    buildArchiveUseCase = BuildArchiveUseCase(),
                    clockProvider = clock,
                    dispatcherProvider = dispatchers,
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
    fun AppContent(defaultDarkTheme: Boolean) {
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
                    onSignOut = {
                        rolloverDraftRepository.draftFlow.value = RolloverDraft.EMPTY
                        authErrorMessage.value = null
                        signedInAccount.value = null
                    },
                )
            }
        }
    }
}

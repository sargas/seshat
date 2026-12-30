package net.neoturbine.seshat.app

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.neoturbine.seshat.BuildConfig
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.export.JsonJournalExportSerializer
import net.neoturbine.seshat.data.remote.CrashlyticsDiagnosticReporter
import net.neoturbine.seshat.data.remote.LogcatDiagnosticReporter
import net.neoturbine.seshat.data.repository.AndroidConnectivityRepository
import net.neoturbine.seshat.data.repository.DataStoreDiagnosticsConsentRepository
import net.neoturbine.seshat.data.repository.DataStorePreferencesRepository
import net.neoturbine.seshat.data.repository.DataStoreSilentSignInSuppressionStore
import net.neoturbine.seshat.data.repository.DataStoreUserDraftsRepository
import net.neoturbine.seshat.data.repository.FirebaseAuthSessionRepository
import net.neoturbine.seshat.data.repository.FirestoreTaskRepository
import net.neoturbine.seshat.data.repository.RawOpenSourceLicensesRepository
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository
import net.neoturbine.seshat.domain.port.JournalExportSerializer
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository
import net.neoturbine.seshat.domain.port.SystemClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildJournalExportUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.archive.ArchiveMonthViewModel
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.licenses.OpenSourceLicensesViewModel
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import net.neoturbine.seshat.widget.AndroidReflectionWidgetSurface
import net.neoturbine.seshat.widget.ReflectionWidgetCoordinator
import net.neoturbine.seshat.widget.ReflectionWidgetSurface
import net.neoturbine.seshat.widget.ReflectionWidgetWorkScheduler
import net.neoturbine.seshat.widget.WorkManagerReflectionWidgetScheduler

/**
 * Active authenticated session pairing a per-user dependency [scope] with a dedicated
 * [ViewModelStore] so ViewModels and Firestore snapshot listeners survive configuration
 * changes for the same user while tearing down immediately on sign-out or account switch.
 */
class ActiveUserSession internal constructor(
    val userId: String,
    val scope: SeshatContainer.UserSessionScope,
    override val viewModelStore: ViewModelStore = ViewModelStore(),
) : ViewModelStoreOwner {
    internal fun clear() {
        viewModelStore.clear()
    }
}

/**
 * Process-scoped manual dependency container (Composition Root).
 *
 * Isolates concrete Data adapters (Firestore, Firebase Auth, ConnectivityManager, DataStore)
 * from the Presentation layer so Presentation depends exclusively on Domain ports and use cases.
 */
class SeshatContainer internal constructor(
    context: Context,
    private val overrides: SeshatContainerOverrides,
) {
    constructor(context: Context) : this(context, SeshatContainerOverrides())

    private val appContext = context.applicationContext

    val clockProvider: ClockProvider = overrides.clockProvider ?: SystemClockProvider()
    private val crashlyticsDiagnosticReporter: CrashlyticsDiagnosticReporter by lazy {
        CrashlyticsDiagnosticReporter(
            context = appContext,
            allowCollection = !BuildConfig.DEBUG,
        )
    }
    val diagnosticReporter: DiagnosticReporter by lazy {
        if (BuildConfig.DEBUG) {
            LogcatDiagnosticReporter()
        } else {
            crashlyticsDiagnosticReporter
        }
    }

    val preferencesRepository: JournalPreferencesRepository by lazy {
        overrides.preferencesRepository ?: DataStorePreferencesRepository(context = appContext)
    }

    val diagnosticsConsentRepository: DiagnosticsConsentRepository by lazy {
        overrides.diagnosticsConsentRepository
            ?: DataStoreDiagnosticsConsentRepository(
                context = appContext,
                collectionHook = crashlyticsDiagnosticReporter,
            )
    }

    private val applicationScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + overrides.ioDispatcher)

    fun syncCrashDiagnosticsConsentOnStartup() {
        applicationScope.launch {
            diagnosticsConsentRepository.syncPersistedConsent()
        }
    }

    val authController: GoogleCredentialAuthController by lazy {
        overrides.authController
            ?: GoogleCredentialAuthController(
                diagnosticReporter = diagnosticReporter,
                suppressionStore = DataStoreSilentSignInSuppressionStore(context = appContext),
            )
    }

    val authSessionRepository: AuthSessionRepository by lazy {
        overrides.authSessionRepository ?: FirebaseAuthSessionRepository()
    }

    val connectivityRepository: ConnectivityRepository by lazy {
        overrides.connectivityRepository ?: AndroidConnectivityRepository(context = appContext)
    }

    val openSourceLicensesRepository: OpenSourceLicensesRepository by lazy {
        overrides.openSourceLicensesRepository ?: RawOpenSourceLicensesRepository(context = appContext)
    }

    // CRITICAL: Always initialize Firestore explicitly with R.string.firestore_database_id
    // (never call unparameterized getInstance() or the KTX firestore extension).
    private val firestoreManager: FirestoreInstanceManager =
        overrides.firestoreManager
            ?: FirestoreInstanceManager(
                firestoreProvider = {
                    FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
                },
            )

    val buildMonthFeedUseCase: BuildMonthFeedUseCase = BuildMonthFeedUseCase()
    val evaluateReflectionStatusUseCase: EvaluateReflectionStatusUseCase = EvaluateReflectionStatusUseCase()
    val buildRolloverQueueUseCase: BuildRolloverQueueUseCase = BuildRolloverQueueUseCase()
    val buildArchiveUseCase: BuildArchiveUseCase = BuildArchiveUseCase()
    val journalExportSerializer: JournalExportSerializer = JsonJournalExportSerializer()

    private val widgetSurface: ReflectionWidgetSurface by lazy {
        overrides.widgetSurface
            ?: AndroidReflectionWidgetSurface(
                context = appContext,
                createLaunchPendingIntent = { openReflection ->
                    AppLaunchIntentContract.createLaunchPendingIntent(appContext, openReflection)
                },
            )
    }

    private val widgetWorkScheduler: ReflectionWidgetWorkScheduler by lazy {
        overrides.widgetWorkScheduler ?: WorkManagerReflectionWidgetScheduler(context = appContext)
    }

    val reflectionWidgetCoordinator: ReflectionWidgetCoordinator by lazy {
        ReflectionWidgetCoordinator(
            authSessionRepository = authSessionRepository,
            connectivityRepository = connectivityRepository,
            clockProvider = clockProvider,
            evaluateReflectionStatusUseCase = evaluateReflectionStatusUseCase,
            taskRepositoryForUser = ::taskRepositoryForUser,
            surface = widgetSurface,
            scheduler = widgetWorkScheduler,
            diagnosticReporter = diagnosticReporter,
        )
    }

    private val authSessionCoordinatorLazy =
        lazy {
            AuthSessionCoordinator(
                appContext = appContext,
                // Prevents activeSession(userId) from initializing FirebaseAuthSessionRepository before authRootState is observed.
                authSessionRepository =
                    object : AuthSessionRepository {
                        override fun observeSignedInAccount() = authSessionRepository.observeSignedInAccount()

                        override fun currentAccount() = authSessionRepository.currentAccount()
                    },
                authController = authController,
                connectivityRepository = connectivityRepository,
                taskRepositoryForUser = ::taskRepositoryForUser,
                createActiveSession = { userId ->
                    ActiveUserSession(
                        userId = userId,
                        scope = UserSessionScope(userId),
                    )
                },
                clearUserDrafts = { userId -> createUserDraftsRepository(userId).clearAllDrafts() },
                clearFirestorePersistence = firestoreManager::clearPersistence,
                onAccountTransition = { newUserId -> reflectionWidgetCoordinator.onAuthTransition(newUserId) },
            )
        }

    val authSessionCoordinator: AuthSessionCoordinator
        get() = authSessionCoordinatorLazy.value

    fun activeSession(userId: String): ActiveUserSession = authSessionCoordinator.activeSession(userId)

    fun clearActiveSession() {
        if (authSessionCoordinatorLazy.isInitialized()) {
            authSessionCoordinatorLazy.value.clearActiveSession()
        }
    }

    internal val activeSessionUserId: String?
        get() =
            if (authSessionCoordinatorLazy.isInitialized()) {
                authSessionCoordinatorLazy.value.activeSessionUserId
            } else {
                null
            }

    private fun createTaskRepository(userId: String): TaskRepository =
        overrides.taskRepositoryFactory?.invoke(userId)
            ?: FirestoreTaskRepository(
                db = firestoreManager.getOrCreate(),
                clockProvider = clockProvider,
                connectivityRepository = connectivityRepository,
                scopedUserId = userId,
                diagnosticReporter = diagnosticReporter,
            )

    private fun createUserDraftsRepository(userId: String): UserDraftsRepository =
        overrides.userDraftsRepositoryFactory?.invoke(userId)
            ?: DataStoreUserDraftsRepository(
                context = appContext,
                userId = userId,
            )

    internal fun taskRepositoryForUser(userId: String): TaskRepository =
        if (authSessionCoordinatorLazy.isInitialized()) {
            authSessionCoordinatorLazy.value
                .activeSessionIfMatching(userId)
                ?.scope
                ?.taskRepository
        } else {
            null
        } ?: createTaskRepository(userId)

    /**
     * Authenticated per-user dependency scope owned by [activeSession] so switching accounts
     * or signing out cleanly tears down old ViewModels and Firestore listeners immediately.
     */
    inner class UserSessionScope internal constructor(
        val userId: String,
    ) {
        val taskRepository: TaskRepository by lazy { createTaskRepository(userId) }

        val userDraftsRepository: UserDraftsRepository by lazy { createUserDraftsRepository(userId) }

        val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase by lazy {
            ExecuteMonthlyReflectionUseCase(
                taskRepository = taskRepository,
                buildRolloverQueueUseCase = buildRolloverQueueUseCase,
                clockProvider = clockProvider,
                connectivityRepository = connectivityRepository,
            )
        }

        val buildJournalExportUseCase: BuildJournalExportUseCase by lazy {
            BuildJournalExportUseCase(
                taskRepository = taskRepository,
                authSessionRepository = authSessionRepository,
                connectivityRepository = connectivityRepository,
                clockProvider = clockProvider,
                serializer = journalExportSerializer,
            )
        }

        val viewModelFactory: ViewModelProvider.Factory by lazy {
            viewModelFactory {
                initializer {
                    val taskIdGenerator = overrides.taskIdGenerator
                    val savedStateHandle =
                        overrides.journalSavedStateHandleProvider?.invoke() ?: createSavedStateHandle()
                    val reflectionStatusObserver = reflectionWidgetCoordinator.observerForUser(userId)
                    if (taskIdGenerator != null) {
                        JournalViewModel(
                            taskRepository = taskRepository,
                            buildMonthFeedUseCase = buildMonthFeedUseCase,
                            evaluateReflectionStatusUseCase = evaluateReflectionStatusUseCase,
                            clockProvider = clockProvider,
                            connectivityRepository = connectivityRepository,
                            userDraftsRepository = userDraftsRepository,
                            savedStateHandle = savedStateHandle,
                            reflectionStatusObserver = reflectionStatusObserver,
                            idGenerator = taskIdGenerator,
                        )
                    } else {
                        JournalViewModel(
                            taskRepository = taskRepository,
                            buildMonthFeedUseCase = buildMonthFeedUseCase,
                            evaluateReflectionStatusUseCase = evaluateReflectionStatusUseCase,
                            clockProvider = clockProvider,
                            connectivityRepository = connectivityRepository,
                            userDraftsRepository = userDraftsRepository,
                            savedStateHandle = savedStateHandle,
                            reflectionStatusObserver = reflectionStatusObserver,
                        )
                    }
                }
                initializer {
                    MonthlyReflectionViewModel(
                        taskRepository = taskRepository,
                        buildRolloverQueueUseCase = buildRolloverQueueUseCase,
                        executeMonthlyReflectionUseCase = executeMonthlyReflectionUseCase,
                        clockProvider = clockProvider,
                        connectivityRepository = connectivityRepository,
                        userDraftsRepository = userDraftsRepository,
                    )
                }
                initializer {
                    ArchiveViewModel(
                        taskRepository = taskRepository,
                        buildArchiveUseCase = buildArchiveUseCase,
                        clockProvider = clockProvider,
                        pageSize = overrides.archivePageSize,
                    )
                }
                initializer {
                    ArchiveMonthViewModel(
                        yearMonth = requireNotNull(this[ArchiveMonthViewModel.YEAR_MONTH_KEY]),
                        taskRepository = taskRepository,
                        buildArchiveUseCase = buildArchiveUseCase,
                    )
                }
                initializer {
                    SettingsViewModel(
                        preferencesRepository = preferencesRepository,
                        authSessionRepository = authSessionRepository,
                        connectivityRepository = connectivityRepository,
                        buildJournalExportUseCase = buildJournalExportUseCase,
                        diagnosticsConsentRepository = diagnosticsConsentRepository,
                        diagnosticReporter = diagnosticReporter,
                    )
                }
                initializer {
                    OpenSourceLicensesViewModel(
                        licensesRepository = openSourceLicensesRepository,
                    )
                }
            }
        }
    }
}

internal data class SeshatContainerOverrides(
    val clockProvider: ClockProvider? = null,
    val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    val authController: GoogleCredentialAuthController? = null,
    val preferencesRepository: JournalPreferencesRepository? = null,
    val diagnosticsConsentRepository: DiagnosticsConsentRepository? = null,
    val authSessionRepository: AuthSessionRepository? = null,
    val connectivityRepository: ConnectivityRepository? = null,
    val openSourceLicensesRepository: OpenSourceLicensesRepository? = null,
    val taskRepositoryFactory: ((String) -> TaskRepository)? = null,
    val userDraftsRepositoryFactory: ((String) -> UserDraftsRepository)? = null,
    val firestoreManager: FirestoreInstanceManager? = null,
    val widgetSurface: ReflectionWidgetSurface? = null,
    val widgetWorkScheduler: ReflectionWidgetWorkScheduler? = null,
    val archivePageSize: Int = ArchiveViewModel.DEFAULT_PAGE_SIZE,
    val taskIdGenerator: (() -> String)? = null,
    val journalSavedStateHandleProvider: (() -> SavedStateHandle)? = null,
)

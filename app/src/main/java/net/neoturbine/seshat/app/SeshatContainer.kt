package net.neoturbine.seshat.app

import android.content.Context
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.neoturbine.seshat.BuildConfig
import net.neoturbine.seshat.MainActivity
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.export.JsonJournalExportSerializer
import net.neoturbine.seshat.data.remote.CrashlyticsDiagnosticReporter
import net.neoturbine.seshat.data.repository.AndroidConnectivityRepository
import net.neoturbine.seshat.data.repository.DataStoreDiagnosticsConsentRepository
import net.neoturbine.seshat.data.repository.DataStorePreferencesRepository
import net.neoturbine.seshat.data.repository.DataStoreQuickCaptureDraftRepository
import net.neoturbine.seshat.data.repository.DataStoreRolloverDraftRepository
import net.neoturbine.seshat.data.repository.DataStoreSilentSignInSuppressionStore
import net.neoturbine.seshat.data.repository.FirebaseAuthSessionRepository
import net.neoturbine.seshat.data.repository.FirestoreTaskRepository
import net.neoturbine.seshat.data.repository.RawOpenSourceLicensesRepository
import net.neoturbine.seshat.data.repository.SilentSignInSuppressionStore
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.CrashDiagnosticsCollectionController
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository
import net.neoturbine.seshat.domain.port.JournalExportSerializer
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import net.neoturbine.seshat.domain.port.SystemClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildJournalExportUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.domain.usecase.UpdateCrashDiagnosticsConsentUseCase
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
    private val onCleared: () -> Unit = {},
) : ViewModelStoreOwner {
    internal fun clear() {
        viewModelStore.clear()
        onCleared()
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
    private val crashlyticsDiagnosticReporter: CrashlyticsDiagnosticReporter =
        CrashlyticsDiagnosticReporter(
            context = appContext,
            allowCollection = !BuildConfig.DEBUG,
        )
    val diagnosticReporter: DiagnosticReporter =
        overrides.diagnosticReporter ?: crashlyticsDiagnosticReporter
    val crashDiagnosticsCollectionController: CrashDiagnosticsCollectionController =
        overrides.crashDiagnosticsCollectionController ?: crashlyticsDiagnosticReporter
    private val dataStorePreferencesRepository: DataStorePreferencesRepository by lazy {
        DataStorePreferencesRepository(context = appContext)
    }

    private val dataStoreSilentSignInSuppressionStore: DataStoreSilentSignInSuppressionStore by lazy {
        DataStoreSilentSignInSuppressionStore(context = appContext)
    }

    val preferencesRepository: JournalPreferencesRepository
        get() = overrides.preferencesRepository ?: dataStorePreferencesRepository

    val diagnosticsConsentRepository: DiagnosticsConsentRepository by lazy {
        overrides.diagnosticsConsentRepository ?: DataStoreDiagnosticsConsentRepository(context = appContext)
    }

    val updateCrashDiagnosticsConsentUseCase: UpdateCrashDiagnosticsConsentUseCase by lazy {
        UpdateCrashDiagnosticsConsentUseCase(
            consentRepository = diagnosticsConsentRepository,
            collectionController = crashDiagnosticsCollectionController,
        )
    }

    private val applicationScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + overrides.ioDispatcher)

    fun syncCrashDiagnosticsConsentOnStartup() {
        applicationScope.launch {
            val consentState = diagnosticsConsentRepository.observeConsentState().first()
            crashDiagnosticsCollectionController.applyPersistedConsent(consentState.isEnabled)
        }
    }

    private val silentSignInSuppressionStore: SilentSignInSuppressionStore
        get() = overrides.silentSignInSuppressionStore ?: dataStoreSilentSignInSuppressionStore

    val authController: GoogleCredentialAuthController by lazy {
        overrides.authController
            ?: GoogleCredentialAuthController(
                diagnosticReporter = diagnosticReporter,
                suppressionStore = silentSignInSuppressionStore,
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
                launchActivityClass = MainActivity::class.java,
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
                authSessionRepository = authSessionRepository,
                authController = authController,
                connectivityRepository = connectivityRepository,
                taskRepositoryForUser = ::taskRepositoryForUser,
                createAuthSessionCleanup = ::createAuthSessionCleanup,
            )
        }

    val authSessionCoordinator: AuthSessionCoordinator
        get() = authSessionCoordinatorLazy.value

    private val sessionLock = Any()
    private var currentSession: ActiveUserSession? = null

    fun activeSession(userId: String): ActiveUserSession =
        synchronized(sessionLock) {
            val existing = currentSession
            if (existing != null && existing.userId == userId) {
                return existing
            }
            existing?.clear()
            ActiveUserSession(
                userId = userId,
                scope = UserSessionScope(userId),
                onCleared = {
                    if (authSessionCoordinatorLazy.isInitialized()) {
                        authSessionCoordinatorLazy.value.onSessionCleared()
                    }
                },
            ).also { currentSession = it }
        }

    fun clearActiveSession() {
        synchronized(sessionLock) {
            currentSession?.clear()
            currentSession = null
        }
    }

    internal val activeSessionUserId: String?
        get() = synchronized(sessionLock) { currentSession?.userId }

    internal fun createAuthSessionCleanup(onCleanupStateChanged: (Boolean) -> Unit = {}): AuthSessionCleanup =
        AuthSessionCleanup(
            initialUserId = authSessionRepository.currentAccount()?.uid ?: activeSessionUserId,
            clearRolloverDraft = { userId -> createRolloverDraftRepository(userId).clearDraft() },
            clearQuickCaptureDraft = { userId -> createQuickCaptureDraftRepository(userId).clearDraft() },
            clearActiveSession = ::clearActiveSession,
            clearFirestorePersistence = firestoreManager::clearPersistence,
            onAccountTransition = { newUserId -> reflectionWidgetCoordinator.onAuthTransition(newUserId) },
            onCleanupStateChanged = onCleanupStateChanged,
        )

    private fun createTaskRepository(userId: String): TaskRepository =
        overrides.taskRepositoryFactory?.invoke(userId)
            ?: FirestoreTaskRepository(
                db = firestoreManager.getOrCreate(),
                clockProvider = clockProvider,
                connectivityRepository = connectivityRepository,
                scopedUserId = userId,
                diagnosticReporter = diagnosticReporter,
            )

    private fun createRolloverDraftRepository(userId: String): RolloverDraftRepository =
        overrides.rolloverDraftRepositoryFactory?.invoke(userId)
            ?: DataStoreRolloverDraftRepository(
                context = appContext,
                userId = userId,
            )

    private fun createQuickCaptureDraftRepository(userId: String): QuickCaptureDraftRepository =
        overrides.quickCaptureDraftRepositoryFactory?.invoke(userId)
            ?: DataStoreQuickCaptureDraftRepository(
                context = appContext,
                userId = userId,
            )

    internal fun taskRepositoryForUser(userId: String): TaskRepository =
        synchronized(sessionLock) {
            currentSession?.takeIf { it.userId == userId }?.scope?.taskRepository
        } ?: createTaskRepository(userId)

    internal fun reflectionStatusObserverForUser(userId: String): ReflectionStatusObserver {
        val widgetObserver = reflectionWidgetCoordinator.observerForUser(userId)
        val additional = overrides.additionalReflectionStatusObservers
        if (additional.isEmpty()) return widgetObserver
        val observers = listOf(widgetObserver) + additional
        return ReflectionStatusObserver { status ->
            observers.forEach { observer -> observer.onReflectionStatusChanged(status) }
        }
    }

    /**
     * Authenticated per-user dependency scope owned by [activeSession] so switching accounts
     * or signing out cleanly tears down old ViewModels and Firestore listeners immediately.
     */
    inner class UserSessionScope internal constructor(
        val userId: String,
    ) {
        val taskRepository: TaskRepository by lazy { createTaskRepository(userId) }

        val rolloverDraftRepository: RolloverDraftRepository by lazy { createRolloverDraftRepository(userId) }

        val quickCaptureDraftRepository: QuickCaptureDraftRepository by lazy {
            createQuickCaptureDraftRepository(userId)
        }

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
                    JournalViewModel(
                        taskRepository = taskRepository,
                        buildMonthFeedUseCase = buildMonthFeedUseCase,
                        evaluateReflectionStatusUseCase = evaluateReflectionStatusUseCase,
                        clockProvider = clockProvider,
                        connectivityRepository = connectivityRepository,
                        rolloverDraftRepository = rolloverDraftRepository,
                        quickCaptureDraftRepository = quickCaptureDraftRepository,
                        savedStateHandle = createSavedStateHandle(),
                        reflectionStatusObserver = reflectionStatusObserverForUser(userId),
                    )
                }
                initializer {
                    MonthlyReflectionViewModel(
                        taskRepository = taskRepository,
                        buildRolloverQueueUseCase = buildRolloverQueueUseCase,
                        executeMonthlyReflectionUseCase = executeMonthlyReflectionUseCase,
                        clockProvider = clockProvider,
                        connectivityRepository = connectivityRepository,
                        rolloverDraftRepository = rolloverDraftRepository,
                    )
                }
                initializer {
                    ArchiveViewModel(
                        taskRepository = taskRepository,
                        buildArchiveUseCase = buildArchiveUseCase,
                        clockProvider = clockProvider,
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
                        updateCrashDiagnosticsConsentUseCase = updateCrashDiagnosticsConsentUseCase,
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
    val diagnosticReporter: DiagnosticReporter? = null,
    val crashDiagnosticsCollectionController: CrashDiagnosticsCollectionController? = null,
    val authController: GoogleCredentialAuthController? = null,
    val preferencesRepository: JournalPreferencesRepository? = null,
    val diagnosticsConsentRepository: DiagnosticsConsentRepository? = null,
    val silentSignInSuppressionStore: SilentSignInSuppressionStore? = null,
    val authSessionRepository: AuthSessionRepository? = null,
    val connectivityRepository: ConnectivityRepository? = null,
    val openSourceLicensesRepository: OpenSourceLicensesRepository? = null,
    val taskRepositoryFactory: ((String) -> TaskRepository)? = null,
    val rolloverDraftRepositoryFactory: ((String) -> RolloverDraftRepository)? = null,
    val quickCaptureDraftRepositoryFactory: ((String) -> QuickCaptureDraftRepository)? = null,
    val firestoreManager: FirestoreInstanceManager? = null,
    val widgetSurface: ReflectionWidgetSurface? = null,
    val widgetWorkScheduler: ReflectionWidgetWorkScheduler? = null,
    val additionalReflectionStatusObservers: List<ReflectionStatusObserver> = emptyList(),
)

package net.neoturbine.seshat.app

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.MainActivity
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.remote.CrashlyticsDiagnosticReporter
import net.neoturbine.seshat.data.repository.AndroidConnectivityRepository
import net.neoturbine.seshat.data.repository.DataStorePreferencesRepository
import net.neoturbine.seshat.data.repository.DataStoreQuickCaptureDraftRepository
import net.neoturbine.seshat.data.repository.DataStoreRolloverDraftRepository
import net.neoturbine.seshat.data.repository.FirebaseAuthSessionRepository
import net.neoturbine.seshat.data.repository.FirestoreTaskRepository
import net.neoturbine.seshat.data.repository.SilentSignInSuppressionStore
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository
import net.neoturbine.seshat.domain.port.ReflectionStatusObserver
import net.neoturbine.seshat.domain.port.RolloverDraftRepository
import net.neoturbine.seshat.domain.port.SystemClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.EvaluateReflectionStatusUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.archive.ArchiveMonthViewModel
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.settings.AccountDeletionUiState
import net.neoturbine.seshat.presentation.settings.SettingsViewModel
import net.neoturbine.seshat.widget.AndroidReflectionWidgetSurface
import net.neoturbine.seshat.widget.ReflectionWidgetCoordinator
import net.neoturbine.seshat.widget.ReflectionWidgetSurface
import net.neoturbine.seshat.widget.ReflectionWidgetWorkScheduler
import net.neoturbine.seshat.widget.WorkManagerReflectionWidgetScheduler
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Active authenticated session pairing a per-user dependency [scope] with a dedicated
 * [ViewModelStoreOwner] so ViewModels and Firestore snapshot listeners survive configuration
 * changes for the same user while tearing down immediately on sign-out or account switch.
 */
data class ActiveUserSession(
    val userId: String,
    val scope: SeshatContainer.UserSessionScope,
    val viewModelStoreOwner: ViewModelStoreOwner,
) {
    internal fun clear() {
        viewModelStoreOwner.viewModelStore.clear()
        scope.clear()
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
    val diagnosticReporter: DiagnosticReporter =
        overrides.diagnosticReporter ?: CrashlyticsDiagnosticReporter(context = appContext)
    val authController: GoogleCredentialAuthController =
        overrides.authController ?: GoogleCredentialAuthController(diagnosticReporter = diagnosticReporter)

    private val dataStorePreferencesRepository: DataStorePreferencesRepository by lazy {
        DataStorePreferencesRepository(context = appContext)
    }

    val preferencesRepository: JournalPreferencesRepository
        get() = overrides.preferencesRepository ?: dataStorePreferencesRepository

    val silentSignInSuppressionStore: SilentSignInSuppressionStore
        get() = overrides.silentSignInSuppressionStore ?: dataStorePreferencesRepository

    val authSessionRepository: AuthSessionRepository by lazy {
        overrides.authSessionRepository ?: FirebaseAuthSessionRepository()
    }

    val connectivityRepository: ConnectivityRepository by lazy {
        overrides.connectivityRepository ?: AndroidConnectivityRepository(context = appContext)
    }

    // CRITICAL: Always initialize Firestore with the provisioned named database ID (never default).
    private val firestoreLock = Any()
    private var firestoreInstance: FirebaseFirestore? = null
    private var firestoreCleanupInFlight: CompletableDeferred<Unit>? = null

    private sealed interface FirestoreCleanupClaim {
        data object NothingToClear : FirestoreCleanupClaim

        data class AwaitInFlight(
            val deferred: CompletableDeferred<Unit>,
        ) : FirestoreCleanupClaim

        data class Acquired(
            val instance: FirebaseFirestore,
            val completion: CompletableDeferred<Unit>,
        ) : FirestoreCleanupClaim
    }

    private fun acquireFirestore(): FirebaseFirestore =
        overrides.firestoreProvider?.invoke()
            ?: FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))

    internal fun getOrCreateFirestore(): FirebaseFirestore =
        synchronized(firestoreLock) {
            check(firestoreCleanupInFlight == null) {
                "Firestore persistence cleanup is in progress; refusing to acquire a terminating instance."
            }
            firestoreInstance ?: acquireFirestore().also { firestoreInstance = it }
        }

    private fun claimFirestoreCleanup(): FirestoreCleanupClaim =
        synchronized(firestoreLock) {
            val activeCleanup = firestoreCleanupInFlight
            if (activeCleanup != null) {
                FirestoreCleanupClaim.AwaitInFlight(activeCleanup)
            } else {
                val existing = firestoreInstance
                if (existing == null) {
                    FirestoreCleanupClaim.NothingToClear
                } else {
                    firestoreInstance = null
                    val deferred = CompletableDeferred<Unit>()
                    firestoreCleanupInFlight = deferred
                    FirestoreCleanupClaim.Acquired(existing, deferred)
                }
            }
        }

    private suspend fun terminateAndClear(instance: FirebaseFirestore) {
        val customTerminate = overrides.terminateAndClearFirestore
        if (customTerminate != null) {
            customTerminate(instance)
        } else {
            instance.terminate().await()
            instance.clearPersistence().await()
        }
    }

    /**
     * Terminates the active Firestore instance and wipes its persistent SQLite local cache so
     * signed-out user data and pending writes are never left on disk across accounts.
     */
    suspend fun clearFirestorePersistence() {
        overrides.clearFirestorePersistence?.let { customClear ->
            withContext(NonCancellable) { customClear() }
            return
        }
        while (true) {
            when (val claim = claimFirestoreCleanup()) {
                FirestoreCleanupClaim.NothingToClear -> {
                    return
                }

                is FirestoreCleanupClaim.AwaitInFlight -> {
                    claim.deferred.await()
                }

                is FirestoreCleanupClaim.Acquired -> {
                    withContext(NonCancellable) {
                        try {
                            terminateAndClear(claim.instance)
                        } finally {
                            synchronized(firestoreLock) {
                                firestoreCleanupInFlight = null
                            }
                            claim.completion.complete(Unit)
                        }
                    }
                    return
                }
            }
        }
    }

    val buildMonthFeedUseCase: BuildMonthFeedUseCase = BuildMonthFeedUseCase()
    val evaluateReflectionStatusUseCase: EvaluateReflectionStatusUseCase = EvaluateReflectionStatusUseCase()
    val buildRolloverQueueUseCase: BuildRolloverQueueUseCase = BuildRolloverQueueUseCase()
    val buildArchiveUseCase: BuildArchiveUseCase = BuildArchiveUseCase()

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

    private val _accountDeletedConfirmation = MutableStateFlow(false)
    val accountDeletedConfirmation: StateFlow<Boolean> = _accountDeletedConfirmation.asStateFlow()

    fun markAccountDeleted() {
        _accountDeletedConfirmation.value = true
    }

    fun dismissAccountDeletedConfirmation() {
        _accountDeletedConfirmation.value = false
    }

    private val sessionLock = Any()
    private var currentSession: ActiveUserSession? = null

    fun activeSession(userId: String): ActiveUserSession =
        synchronized(sessionLock) {
            val existing = currentSession
            if (existing != null && existing.userId == userId) {
                return existing
            }
            existing?.clear()
            val store = ViewModelStore()
            val owner =
                object : ViewModelStoreOwner {
                    override val viewModelStore: ViewModelStore = store
                }
            ActiveUserSession(
                userId = userId,
                scope = UserSessionScope(userId),
                viewModelStoreOwner = owner,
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
            clearRolloverDraft = { userId -> userScope(userId).rolloverDraftRepository.clearDraft() },
            clearQuickCaptureDraft = { userId -> userScope(userId).quickCaptureDraftRepository.clearDraft() },
            clearActiveSession = ::clearActiveSession,
            clearFirestorePersistence = ::clearFirestorePersistence,
            onAccountTransition = { newUserId -> reflectionWidgetCoordinator.onAuthTransition(newUserId) },
            onCleanupStateChanged = onCleanupStateChanged,
        )

    private fun taskRepositoryForUser(userId: String): TaskRepository =
        synchronized(sessionLock) {
            currentSession?.takeIf { it.userId == userId }?.scope?.taskRepository
        } ?: userScope(userId).taskRepository

    internal fun reflectionStatusObserverForUser(userId: String): ReflectionStatusObserver {
        val observers =
            buildList {
                add(reflectionWidgetCoordinator.observerForUser(userId))
                addAll(overrides.additionalReflectionStatusObservers)
            }
        return ReflectionStatusObserver { status ->
            observers.forEach { observer -> observer.onReflectionStatusChanged(status) }
        }
    }

    fun userScope(userId: String): UserSessionScope = UserSessionScope(userId)

    /**
     * Authenticated per-user dependency scope owned by [activeSession] so switching accounts
     * or signing out cleanly tears down old ViewModels and Firestore listeners immediately.
     */
    inner class UserSessionScope(
        val userId: String,
    ) {
        private val sessionJob = SupervisorJob()

        internal val sessionCoroutineScope: CoroutineScope by lazy {
            CoroutineScope(sessionJob + Dispatchers.Main.immediate)
        }

        internal val isSigningOut = AtomicBoolean(false)

        private val _accountDeletionState = MutableStateFlow(AccountDeletionUiState())
        val accountDeletionState: StateFlow<AccountDeletionUiState> = _accountDeletionState.asStateFlow()

        internal fun updateAccountDeletionState(state: AccountDeletionUiState) {
            _accountDeletionState.value = state
        }

        internal fun dismissAccountDeletionError() {
            _accountDeletionState.value = _accountDeletionState.value.copy(error = null)
        }

        internal fun clear() {
            sessionJob.cancel()
        }

        val taskRepository: TaskRepository by lazy {
            overrides.taskRepositoryFactory?.invoke(userId)
                ?: FirestoreTaskRepository(
                    db = getOrCreateFirestore(),
                    clockProvider = clockProvider,
                    connectivityRepository = connectivityRepository,
                    scopedUserId = userId,
                    diagnosticReporter = diagnosticReporter,
                )
        }

        val rolloverDraftRepository: RolloverDraftRepository by lazy {
            overrides.rolloverDraftRepositoryFactory?.invoke(userId)
                ?: DataStoreRolloverDraftRepository(
                    context = appContext,
                    userId = userId,
                )
        }

        val quickCaptureDraftRepository: QuickCaptureDraftRepository by lazy {
            overrides.quickCaptureDraftRepositoryFactory?.invoke(userId)
                ?: DataStoreQuickCaptureDraftRepository(
                    context = appContext,
                    userId = userId,
                )
        }

        val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase by lazy {
            ExecuteMonthlyReflectionUseCase(
                taskRepository = taskRepository,
                buildRolloverQueueUseCase = buildRolloverQueueUseCase,
                clockProvider = clockProvider,
                connectivityRepository = connectivityRepository,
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
                    )
                }
            }
        }
    }
}

internal data class SeshatContainerOverrides(
    val clockProvider: ClockProvider? = null,
    val diagnosticReporter: DiagnosticReporter? = null,
    val authController: GoogleCredentialAuthController? = null,
    val preferencesRepository: JournalPreferencesRepository? = null,
    val silentSignInSuppressionStore: SilentSignInSuppressionStore? = null,
    val authSessionRepository: AuthSessionRepository? = null,
    val connectivityRepository: ConnectivityRepository? = null,
    val taskRepositoryFactory: ((String) -> TaskRepository)? = null,
    val rolloverDraftRepositoryFactory: ((String) -> RolloverDraftRepository)? = null,
    val quickCaptureDraftRepositoryFactory: ((String) -> QuickCaptureDraftRepository)? = null,
    val clearFirestorePersistence: (suspend () -> Unit)? = null,
    val firestoreProvider: (() -> FirebaseFirestore)? = null,
    val terminateAndClearFirestore: (suspend (FirebaseFirestore) -> Unit)? = null,
    val widgetSurface: ReflectionWidgetSurface? = null,
    val widgetWorkScheduler: ReflectionWidgetWorkScheduler? = null,
    val additionalReflectionStatusObservers: List<ReflectionStatusObserver> = emptyList(),
)

package net.neoturbine.seshat.app

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.firestore.FirebaseFirestore
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.repository.AndroidConnectivityRepository
import net.neoturbine.seshat.data.repository.DataStorePreferencesRepository
import net.neoturbine.seshat.data.repository.FirebaseAuthSessionRepository
import net.neoturbine.seshat.data.repository.FirestoreTaskRepository
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DefaultDispatcherProvider
import net.neoturbine.seshat.domain.port.DispatcherProvider
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.SystemClockProvider
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildArchiveUseCase
import net.neoturbine.seshat.domain.usecase.BuildMonthFeedUseCase
import net.neoturbine.seshat.domain.usecase.BuildRolloverQueueUseCase
import net.neoturbine.seshat.domain.usecase.ExecuteMonthlyReflectionUseCase
import net.neoturbine.seshat.presentation.archive.ArchiveViewModel
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModel
import net.neoturbine.seshat.presentation.settings.SettingsViewModel

/**
 * Process-scoped manual dependency container (Composition Root).
 *
 * Isolates concrete Data adapters (Firestore, Firebase Auth, ConnectivityManager, DataStore)
 * from the Presentation layer so Presentation depends exclusively on Domain ports and use cases.
 * Local `RoomTaskRepository` remains intact in the Data layer for potential future local/Org-mode adapters.
 */
class SeshatContainer(
    context: Context,
) {
    private val appContext = context.applicationContext

    val clockProvider: ClockProvider = SystemClockProvider()
    val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider()

    private val dataStorePreferencesRepository: DataStorePreferencesRepository by lazy {
        DataStorePreferencesRepository(context = appContext)
    }

    val preferencesRepository: JournalPreferencesRepository
        get() = dataStorePreferencesRepository

    val authSessionRepository: AuthSessionRepository by lazy {
        FirebaseAuthSessionRepository()
    }

    val connectivityRepository: ConnectivityRepository by lazy {
        AndroidConnectivityRepository(context = appContext)
    }

    // CRITICAL: Always initialize Firestore with the provisioned named database ID (never default).
    private val firestore: FirebaseFirestore by lazy {
        val databaseId = appContext.getString(R.string.firestore_database_id)
        FirebaseFirestore.getInstance(databaseId)
    }

    val buildMonthFeedUseCase: BuildMonthFeedUseCase = BuildMonthFeedUseCase()
    val buildRolloverQueueUseCase: BuildRolloverQueueUseCase = BuildRolloverQueueUseCase()
    val buildArchiveUseCase: BuildArchiveUseCase = BuildArchiveUseCase()

    fun userScope(userId: String): UserSessionScope = UserSessionScope(userId)

    /**
     * Authenticated per-user dependency scope created inside `key(uid)` so switching accounts
     * or signing out cleanly tears down old Firestore listeners and ViewModel factories.
     */
    inner class UserSessionScope(
        val userId: String,
    ) {
        val taskRepository: TaskRepository by lazy {
            FirestoreTaskRepository(
                db = firestore,
                clockProvider = clockProvider,
                connectivityRepository = connectivityRepository,
                scopedUserId = userId,
            )
        }

        val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase by lazy {
            ExecuteMonthlyReflectionUseCase(
                taskRepository = taskRepository,
                buildRolloverQueueUseCase = buildRolloverQueueUseCase,
                clockProvider = clockProvider,
            )
        }

        fun journalViewModelFactory(): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(JournalViewModel::class.java)) {
                        "Unsupported ViewModel class: ${modelClass.name}"
                    }
                    return JournalViewModel(
                        taskRepository = taskRepository,
                        buildMonthFeedUseCase = buildMonthFeedUseCase,
                        clockProvider = clockProvider,
                        connectivityRepository = connectivityRepository,
                        dispatcherProvider = dispatcherProvider,
                    ) as T
                }
            }

        fun monthlyReflectionViewModelFactory(): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(MonthlyReflectionViewModel::class.java)) {
                        "Unsupported ViewModel class: ${modelClass.name}"
                    }
                    return MonthlyReflectionViewModel(
                        taskRepository = taskRepository,
                        buildRolloverQueueUseCase = buildRolloverQueueUseCase,
                        executeMonthlyReflectionUseCase = executeMonthlyReflectionUseCase,
                        clockProvider = clockProvider,
                    ) as T
                }
            }

        fun archiveViewModelFactory(): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ArchiveViewModel::class.java)) {
                        "Unsupported ViewModel class: ${modelClass.name}"
                    }
                    return ArchiveViewModel(
                        taskRepository = taskRepository,
                        buildArchiveUseCase = buildArchiveUseCase,
                        clockProvider = clockProvider,
                        dispatcherProvider = dispatcherProvider,
                    ) as T
                }
            }

        fun settingsViewModelFactory(): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                        "Unsupported ViewModel class: ${modelClass.name}"
                    }
                    return SettingsViewModel(
                        preferencesRepository = preferencesRepository,
                        authSessionRepository = authSessionRepository,
                        connectivityRepository = connectivityRepository,
                    ) as T
                }
            }
    }
}

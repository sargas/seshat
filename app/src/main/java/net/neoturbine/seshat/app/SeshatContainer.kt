package net.neoturbine.seshat.app

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import net.neoturbine.seshat.data.local.SeshatDatabase
import net.neoturbine.seshat.data.repository.DataStorePreferencesRepository
import net.neoturbine.seshat.data.repository.RoomTaskRepository
import net.neoturbine.seshat.domain.port.ClockProvider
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
 * Isolates concrete Data adapters (Room, DataStore) from the Presentation layer so
 * Presentation depends exclusively on Domain ports and use cases.
 */
class SeshatContainer(context: Context) {
    private val appContext = context.applicationContext

    val clockProvider: ClockProvider = SystemClockProvider()

    private val database: SeshatDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            SeshatDatabase::class.java,
            SeshatDatabase.DATABASE_NAME
        )
            .addMigrations(SeshatDatabase.MIGRATION_1_2)
            .build()
    }

    private val dataStorePreferencesRepository: DataStorePreferencesRepository by lazy {
        DataStorePreferencesRepository(context = appContext)
    }

    val preferencesRepository: JournalPreferencesRepository
        get() = dataStorePreferencesRepository

    val taskRepository: TaskRepository by lazy {
        RoomTaskRepository(
            taskDao = database.taskDao(),
            clockProvider = clockProvider,
            legacyActiveMonthProvider = dataStorePreferencesRepository::readLegacyActiveYearMonth
        )
    }

    val buildMonthFeedUseCase: BuildMonthFeedUseCase = BuildMonthFeedUseCase()
    val buildRolloverQueueUseCase: BuildRolloverQueueUseCase = BuildRolloverQueueUseCase()
    val buildArchiveUseCase: BuildArchiveUseCase = BuildArchiveUseCase()

    val executeMonthlyReflectionUseCase: ExecuteMonthlyReflectionUseCase by lazy {
        ExecuteMonthlyReflectionUseCase(
            taskRepository = taskRepository,
            buildRolloverQueueUseCase = buildRolloverQueueUseCase,
            clockProvider = clockProvider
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
                    clockProvider = clockProvider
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
                    clockProvider = clockProvider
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
                    clockProvider = clockProvider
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
                    taskRepository = taskRepository
                ) as T
            }
        }
}

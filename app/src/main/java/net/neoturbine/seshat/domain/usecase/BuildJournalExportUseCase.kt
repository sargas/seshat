package net.neoturbine.seshat.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.domain.model.JournalExportResult
import net.neoturbine.seshat.domain.model.JournalExportSnapshot
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalExportSerializer
import net.neoturbine.seshat.domain.port.TaskRepository

/**
 * Fetches server-confirmed cloud journal data, sorts entries chronologically, and encodes a
 * portable JSON export payload off the main thread.
 */
class BuildJournalExportUseCase(
    private val taskRepository: TaskRepository,
    private val authSessionRepository: AuthSessionRepository,
    private val connectivityRepository: ConnectivityRepository,
    private val clockProvider: ClockProvider,
    private val serializer: JournalExportSerializer,
    private val encodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend operator fun invoke(): JournalExportResult {
        if (connectivityRepository.isCurrentlyOffline()) {
            return JournalExportResult.Offline
        }
        val account = authSessionRepository.currentAccount() ?: return JournalExportResult.Failure

        val data =
            try {
                taskRepository.fetchJournalExportData()
            } catch (_: TimeoutCancellationException) {
                return failureOrOffline()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return failureOrOffline()
            }

        return withContext(encodeDispatcher) {
            val snapshot =
                JournalExportSnapshot(
                    exportedAt = clockProvider.now(),
                    account = account,
                    journalMeta = data.journalMeta,
                    tasks = data.tasks.sortedWith(ExportTaskComparator),
                    archivedMonths = data.archivedMonths.distinct().sorted(),
                )
            JournalExportResult.Success(
                suggestedFileName = "seshat-journal-${clockProvider.today()}.json",
                jsonContent = serializer.encodeJson(snapshot),
            )
        }
    }

    private fun failureOrOffline(): JournalExportResult =
        if (connectivityRepository.isCurrentlyOffline()) {
            JournalExportResult.Offline
        } else {
            JournalExportResult.Failure
        }
}

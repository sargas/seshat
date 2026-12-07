package net.neoturbine.seshat.presentation.journal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository

/**
 * Manages live Quick Capture text and quiet debounced local persistence via
 * [QuickCaptureDraftRepository], keeping draft state isolated from [JournalUiState].
 */
internal class QuickCaptureDraftController(
    private val scope: CoroutineScope,
    private val draftRepository: QuickCaptureDraftRepository?,
) {
    private val _captureText = MutableStateFlow("")
    val captureText: StateFlow<String> = _captureText.asStateFlow()

    private val writeMutex = Mutex()
    private var pendingSaveJob: Job? = null
    private var lastPersistedDraft: String? = null

    @Volatile
    private var hasUserEdited: Boolean = false

    init {
        restoreDraft()
    }

    fun onTextChanged(value: String) {
        hasUserEdited = true
        _captureText.value = value.take(Task.MAX_TITLE_LENGTH)
        scheduleDebouncedSave()
    }

    fun consumeForSubmit(): String? {
        val trimmed = _captureText.value.trim().take(Task.MAX_TITLE_LENGTH)
        if (trimmed.isEmpty()) return null
        hasUserEdited = true
        cancelPendingSave()
        _captureText.value = ""
        return trimmed
    }

    suspend fun onSubmitFinished(
        submittedText: String,
        succeeded: Boolean,
    ) {
        if (!succeeded && _captureText.value.isEmpty()) {
            _captureText.value = submittedText
        }
        persistLatestDraft()
    }

    fun flushPendingDraft() {
        if (draftRepository == null) return
        if (pendingSaveJob?.isActive != true) return
        cancelPendingSave()
        scope.launch {
            persistLatestDraft()
        }
    }

    private fun restoreDraft() {
        val repo = draftRepository ?: return
        scope.launch {
            val restored =
                try {
                    repo
                        .getDraft()
                        .take(Task.MAX_TITLE_LENGTH)
                        .takeUnless { it.isBlank() }
                        .orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@launch
                }
            writeMutex.withLock {
                if (lastPersistedDraft == null) {
                    lastPersistedDraft = restored
                }
                if (!hasUserEdited && restored.isNotEmpty()) {
                    _captureText.value = restored
                }
            }
        }
    }

    private fun scheduleDebouncedSave() {
        if (draftRepository == null) return
        cancelPendingSave()
        pendingSaveJob =
            scope.launch {
                delay(DRAFT_DEBOUNCE_MILLIS)
                persistLatestDraft()
            }
    }

    private fun cancelPendingSave() {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
    }

    private suspend fun persistLatestDraft() {
        val repo = draftRepository ?: return
        withContext(NonCancellable) {
            writeMutex.withLock {
                val latest = _captureText.value.take(Task.MAX_TITLE_LENGTH)
                val normalized = latest.takeUnless { it.isBlank() }.orEmpty()
                if (normalized == lastPersistedDraft) return@withLock
                try {
                    if (normalized.isEmpty()) {
                        repo.clearDraft()
                    } else {
                        repo.saveDraft(normalized)
                    }
                    lastPersistedDraft = normalized
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Ephemeral local draft persistence never blocks or disrupts Quick Capture UX.
                }
            }
        }
    }

    internal companion object {
        const val DRAFT_DEBOUNCE_MILLIS = 200L
    }
}

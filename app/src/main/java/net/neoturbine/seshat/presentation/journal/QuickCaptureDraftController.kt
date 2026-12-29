package net.neoturbine.seshat.presentation.journal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.presentation.DebouncedDraftWriter
import net.neoturbine.seshat.presentation.runDraftIo

/**
 * Manages live Quick Capture text and quiet debounced local persistence via
 * [UserDraftsRepository], keeping draft state isolated from [JournalUiState].
 */
internal class QuickCaptureDraftController(
    private val scope: CoroutineScope,
    private val userDraftsRepository: UserDraftsRepository,
) {
    private val _captureText = MutableStateFlow("")
    val captureText: StateFlow<String> = _captureText.asStateFlow()

    private var lastPersistedDraft: String? = null

    @Volatile
    private var hasUserEdited: Boolean = false

    private val writer = DebouncedDraftWriter(scope = scope, onPersistLocked = ::persistLatestDraftLocked)

    init {
        restoreDraft()
    }

    fun onTextChanged(value: String) {
        hasUserEdited = true
        _captureText.value = value.take(Task.MAX_TITLE_LENGTH)
        writer.scheduleSave()
    }

    fun consumeForSubmit(): String? {
        val trimmed = _captureText.value.trim().take(Task.MAX_TITLE_LENGTH)
        if (trimmed.isEmpty()) return null
        hasUserEdited = true
        writer.cancelPending()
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
        writer.persistNow()
    }

    fun flushPendingDraft() {
        writer.flush()
    }

    private fun restoreDraft() {
        scope.launch {
            val restored =
                runDraftIo<String?>(fallback = null) {
                    userDraftsRepository
                        .getQuickCaptureDraft()
                        .take(Task.MAX_TITLE_LENGTH)
                        .takeUnless { it.isBlank() }
                        .orEmpty()
                } ?: return@launch
            writer.withWriteLock {
                if (lastPersistedDraft == null) {
                    lastPersistedDraft = restored
                }
                if (!hasUserEdited && restored.isNotEmpty()) {
                    _captureText.value = restored
                }
            }
        }
    }

    private suspend fun persistLatestDraftLocked() {
        val normalized =
            _captureText.value
                .take(Task.MAX_TITLE_LENGTH)
                .takeUnless { it.isBlank() }
                .orEmpty()
        if (normalized == lastPersistedDraft) return
        runDraftIo {
            if (normalized.isEmpty()) {
                userDraftsRepository.clearQuickCaptureDraft()
            } else {
                userDraftsRepository.saveQuickCaptureDraft(normalized)
            }
            lastPersistedDraft = normalized
        }
    }
}

package net.neoturbine.seshat.presentation.journal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.port.QuickCaptureDraftRepository
import net.neoturbine.seshat.presentation.DebouncedDraftSaver
import net.neoturbine.seshat.presentation.runDraftIo

/**
 * Manages live Quick Capture text and quiet debounced local persistence via
 * [QuickCaptureDraftRepository], keeping draft state isolated from [JournalUiState].
 */
internal class QuickCaptureDraftController(
    private val scope: CoroutineScope,
    private val draftRepository: QuickCaptureDraftRepository,
) {
    private val _captureText = MutableStateFlow("")
    val captureText: StateFlow<String> = _captureText.asStateFlow()

    @Volatile
    private var hasUserEdited: Boolean = false

    private val draftSaver =
        DebouncedDraftSaver(
            scope = scope,
            readLatest = {
                _captureText.value
                    .take(Task.MAX_TITLE_LENGTH)
                    .takeUnless { it.isBlank() }
                    .orEmpty()
            },
            persist = draftRepository::saveDraft,
            clearStore = draftRepository::clearDraft,
            isEmpty = String::isEmpty,
            emptyValue = "",
            deduplicateWrites = true,
        )

    init {
        restoreDraft()
    }

    fun onTextChanged(value: String) {
        hasUserEdited = true
        _captureText.value = value.take(Task.MAX_TITLE_LENGTH)
        draftSaver.scheduleSave()
    }

    fun consumeForSubmit(): String? {
        val trimmed = _captureText.value.trim().take(Task.MAX_TITLE_LENGTH)
        if (trimmed.isEmpty()) return null
        hasUserEdited = true
        draftSaver.cancelPending()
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
        draftSaver.saveNow()
    }

    fun flushPendingDraft() {
        draftSaver.flush()
    }

    private fun restoreDraft() {
        scope.launch {
            val restored =
                runDraftIo<String?>(fallback = null) {
                    draftRepository
                        .getDraft()
                        .take(Task.MAX_TITLE_LENGTH)
                        .takeUnless { it.isBlank() }
                        .orEmpty()
                } ?: return@launch
            draftSaver.seedRestored(restored) {
                if (!hasUserEdited && restored.isNotEmpty()) {
                    _captureText.value = restored
                }
            }
        }
    }
}

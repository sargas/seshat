package net.neoturbine.seshat.presentation.rollover

import kotlinx.coroutines.CoroutineScope
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.domain.port.UserDraftsRepository
import net.neoturbine.seshat.presentation.DebouncedDraftWriter
import net.neoturbine.seshat.presentation.runDraftIo

/**
 * Coordinates local persistence of Monthly Reflection triage drafts with write deduplication
 * and lifecycle-safe locking via [DebouncedDraftWriter].
 */
internal class RolloverDraftController(
    scope: CoroutineScope,
    private val userDraftsRepository: UserDraftsRepository,
    private val readCurrentItems: () -> List<RolloverTriageItem>,
) {
    private val writer =
        DebouncedDraftWriter(
            scope = scope,
            onPersistLocked = ::persistLatestDraftLocked,
            initialLocked = true,
        )

    private var lastPersistedDraft: RolloverDraft? = null

    suspend fun loadDraftForMerge(inMemoryItems: List<RolloverTriageItem>?): RolloverDraft {
        if (inMemoryItems != null) {
            return buildDraftFromItems(inMemoryItems)
        }
        val loaded = runDraftIo<RolloverDraft?>(fallback = null) { userDraftsRepository.getRolloverDraft() }
        if (loaded != null) {
            writer.runSerialized {
                lastPersistedDraft = loaded
            }
        }
        return loaded ?: RolloverDraft.EMPTY
    }

    suspend fun unlockAfterLoad(persistIfChanged: Boolean) {
        writer.unlockAndRun()
        if (persistIfChanged) {
            writer.persistNow()
        }
    }

    fun saveNow() {
        writer.launchSaveNow()
    }

    fun scheduleSave() {
        writer.scheduleSave()
    }

    fun flush() {
        writer.flush()
    }

    fun cancelPending() {
        writer.cancelPending()
    }

    suspend fun persistNow() {
        writer.persistNow()
    }

    suspend fun clearAfterCompletion() {
        writer.lockAndRun {
            if (lastPersistedDraft == RolloverDraft.EMPTY) return@lockAndRun
            runDraftIo {
                userDraftsRepository.clearRolloverDraft()
                lastPersistedDraft = RolloverDraft.EMPTY
            }
        }
    }

    private suspend fun persistLatestDraftLocked() {
        val draft = buildDraftFromItems(readCurrentItems())
        if (draft == lastPersistedDraft) return
        runDraftIo {
            if (draft.isEmpty) {
                userDraftsRepository.clearRolloverDraft()
            } else {
                userDraftsRepository.saveRolloverDraft(draft)
            }
            lastPersistedDraft = draft
        }
    }

    companion object {
        fun buildDraftFromItems(items: List<RolloverTriageItem>): RolloverDraft {
            val entries =
                buildMap {
                    items.forEach { item -> item.toDomainDecision()?.let { put(item.task.id, it) } }
                }
            return if (entries.isEmpty()) RolloverDraft.EMPTY else RolloverDraft(entries = entries)
        }
    }
}

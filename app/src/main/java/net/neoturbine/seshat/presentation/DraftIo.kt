package net.neoturbine.seshat.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Executes an ephemeral local draft I/O operation, quietly returning [fallback] on [IOException]
 * while rethrowing [CancellationException] and unexpected runtime errors.
 */
internal inline fun <T> runDraftIo(
    fallback: T,
    block: () -> T,
): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        fallback
    }

internal inline fun runDraftIo(block: () -> Unit) {
    runDraftIo(fallback = Unit, block = block)
}

/**
 * Minimal serialized, debounced writer shared by Quick Capture and Monthly Reflection drafts.
 */
internal class DebouncedDraftWriter(
    private val scope: CoroutineScope,
    private val onPersistLocked: suspend () -> Unit,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    initialLocked: Boolean = false,
) {
    private val writeMutex = Mutex()
    private var pendingSaveJob: Job? = null

    @Volatile
    private var writesLocked: Boolean = initialLocked

    fun scheduleSave() {
        if (writesLocked) return
        cancelPending()
        pendingSaveJob =
            scope.launch {
                delay(debounceMillis)
                persistIfUnlocked()
            }
    }

    fun launchSaveNow() {
        if (writesLocked) return
        cancelPending()
        scope.launch { persistIfUnlocked() }
    }

    fun flush() {
        if (writesLocked || pendingSaveJob?.isActive != true) return
        launchSaveNow()
    }

    fun cancelPending() {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
    }

    suspend fun persistNow() {
        cancelPending()
        persistIfUnlocked()
    }

    suspend fun runSerialized(block: suspend () -> Unit) {
        withContext(NonCancellable) {
            writeMutex.withLock { block() }
        }
    }

    suspend fun lockAndRun(block: suspend () -> Unit) {
        cancelPending()
        runSerialized {
            writesLocked = true
            block()
        }
    }

    suspend fun unlockAndRun(block: suspend () -> Unit = {}) {
        runSerialized {
            writesLocked = false
            block()
        }
    }

    private suspend fun persistIfUnlocked() {
        runSerialized {
            if (!writesLocked) {
                onPersistLocked()
            }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 200L
    }
}

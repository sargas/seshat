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
) {
    private val writeMutex = Mutex()
    private var pendingSaveJob: Job? = null

    fun scheduleSave() {
        cancelPending()
        pendingSaveJob =
            scope.launch {
                delay(debounceMillis)
                withWriteLock { onPersistLocked() }
            }
    }

    fun launchSaveNow() {
        cancelPending()
        scope.launch { withWriteLock { onPersistLocked() } }
    }

    fun flush() {
        if (pendingSaveJob?.isActive != true) return
        launchSaveNow()
    }

    fun cancelPending() {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
    }

    suspend fun persistNow() {
        cancelPending()
        withWriteLock { onPersistLocked() }
    }

    suspend fun withWriteLock(block: suspend () -> Unit) {
        withContext(NonCancellable) {
            writeMutex.withLock { block() }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 200L
    }
}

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
 * Serialized, debounced local draft persister shared by Quick Capture and Monthly Reflection.
 *
 * Guarantees serialized writes under [Mutex], survives ViewModel cancellation via [NonCancellable],
 * absorbs transient [IOException]s quietly through [runDraftIo], and supports optional write
 * deduplication ([deduplicateWrites]) and completion write-locking ([clear] with `lockWrites = true`).
 */
internal class DebouncedDraftSaver<T>(
    private val scope: CoroutineScope,
    private val readLatest: () -> T,
    private val persist: suspend (T) -> Unit,
    private val clearStore: suspend () -> Unit,
    private val isEmpty: (T) -> Boolean,
    private val emptyValue: T,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    private val deduplicateWrites: Boolean = false,
) {
    private val writeMutex = Mutex()
    private var pendingSaveJob: Job? = null
    private var hasPersisted: Boolean = false
    private var lastPersisted: T = emptyValue

    @Volatile
    private var isLocked: Boolean = false

    fun scheduleSave() {
        if (isLocked) return
        cancelPending()
        pendingSaveJob =
            scope.launch {
                delay(debounceMillis)
                persistCurrent()
            }
    }

    fun launchSaveNow() {
        if (isLocked) return
        cancelPending()
        scope.launch {
            persistCurrent()
        }
    }

    suspend fun saveNow() {
        cancelPending()
        persistCurrent()
    }

    fun flush() {
        if (isLocked || pendingSaveJob?.isActive != true) return
        cancelPending()
        scope.launch {
            persistCurrent()
        }
    }

    fun cancelPending() {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
    }

    suspend fun clear(lockWrites: Boolean = false) {
        cancelPending()
        withContext(NonCancellable) {
            writeMutex.withLock {
                if (lockWrites) {
                    isLocked = true
                }
                runDraftIo {
                    clearStore()
                    lastPersisted = emptyValue
                    hasPersisted = true
                }
            }
        }
    }

    fun unlock() {
        isLocked = false
    }

    suspend fun seedRestored(
        value: T,
        onSeededLocked: () -> Unit,
    ) {
        writeMutex.withLock {
            if (!hasPersisted) {
                lastPersisted = value
                hasPersisted = true
            }
            onSeededLocked()
        }
    }

    private suspend fun persistCurrent() {
        withContext(NonCancellable) {
            writeMutex.withLock {
                if (isLocked) return@withLock
                val latest = readLatest()
                if (deduplicateWrites && hasPersisted && latest == lastPersisted) return@withLock
                runDraftIo {
                    if (isEmpty(latest)) {
                        clearStore()
                    } else {
                        persist(latest)
                    }
                    lastPersisted = latest
                    hasPersisted = true
                }
            }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 200L
    }
}

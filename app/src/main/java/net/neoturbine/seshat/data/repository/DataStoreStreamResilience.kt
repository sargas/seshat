package net.neoturbine.seshat.data.repository

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

private const val INITIAL_RETRY_DELAY_MILLIS = 250L
private const val MAX_RETRY_DELAY_MILLIS = 5_000L
private const val MAX_BACKOFF_EXPONENT = 4

/**
 * Recovers from transient [IOException]s on a DataStore stream by immediately emitting a fallback
 * default value (so callers and `.first()` readers never stall) and resubscribing with bounded
 * exponential backoff instead of permanently terminating the stream.
 */
internal fun <T> Flow<T>.recoverFromTransientIo(
    defaultValue: () -> T,
    retryDelayMillis: (attempt: Long) -> Long = ::defaultDataStoreRetryDelayMillis,
): Flow<T> =
    retryWhen { cause, attempt ->
        if (cause is IOException) {
            emit(defaultValue())
            delay(retryDelayMillis(attempt))
            true
        } else {
            false
        }
    }

internal fun defaultDataStoreRetryDelayMillis(attempt: Long): Long {
    val shift = attempt.coerceIn(0L, MAX_BACKOFF_EXPONENT.toLong()).toInt()
    return (INITIAL_RETRY_DELAY_MILLIS shl shift).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
}

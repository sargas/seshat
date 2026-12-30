package net.neoturbine.seshat.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.updateAndGet

@OptIn(ExperimentalCoroutinesApi::class)
internal class RetryableSharedStream<T>(
    scope: CoroutineScope,
    started: SharingStarted = SharingStarted.WhileSubscribed(5_000),
    source: () -> Flow<T>,
) {
    private val attempt = MutableStateFlow(0L)

    private val shared =
        attempt
            .flatMapLatest { currentAttempt ->
                source()
                    .map { currentAttempt to Result.success(it) }
                    .catch { error ->
                        if (error is CancellationException) throw error
                        emit(currentAttempt to Result.failure(error))
                    }
            }.shareIn(
                scope = scope,
                started = started,
                replay = 1,
            )

    val values: Flow<Result<T>> =
        shared
            .filter { (emittedAttempt, _) -> emittedAttempt >= attempt.value }
            .map { (_, result) -> result }

    fun retry(): Long = attempt.updateAndGet { it + 1L }

    suspend fun awaitLatest(retryIfFailed: Boolean = false): T {
        val cached = shared.replayCache.firstOrNull()
        val requiredAttempt =
            if (retryIfFailed && cached?.second?.isFailure == true) {
                attempt.updateAndGet { current ->
                    if (current == cached.first) current + 1L else current
                }
            } else {
                attempt.value
            }
        return shared
            .first { (emittedAttempt, _) -> emittedAttempt >= requiredAttempt }
            .second
            .getOrThrow()
    }
}

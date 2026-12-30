package net.neoturbine.seshat.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class RetryableSharedStreamTest {
    @Test
    fun `shares one upstream subscription recovers on retry and filters stale failed replay`() =
        runTest {
            var subscriptions = 0
            val attempt2Flow = MutableSharedFlow<String>(replay = 0)
            val stream =
                RetryableSharedStream(
                    scope = backgroundScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                ) {
                    subscriptions += 1
                    when (subscriptions) {
                        1 -> flow { throw IOException("boom") }
                        else -> attempt2Flow
                    }
                }

            val firstCollector = mutableListOf<Result<String>>()
            backgroundScope.launch { stream.values.collect { firstCollector += it } }
            runCurrent()
            assertEquals(1, subscriptions)
            assertTrue(firstCollector.single().isFailure)

            // Retry before a second collector attaches: second collector must NOT receive stale attempt-0 failure
            stream.retry()
            val secondCollector = mutableListOf<Result<String>>()
            backgroundScope.launch { stream.values.collect { secondCollector += it } }
            runCurrent()
            assertEquals(2, subscriptions)
            assertTrue(secondCollector.isEmpty())

            attempt2Flow.emit("recovered")
            runCurrent()
            assertEquals(listOf(Result.success("recovered")), secondCollector)
            assertEquals(Result.success("recovered"), firstCollector.last())
        }

    @Test
    fun `awaitLatest reuses cached value propagates failure unless retryIfFailed is true and rethrows cancellation`() =
        runTest {
            var attempt = 0
            val stream =
                RetryableSharedStream(
                    scope = backgroundScope,
                    started = SharingStarted.Eagerly,
                ) {
                    attempt += 1
                    flow {
                        if (attempt == 1) throw IOException("first failed")
                        emit("value-$attempt")
                    }
                }
            runCurrent()

            // Without retryIfFailed, rethrows cached failure without re-subscribing
            var threwIo = false
            try {
                stream.awaitLatest(retryIfFailed = false)
            } catch (_: IOException) {
                threwIo = true
            }
            assertTrue(threwIo)
            assertEquals(1, attempt)

            // With retryIfFailed, retries once and returns new value; subsequent awaitLatest reuses cache
            assertEquals("value-2", stream.awaitLatest(retryIfFailed = true))
            assertEquals("value-2", stream.awaitLatest(retryIfFailed = false))
            assertEquals(2, attempt)

            // CancellationException from upstream is never swallowed as Result.failure
            var cancelSubscriptions = 0
            val cancellingStream =
                RetryableSharedStream<String>(
                    scope = backgroundScope,
                    started = SharingStarted.WhileSubscribed(),
                ) {
                    cancelSubscriptions += 1
                    flow { throw CancellationException("cancelled upstream") }
                }
            val emitted = mutableListOf<Result<String>>()
            val job = backgroundScope.launch { cancellingStream.values.collect { emitted += it } }
            runCurrent()
            assertEquals(1, cancelSubscriptions)
            assertTrue(emitted.isEmpty())
            job.cancel()
        }

    @Test
    fun `concurrent awaitLatest with retryIfFailed triggers only one upstream retry`() =
        runTest {
            var subscriptions = 0
            val recoveredFlow = MutableSharedFlow<String>(replay = 0)
            val stream =
                RetryableSharedStream(
                    scope = backgroundScope,
                    started = SharingStarted.Eagerly,
                ) {
                    subscriptions += 1
                    when (subscriptions) {
                        1 -> flow { throw IOException("initial failure") }
                        else -> recoveredFlow
                    }
                }
            runCurrent()
            assertEquals(1, subscriptions)

            val first = async { stream.awaitLatest(retryIfFailed = true) }
            val second = async { stream.awaitLatest(retryIfFailed = true) }
            runCurrent()
            assertEquals(2, subscriptions)

            recoveredFlow.emit("shared-recovery")
            runCurrent()
            assertEquals("shared-recovery", first.await())
            assertEquals("shared-recovery", second.await())
            assertEquals(2, subscriptions)
        }
}

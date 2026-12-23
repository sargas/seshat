package net.neoturbine.seshat.app

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreInstanceManagerTest {
    @Test
    fun `getOrCreate caches single instance until clearPersistence runs`() =
        runTest {
            val first = mock(FirebaseFirestore::class.java)
            val second = mock(FirebaseFirestore::class.java)
            val provided = ArrayDeque(listOf(first, second))
            var providerCalls = 0
            val terminated = mutableListOf<FirebaseFirestore>()

            val manager =
                DefaultFirestoreInstanceManager(
                    firestoreProvider = {
                        providerCalls++
                        provided.removeFirst()
                    },
                    terminateAndClear = { instance -> terminated += instance },
                )

            assertSame(first, manager.getOrCreate())
            assertSame(first, manager.getOrCreate())
            assertEquals(1, providerCalls)

            manager.clearPersistence()
            assertEquals(listOf(first), terminated)

            assertSame(second, manager.getOrCreate())
            assertEquals(2, providerCalls)
        }

    @Test
    fun `clearPersistence is a no-op when no instance has been created`() =
        runTest {
            var providerCalls = 0
            var terminateCalls = 0
            val manager =
                DefaultFirestoreInstanceManager(
                    firestoreProvider = {
                        providerCalls++
                        mock(FirebaseFirestore::class.java)
                    },
                    terminateAndClear = { terminateCalls++ },
                )

            manager.clearPersistence()

            assertEquals(0, providerCalls)
            assertEquals(0, terminateCalls)
        }

    @Test
    fun `clearPersistence blocks getOrCreate until termination finishes and acquires fresh instance afterward`() =
        runTest {
            val first = mock(FirebaseFirestore::class.java)
            val second = mock(FirebaseFirestore::class.java)
            val provided = ArrayDeque(listOf(first, second))
            var providerCalls = 0
            val terminateStarted = CompletableDeferred<FirebaseFirestore>()
            val allowTerminateFinish = CompletableDeferred<Unit>()

            val manager =
                DefaultFirestoreInstanceManager(
                    firestoreProvider = {
                        providerCalls++
                        provided.removeFirst()
                    },
                    terminateAndClear = { instance ->
                        terminateStarted.complete(instance)
                        allowTerminateFinish.await()
                    },
                )

            assertSame(first, manager.getOrCreate())
            assertEquals(1, providerCalls)

            val cleanupJob = launch { manager.clearPersistence() }
            runCurrent()
            assertSame(first, terminateStarted.await())

            try {
                manager.getOrCreate()
                fail("Expected IllegalStateException while Firestore cleanup is in flight")
            } catch (_: IllegalStateException) {
                // Expected
            }
            assertEquals(1, providerCalls)

            allowTerminateFinish.complete(Unit)
            advanceUntilIdle()
            cleanupJob.join()

            assertSame(second, manager.getOrCreate())
            assertEquals(2, providerCalls)
        }

    @Test
    fun `concurrent clearPersistence awaits in-flight cleanup without double termination`() =
        runTest {
            val first = mock(FirebaseFirestore::class.java)
            val terminateStarted = CompletableDeferred<Unit>()
            val allowTerminateFinish = CompletableDeferred<Unit>()
            var terminateCalls = 0

            val manager =
                DefaultFirestoreInstanceManager(
                    firestoreProvider = { first },
                    terminateAndClear = {
                        terminateCalls++
                        terminateStarted.complete(Unit)
                        allowTerminateFinish.await()
                    },
                )

            manager.getOrCreate()

            val firstCleanup = launch { manager.clearPersistence() }
            runCurrent()
            terminateStarted.await()

            var secondCompleted = false
            val secondCleanup =
                launch {
                    manager.clearPersistence()
                    secondCompleted = true
                }
            runCurrent()
            assertEquals(1, terminateCalls)
            assertTrue(!secondCompleted)

            allowTerminateFinish.complete(Unit)
            advanceUntilIdle()
            firstCleanup.join()
            secondCleanup.join()

            assertTrue(secondCompleted)
            assertEquals(1, terminateCalls)
        }

    @Test
    fun `clearPersistence resets in-flight state and unblocks waiters when terminateAndClear throws`() =
        runTest {
            val first = mock(FirebaseFirestore::class.java)
            val second = mock(FirebaseFirestore::class.java)
            val provided = ArrayDeque(listOf(first, second))
            val terminateStarted = CompletableDeferred<Unit>()
            val allowTerminateThrow = CompletableDeferred<Unit>()

            val manager =
                DefaultFirestoreInstanceManager(
                    firestoreProvider = { provided.removeFirst() },
                    terminateAndClear = {
                        terminateStarted.complete(Unit)
                        allowTerminateThrow.await()
                        throw IllegalStateException("Simulated terminate failure")
                    },
                )

            manager.getOrCreate()

            var firstFailure: Throwable? = null
            val firstCleanup =
                launch {
                    firstFailure = runCatching { manager.clearPersistence() }.exceptionOrNull()
                }
            runCurrent()
            terminateStarted.await()

            var secondCompleted = false
            val secondCleanup =
                launch {
                    manager.clearPersistence()
                    secondCompleted = true
                }
            runCurrent()

            allowTerminateThrow.complete(Unit)
            advanceUntilIdle()
            firstCleanup.join()
            secondCleanup.join()

            assertTrue(firstFailure is IllegalStateException)
            assertTrue(secondCompleted)
            assertSame(second, manager.getOrCreate())
        }
}

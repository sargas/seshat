package net.neoturbine.seshat.presentation

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DebouncedDraftSaverTest {
    @Test
    fun `scheduleSave coalesces rapid edits and flushes only when a save is pending`() =
        runTest {
            var latest = ""
            val savedValues = mutableListOf<String>()
            var clearCalls = 0
            val saver =
                DebouncedDraftSaver(
                    scope = this,
                    readLatest = { latest },
                    persist = { savedValues += it },
                    clearStore = { clearCalls++ },
                    isEmpty = String::isEmpty,
                    emptyValue = "",
                )

            // Flushing when nothing is scheduled is a no-op
            saver.flush()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), savedValues)

            latest = "First"
            saver.scheduleSave()
            advanceTimeBy(100L)
            latest = "Second"
            saver.scheduleSave()
            assertEquals(emptyList<String>(), savedValues)

            // Flushing while debounce timer is pending persists immediately
            saver.flush()
            advanceUntilIdle()
            assertEquals(listOf("Second"), savedValues)
            assertEquals(0, clearCalls)

            // A subsequent debounced edit persists automatically once the debounce window elapses
            latest = "Third"
            saver.scheduleSave()
            advanceTimeBy(DebouncedDraftSaver.DEFAULT_DEBOUNCE_MILLIS - 1L)
            assertEquals(listOf("Second"), savedValues)
            advanceUntilIdle()
            assertEquals(listOf("Second", "Third"), savedValues)
        }

    @Test
    fun `deduplicateWrites skips identical saves after seedRestored and routes empty values to clearStore`() =
        runTest {
            var latest = "Saved on disk"
            var saveCalls = 0
            var clearCalls = 0
            val saver =
                DebouncedDraftSaver(
                    scope = this,
                    readLatest = { latest },
                    persist = { saveCalls++ },
                    clearStore = { clearCalls++ },
                    isEmpty = String::isEmpty,
                    emptyValue = "",
                    deduplicateWrites = true,
                )

            saver.seedRestored("Saved on disk") {}
            saver.saveNow()
            assertEquals(0, saveCalls)
            assertEquals(0, clearCalls)

            latest = "Updated"
            saver.saveNow()
            assertEquals(1, saveCalls)

            latest = ""
            saver.saveNow()
            assertEquals(1, clearCalls)

            // Repeat empty save is deduplicated
            saver.saveNow()
            assertEquals(1, clearCalls)
        }

    @Test
    fun `clear with lockWrites blocks subsequent saves until unlock is called`() =
        runTest {
            var latest = "Draft"
            val savedValues = mutableListOf<String>()
            var clearCalls = 0
            val saver =
                DebouncedDraftSaver(
                    scope = this,
                    readLatest = { latest },
                    persist = { savedValues += it },
                    clearStore = { clearCalls++ },
                    isEmpty = String::isEmpty,
                    emptyValue = "",
                )

            saver.scheduleSave()
            saver.clear(lockWrites = true)
            advanceUntilIdle()
            assertEquals(1, clearCalls)
            assertEquals(emptyList<String>(), savedValues)

            // Subsequent writes stay locked out after completion
            latest = "Late edit"
            saver.scheduleSave()
            saver.launchSaveNow()
            saver.saveNow()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), savedValues)

            // Unlocking resumes persistence
            saver.unlock()
            saver.saveNow()
            assertEquals(listOf("Late edit"), savedValues)
        }

    @Test
    fun `absorbs transient IOException quietly while rethrowing RuntimeException`() =
        runTest {
            var failWithIo = true
            var failWithRuntime = false
            val savedValues = mutableListOf<String>()
            val saver =
                DebouncedDraftSaver(
                    scope = this,
                    readLatest = { "Draft" },
                    persist = { value ->
                        if (failWithIo) {
                            failWithIo = false
                            throw IOException("Transient disk error")
                        }
                        if (failWithRuntime) {
                            throw IllegalStateException("Unexpected bug")
                        }
                        savedValues += value
                    },
                    clearStore = {},
                    isEmpty = String::isEmpty,
                    emptyValue = "",
                    deduplicateWrites = true,
                )

            // Transient IOException is absorbed and does not mark the failed value as persisted
            saver.saveNow()
            assertEquals(emptyList<String>(), savedValues)

            // Retry succeeds because failed write was not recorded as lastPersisted
            saver.saveNow()
            assertEquals(listOf("Draft"), savedValues)

            failWithRuntime = true
            assertThrows(IllegalStateException::class.java) {
                runDraftIo { throw IllegalStateException("Unexpected bug") }
            }
        }
}

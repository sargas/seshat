package net.neoturbine.seshat.presentation.rollover

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverDecision
import net.neoturbine.seshat.domain.model.RolloverDraft
import net.neoturbine.seshat.presentation.DebouncedDraftWriter
import net.neoturbine.seshat.testutil.FakeUserDraftsRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class RolloverDraftControllerTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sampleTask = testTask(id = "t-1", title = "Review lease", loggedDate = LocalDate.of(2026, 11, 10))

    @Test
    fun `deduplicates unchanged rollover drafts across disk restore and repeated saves`() =
        runTest {
            val initialDraft = RolloverDraft(mapOf("t-1" to RolloverDecision.CarryOver))
            val draftRepo = FakeUserDraftsRepository(initialRolloverDraft = initialDraft)
            var currentItems =
                listOf(RolloverTriageItem(task = sampleTask, selectedChoice = RolloverDraftChoice.CARRY_OVER))
            val controller = RolloverDraftController(backgroundScope, draftRepo) { currentItems }

            // Writes stay blocked before unlockAfterLoad
            controller.saveNow()
            runCurrent()
            assertEquals(0, draftRepo.rolloverSaveCalls)

            val loaded = controller.loadDraftForMerge(inMemoryItems = null)
            assertEquals(initialDraft, loaded)
            controller.unlockAfterLoad(persistIfChanged = false)

            // Re-saving the exact restored draft performs 0 writes
            controller.saveNow()
            runCurrent()
            assertEquals(0, draftRepo.rolloverSaveCalls)

            // Changing choice writes once; repeating the same choice writes 0 additional times
            currentItems = listOf(RolloverTriageItem(task = sampleTask, selectedChoice = RolloverDraftChoice.MARK_DONE))
            controller.saveNow()
            runCurrent()
            assertEquals(1, draftRepo.rolloverSaveCalls)
            assertEquals(RolloverDecision.MarkDone, draftRepo.currentRolloverDraft.entries["t-1"])

            controller.saveNow()
            controller.persistNow()
            runCurrent()
            assertEquals(1, draftRepo.rolloverSaveCalls)
        }

    @Test
    fun `failed read does not skip later clear and failed write does not poison dedup state`() =
        runTest {
            val staleDiskDraft = RolloverDraft(mapOf("t-1" to RolloverDecision.CarryOver))
            val draftRepo =
                FakeUserDraftsRepository(initialRolloverDraft = staleDiskDraft).apply {
                    failNextRolloverRead = true
                }
            var currentItems = listOf(RolloverTriageItem(task = sampleTask, selectedChoice = null))
            val controller = RolloverDraftController(backgroundScope, draftRepo) { currentItems }

            // Failed read falls back to EMPTY without marking disk as EMPTY
            assertEquals(RolloverDraft.EMPTY, controller.loadDraftForMerge(inMemoryItems = null))
            controller.unlockAfterLoad(persistIfChanged = false)

            // Failed write stays quiet and leaves lastPersistedDraft unchanged so retry succeeds
            currentItems = listOf(RolloverTriageItem(task = sampleTask, selectedChoice = RolloverDraftChoice.CROSS_OUT))
            draftRepo.failNextRolloverWrite = true
            controller.persistNow()
            assertEquals(0, draftRepo.rolloverSaveCalls)

            controller.persistNow()
            assertEquals(1, draftRepo.rolloverSaveCalls)
            assertEquals(RolloverDecision.CrossOut, draftRepo.currentRolloverDraft.entries["t-1"])

            // Completion clears disk and locks out subsequent writes
            controller.clearAfterCompletion()
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
            assertEquals(1, draftRepo.rolloverClearCalls)

            currentItems = listOf(RolloverTriageItem(task = sampleTask, selectedChoice = RolloverDraftChoice.MARK_DONE))
            controller.saveNow()
            controller.scheduleSave()
            controller.flush()
            controller.persistNow()
            advanceTimeBy(DebouncedDraftWriter.DEFAULT_DEBOUNCE_MILLIS)
            runCurrent()
            assertEquals(1, draftRepo.rolloverSaveCalls)
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
        }

    @Test
    fun `clearAfterCompletion still clears stale disk draft when initial read failed`() =
        runTest {
            val draftRepo =
                FakeUserDraftsRepository(
                    initialRolloverDraft = RolloverDraft(mapOf("t-1" to RolloverDecision.CarryOver)),
                ).apply { failNextRolloverRead = true }
            val controller = RolloverDraftController(backgroundScope, draftRepo) { emptyList() }

            assertEquals(RolloverDraft.EMPTY, controller.loadDraftForMerge(inMemoryItems = null))
            controller.clearAfterCompletion()

            assertEquals(1, draftRepo.rolloverClearCalls)
            assertTrue(draftRepo.currentRolloverDraft.isEmpty)
        }
}

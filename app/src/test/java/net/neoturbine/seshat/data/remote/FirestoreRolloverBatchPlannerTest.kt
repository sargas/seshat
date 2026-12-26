package net.neoturbine.seshat.data.remote

import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class FirestoreRolloverBatchPlannerTest {
    @Test
    fun `empty rollover produces single batch containing AdvanceMeta`() {
        val batches = planRolloverBatches(emptyList(), emptyList())

        assertEquals(1, batches.size)
        assertEquals(listOf(RolloverWriteOp.AdvanceMeta), batches.single())
    }

    @Test
    fun `multi-batch rollover over 450 ops keeps every closing and target pair in the same chunk`() {
        val pairCount = 260
        val closingTasks = (1..pairCount).map { idx -> closingTask("close-$idx", TaskStatus.MIGRATED) }
        val targetTasks = (1..pairCount).map { idx -> targetTask("target-$idx", originTaskId = "close-$idx") }

        val batches = planRolloverBatches(closingTasks, targetTasks, maxOpsPerBatch = 450)

        assertEquals(2, batches.size)
        assertTrue(batches.all { it.size <= 450 })
        assertEquals(RolloverWriteOp.AdvanceMeta, batches.last().last())
        assertEquals(1, batches.flatten().count { it == RolloverWriteOp.AdvanceMeta })

        batches.forEach { chunk ->
            val closedIds =
                chunk
                    .filterIsInstance<RolloverWriteOp.CloseTask>()
                    .map { it.task.id }
                    .toSet()
            val targetOriginIds =
                chunk
                    .filterIsInstance<RolloverWriteOp.CreateTargetTask>()
                    .mapNotNull { it.task.originTaskId }
                    .toSet()
            assertEquals("Every migrated closing task must share a chunk with its target", closedIds, targetOriginIds)
        }
    }

    @Test
    fun `odd chunk boundary never splits a 2-op closing and target pair`() {
        // 2 unpaired closing tasks (2 ops) + 2 paired migrations (4 ops) + 1 meta (1 op) = 7 ops
        // With maxOpsPerBatch = 3:
        // Chunk 1: close-done-1, close-done-2 (2 ops; next pair needs 2 ops -> 2+2 > 3, flush!)
        // Chunk 2: close-mig-1, target-mig-1 (2 ops; next pair needs 2 ops -> 2+2 > 3, flush!)
        // Chunk 3: close-mig-2, target-mig-2, AdvanceMeta (3 ops)
        val closingTasks =
            listOf(
                closingTask("close-done-1", TaskStatus.DONE),
                closingTask("close-done-2", TaskStatus.CROSSED_OUT),
                closingTask("close-mig-1", TaskStatus.MIGRATED),
                closingTask("close-mig-2", TaskStatus.MIGRATED),
            )
        val targetTasks =
            listOf(
                targetTask("target-mig-1", originTaskId = "close-mig-1"),
                targetTask("target-mig-2", originTaskId = "close-mig-2"),
            )

        val batches = planRolloverBatches(closingTasks, targetTasks, maxOpsPerBatch = 3)

        assertEquals(3, batches.size)
        assertEquals(2, batches[0].size)
        assertEquals(2, batches[1].size)
        assertEquals(3, batches[2].size)
        assertEquals(RolloverWriteOp.AdvanceMeta, batches.last().last())

        // Verify neither pair was split across chunks
        for (pairId in listOf("mig-1", "mig-2")) {
            val closeChunk =
                batches.indexOfFirst { chunk ->
                    chunk.any { it is RolloverWriteOp.CloseTask && it.task.id == "close-$pairId" }
                }
            val targetChunk =
                batches.indexOfFirst { chunk ->
                    chunk.any { it is RolloverWriteOp.CreateTargetTask && it.task.id == "target-$pairId" }
                }
            assertEquals(closeChunk, targetChunk)
        }
    }

    @Test
    fun `unpaired orphan target tasks are still included before AdvanceMeta`() {
        val orphan = targetTask("orphan-1", originTaskId = "missing-close")
        val batches = planRolloverBatches(emptyList(), listOf(orphan), maxOpsPerBatch = 450)

        assertEquals(1, batches.size)
        assertEquals(
            listOf(RolloverWriteOp.CreateTargetTask(orphan), RolloverWriteOp.AdvanceMeta),
            batches.single(),
        )
    }

    @Test
    fun `late-synced recovery plan omits AdvanceMeta when includeAdvanceMeta is false`() {
        val close = closingTask("late-close", TaskStatus.MIGRATED)
        val target = targetTask("late-target", originTaskId = "late-close")

        val batches =
            planRolloverBatches(
                updatedClosingTasks = listOf(close),
                insertedTargetTasks = listOf(target),
                includeAdvanceMeta = false,
            )

        assertEquals(1, batches.size)
        assertEquals(
            listOf(RolloverWriteOp.CloseTask(close), RolloverWriteOp.CreateTargetTask(target)),
            batches.single(),
        )
        assertTrue(canExecuteRolloverInSingleTransaction(listOf(close), listOf(target), includeAdvanceMeta = false))
        assertFalse(
            canExecuteRolloverInSingleTransaction(
                updatedClosingTasks = (1..225).map { closingTask("c-$it", TaskStatus.MIGRATED) },
                insertedTargetTasks = (1..225).map { targetTask("t-$it", originTaskId = "c-$it") },
                includeAdvanceMeta = true,
                maxOpsPerBatch = 450,
            ),
        )
    }

    @Test
    fun `places deduplicated sorted RecordArchivedMonth ops before AdvanceMeta and accounts for them in budget`() {
        val close = closingTask("close-1", TaskStatus.DONE)
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)

        val batches =
            planRolloverBatches(
                updatedClosingTasks = listOf(close),
                insertedTargetTasks = emptyList(),
                includeAdvanceMeta = true,
                archivedMonths = listOf(nov, oct, nov),
            )

        assertEquals(1, batches.size)
        assertEquals(
            listOf(
                RolloverWriteOp.CloseTask(close),
                RolloverWriteOp.RecordArchivedMonth(oct),
                RolloverWriteOp.RecordArchivedMonth(nov),
                RolloverWriteOp.AdvanceMeta,
            ),
            batches.single(),
        )
        assertFalse(
            canExecuteRolloverInSingleTransaction(
                updatedClosingTasks = (1..224).map { closingTask("c-$it", TaskStatus.MIGRATED) },
                insertedTargetTasks = (1..224).map { targetTask("t-$it", originTaskId = "c-$it") },
                includeAdvanceMeta = true,
                archivedMonthsCount = 2,
                maxOpsPerBatch = 450,
            ),
        )
    }

    private fun closingTask(
        id: String,
        status: TaskStatus,
    ): Task =
        Task(
            id = id,
            title = "Task $id",
            status = status,
            loggedDate = LocalDate.of(2026, 11, 10),
            activeMonth = YearMonth.of(2026, 11),
            resolvedAt = Instant.ofEpochMilli(1_700_000_000_000L),
            createdAt = Instant.ofEpochMilli(1_699_000_000_000L),
        )

    private fun targetTask(
        id: String,
        originTaskId: String?,
    ): Task =
        Task(
            id = id,
            title = "Carried $id",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 10),
            activeMonth = YearMonth.of(2026, 12),
            carryoverCount = 1,
            originTaskId = originTaskId,
            createdAt = Instant.ofEpochMilli(1_700_000_000_000L),
        )
}

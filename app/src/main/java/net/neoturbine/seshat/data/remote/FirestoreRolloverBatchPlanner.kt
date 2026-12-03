package net.neoturbine.seshat.data.remote

import net.neoturbine.seshat.domain.model.Task

internal const val DEFAULT_MAX_ROLLOVER_BATCH_OPS = 450

internal sealed interface RolloverWriteOp {
    data class CloseTask(
        val task: Task,
    ) : RolloverWriteOp

    data class CreateTargetTask(
        val task: Task,
    ) : RolloverWriteOp

    data object AdvanceMeta : RolloverWriteOp
}

/**
 * Plans Firestore `WriteBatch` chunks for Monthly Rollover so that every closing task
 * (`MIGRATED`) and its linked target task(s) (`originTaskId == closingTask.id`) stay in the
 * exact same batch chunk, never exceeding [maxOpsPerBatch], with [RolloverWriteOp.AdvanceMeta]
 * always committed in the final chunk.
 */
internal fun planRolloverBatches(
    updatedClosingTasks: List<Task>,
    insertedTargetTasks: List<Task>,
    maxOpsPerBatch: Int = DEFAULT_MAX_ROLLOVER_BATCH_OPS,
): List<List<RolloverWriteOp>> {
    require(maxOpsPerBatch >= 2) { "maxOpsPerBatch must be at least 2 to hold a closing/target pair" }

    val targetsByOrigin =
        insertedTargetTasks
            .filter { !it.originTaskId.isNullOrBlank() }
            .groupBy { it.originTaskId }
    val pairedTargetIds = mutableSetOf<String>()

    val atomicUnits = mutableListOf<List<RolloverWriteOp>>()

    updatedClosingTasks.forEach { closingTask ->
        val linkedTargets = targetsByOrigin[closingTask.id].orEmpty()
        if (linkedTargets.isEmpty()) {
            atomicUnits.add(listOf(RolloverWriteOp.CloseTask(closingTask)))
        } else {
            val unit =
                buildList {
                    add(RolloverWriteOp.CloseTask(closingTask))
                    linkedTargets.forEach { target ->
                        pairedTargetIds.add(target.id)
                        add(RolloverWriteOp.CreateTargetTask(target))
                    }
                }
            require(unit.size <= maxOpsPerBatch) {
                "Rollover atomic unit of size ${unit.size} exceeds maxOpsPerBatch=$maxOpsPerBatch"
            }
            atomicUnits.add(unit)
        }
    }

    insertedTargetTasks
        .filter { it.id !in pairedTargetIds }
        .forEach { orphanTarget ->
            atomicUnits.add(listOf(RolloverWriteOp.CreateTargetTask(orphanTarget)))
        }

    atomicUnits.add(listOf(RolloverWriteOp.AdvanceMeta))

    val chunks = mutableListOf<List<RolloverWriteOp>>()
    val currentChunk = mutableListOf<RolloverWriteOp>()

    atomicUnits.forEach { unit ->
        if (currentChunk.isNotEmpty() && currentChunk.size + unit.size > maxOpsPerBatch) {
            chunks.add(currentChunk.toList())
            currentChunk.clear()
        }
        currentChunk.addAll(unit)
    }

    if (currentChunk.isNotEmpty()) {
        chunks.add(currentChunk.toList())
    }

    return chunks
}

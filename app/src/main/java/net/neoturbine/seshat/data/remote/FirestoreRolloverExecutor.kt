package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.tasks.await
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.LocalDate
import java.time.YearMonth

internal data class FirestoreRolloverRequest(
    val targetMonth: YearMonth,
    val updatedClosingTasks: List<Task>,
    val insertedTargetTasks: List<Task>,
    val dailyReflectionDate: LocalDate?,
    val advanceActiveMonth: Boolean,
    val archivedMonths: Set<YearMonth> = emptySet(),
)

/**
 * Executes single-batch online rollovers inside an atomic Firestore transaction with `OPEN` and
 * `activeYearMonth` preconditions, falling back to sequential `WriteBatch` commits with a
 * server-confirmed `activeYearMonth` precondition when total writes exceed [maxOpsPerBatch].
 */
internal object FirestoreRolloverExecutor {
    suspend fun execute(
        scope: FirestoreUserScope,
        request: FirestoreRolloverRequest,
        maxOpsPerBatch: Int = DEFAULT_MAX_ROLLOVER_BATCH_OPS,
    ): RolloverCommitResult =
        if (canExecuteRolloverInSingleTransaction(
                updatedClosingTasks = request.updatedClosingTasks,
                insertedTargetTasks = request.insertedTargetTasks,
                includeAdvanceMeta = request.advanceActiveMonth,
                archivedMonthsCount = request.archivedMonths.size,
                maxOpsPerBatch = maxOpsPerBatch,
            )
        ) {
            applyRolloverInTransaction(scope = scope, request = request)
        } else {
            applyRolloverInChunkedBatches(
                scope = scope,
                request = request,
                maxOpsPerBatch = maxOpsPerBatch,
            )
        }
}

private suspend fun applyRolloverInTransaction(
    scope: FirestoreUserScope,
    request: FirestoreRolloverRequest,
): RolloverCommitResult =
    scope.db
        .runTransaction { transaction ->
            executeRolloverTransactionBody(
                transaction = transaction,
                scope = scope,
                request = request,
            )
        }.await()

private fun executeRolloverTransactionBody(
    transaction: Transaction,
    scope: FirestoreUserScope,
    request: FirestoreRolloverRequest,
): RolloverCommitResult {
    // 1. Reads phase (Firestore transactions require all reads before any writes).
    val metaSnap = transaction.get(scope.metaDoc)
    val existingActiveMonth = metaSnap.toJournalMetaOrNull()?.activeYearMonth

    val metaConflict =
        checkMetaPrecondition(
            existingActiveMonth = existingActiveMonth,
            targetMonth = request.targetMonth,
            advanceActiveMonth = request.advanceActiveMonth,
        )
    if (metaConflict != null) return metaConflict

    val closingRefs = request.updatedClosingTasks.map { it to scope.taskDoc(it.id) }
    for ((_, closingRef) in closingRefs) {
        val snap = transaction.get(closingRef)
        val status = snap.getString(FirestoreSchema.TaskFields.STATUS)
        if (!snap.exists() || status != TaskStatus.OPEN.name) {
            return RolloverCommitResult.TasksChanged
        }
    }

    val targetRefsToCreate =
        request.insertedTargetTasks.mapNotNull { targetTask ->
            val targetRef = scope.taskDoc(targetTask.id)
            val targetSnap = transaction.get(targetRef)
            if (targetSnap.exists()) null else targetTask to targetRef
        }

    val archivedMonthRefsToCreate =
        request.archivedMonths
            .sorted()
            .mapNotNull { month ->
                val monthRef = scope.archivedMonthDoc(month)
                val monthSnap = transaction.get(monthRef)
                if (monthSnap.exists()) null else month to monthRef
            }

    // 2. Writes phase.
    closingRefs.forEach { (closingTask, closingRef) ->
        transaction.update(closingRef, buildRolloverCloseUpdateMap(closingTask))
    }
    targetRefsToCreate.forEach { (targetTask, targetRef) ->
        transaction.set(targetRef, targetTask.toFirestoreCreateMap())
    }
    archivedMonthRefsToCreate.forEach { (month, monthRef) ->
        transaction.set(monthRef, buildArchivedMonthCreateMap(month))
    }
    if (request.advanceActiveMonth) {
        writeAdvanceMeta(
            shouldCreate = !metaSnap.exists(),
            metaRef = scope.metaDoc,
            request = request,
            set = { ref, data -> transaction.set(ref, data) },
            update = { ref, data -> transaction.update(ref, data) },
        )
    }
    return RolloverCommitResult.Committed
}

private inline fun writeAdvanceMeta(
    shouldCreate: Boolean,
    metaRef: DocumentReference,
    request: FirestoreRolloverRequest,
    set: (DocumentReference, Map<String, Any>) -> Unit,
    update: (DocumentReference, Map<String, Any>) -> Unit,
) {
    if (shouldCreate) {
        set(
            metaRef,
            buildJournalMetaCreateMap(
                activeYearMonth = request.targetMonth,
                lastDailyReflectionDate = request.dailyReflectionDate,
            ),
        )
    } else {
        update(
            metaRef,
            buildJournalMetaUpdateMap(
                activeYearMonth = request.targetMonth,
                updateLastDailyReflectionDate = request.dailyReflectionDate != null,
                lastDailyReflectionDate = request.dailyReflectionDate,
            ),
        )
    }
}

private fun checkMetaPrecondition(
    existingActiveMonth: YearMonth?,
    targetMonth: YearMonth,
    advanceActiveMonth: Boolean,
): RolloverCommitResult.AlreadyUpToDate? {
    if (existingActiveMonth == null) return null
    val alreadyUpToDate =
        if (advanceActiveMonth) {
            !targetMonth.isAfter(existingActiveMonth)
        } else {
            targetMonth.isBefore(existingActiveMonth)
        }
    return if (alreadyUpToDate) RolloverCommitResult.AlreadyUpToDate(existingActiveMonth) else null
}

private suspend fun applyRolloverInChunkedBatches(
    scope: FirestoreUserScope,
    request: FirestoreRolloverRequest,
    maxOpsPerBatch: Int,
): RolloverCommitResult {
    val metaSnap = scope.metaDoc.get(Source.SERVER).await()
    val metaConflict =
        checkMetaPrecondition(
            existingActiveMonth = metaSnap.toJournalMetaOrNull()?.activeYearMonth,
            targetMonth = request.targetMonth,
            advanceActiveMonth = request.advanceActiveMonth,
        )
    if (metaConflict != null) return metaConflict

    val missingArchivedMonths =
        request.archivedMonths
            .sorted()
            .filter { month ->
                !scope
                    .archivedMonthDoc(month)
                    .get(Source.SERVER)
                    .await()
                    .exists()
            }
    val plannedBatches =
        planRolloverBatches(
            updatedClosingTasks = request.updatedClosingTasks,
            insertedTargetTasks = request.insertedTargetTasks,
            maxOpsPerBatch = maxOpsPerBatch,
            includeAdvanceMeta = request.advanceActiveMonth,
            archivedMonths = missingArchivedMonths,
        )

    for (chunk in plannedBatches) {
        val batch = scope.db.batch()
        chunk.forEach { op ->
            when (op) {
                is RolloverWriteOp.CloseTask -> {
                    batch.update(scope.taskDoc(op.task.id), buildRolloverCloseUpdateMap(op.task))
                }

                is RolloverWriteOp.CreateTargetTask -> {
                    batch.set(scope.taskDoc(op.task.id), op.task.toFirestoreCreateMap())
                }

                is RolloverWriteOp.RecordArchivedMonth -> {
                    batch.set(scope.archivedMonthDoc(op.yearMonth), buildArchivedMonthCreateMap(op.yearMonth))
                }

                RolloverWriteOp.AdvanceMeta -> {
                    writeAdvanceMeta(
                        shouldCreate = !metaSnap.exists(),
                        metaRef = scope.metaDoc,
                        request = request,
                        set = { ref, data -> batch.set(ref, data) },
                        update = { ref, data -> batch.update(ref, data) },
                    )
                }
            }
        }
        batch.commit().await()
    }
    return RolloverCommitResult.Committed
}

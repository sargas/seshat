package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.tasks.await
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.LocalDate
import java.time.YearMonth

internal data class FirestoreRolloverRequest(
    val uid: String,
    val metaRef: DocumentReference,
    val tasksCol: CollectionReference,
    val path: String,
    val targetMonth: YearMonth,
    val updatedClosingTasks: List<Task>,
    val insertedTargetTasks: List<Task>,
    val dailyReflectionDate: LocalDate?,
    val advanceActiveMonth: Boolean,
)

/**
 * Executes single-batch online rollovers inside an atomic Firestore transaction with `OPEN` and
 * `activeYearMonth` preconditions, falling back to deterministic chunked `WriteBatch` commits
 * only when total writes exceed the single-transaction write limit.
 */
internal object FirestoreRolloverExecutor {
    suspend fun execute(
        db: FirebaseFirestore,
        request: FirestoreRolloverRequest,
        checkMetaExistence: suspend (DocumentReference) -> MetaExistence,
        commitBatchWrite: suspend (com.google.android.gms.tasks.Task<*>, Boolean) -> Unit,
        onMetaConfirmedExisting: () -> Unit,
    ): RolloverCommitResult =
        if (canExecuteRolloverInSingleTransaction(
                updatedClosingTasks = request.updatedClosingTasks,
                insertedTargetTasks = request.insertedTargetTasks,
                includeAdvanceMeta = request.advanceActiveMonth,
                maxOpsPerBatch = DEFAULT_MAX_ROLLOVER_BATCH_OPS,
            )
        ) {
            applyRolloverInTransaction(
                db = db,
                request = request,
                onMetaConfirmedExisting = onMetaConfirmedExisting,
            )
        } else {
            applyRolloverInChunkedBatches(
                db = db,
                request = request,
                checkMetaExistence = checkMetaExistence,
                commitBatchWrite = commitBatchWrite,
                onMetaConfirmedExisting = onMetaConfirmedExisting,
            )
            RolloverCommitResult.Committed
        }
}

private suspend fun applyRolloverInTransaction(
    db: FirebaseFirestore,
    request: FirestoreRolloverRequest,
    onMetaConfirmedExisting: () -> Unit,
): RolloverCommitResult {
    val transactionResult =
        db
            .runTransaction { transaction ->
                executeRolloverTransactionBody(transaction = transaction, request = request)
            }.await()
    if (transactionResult == RolloverCommitResult.Committed && request.advanceActiveMonth) {
        onMetaConfirmedExisting()
    }
    return transactionResult
}

private fun executeRolloverTransactionBody(
    transaction: Transaction,
    request: FirestoreRolloverRequest,
): RolloverCommitResult {
    // 1. Reads phase (Firestore transactions require all reads before any writes).
    val metaSnap = transaction.get(request.metaRef)
    val existingActiveMonth =
        metaSnap
            .toObject(
                FirestoreJournalMetaDto::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )?.activeYearMonth
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }

    val metaConflict =
        checkTransactionMetaPrecondition(
            existingActiveMonth = existingActiveMonth,
            targetMonth = request.targetMonth,
            advanceActiveMonth = request.advanceActiveMonth,
        )
    if (metaConflict != null) return metaConflict

    val closingRefs = request.updatedClosingTasks.map { it to request.tasksCol.document(it.id) }
    for ((_, closingRef) in closingRefs) {
        val snap = transaction.get(closingRef)
        val status = snap.getString(FIELD_STATUS)
        if (!snap.exists() || status != TaskStatus.OPEN.name) {
            return RolloverCommitResult.TasksChanged
        }
    }

    val targetRefsToCreate =
        request.insertedTargetTasks.mapNotNull { targetTask ->
            val targetRef = request.tasksCol.document(targetTask.id)
            val targetSnap = transaction.get(targetRef)
            if (targetSnap.exists()) null else targetTask to targetRef
        }

    // 2. Writes phase.
    closingRefs.forEach { (closingTask, closingRef) ->
        transaction.update(closingRef, buildRolloverCloseUpdateMap(closingTask))
    }
    targetRefsToCreate.forEach { (targetTask, targetRef) ->
        transaction.set(targetRef, targetTask.toFirestoreCreateMap())
    }
    if (request.advanceActiveMonth) {
        writeMetaInTransaction(transaction = transaction, metaSnap = metaSnap, request = request)
    }
    return RolloverCommitResult.Committed
}

private fun writeMetaInTransaction(
    transaction: Transaction,
    metaSnap: DocumentSnapshot,
    request: FirestoreRolloverRequest,
) {
    if (!metaSnap.exists()) {
        transaction.set(
            request.metaRef,
            buildJournalMetaCreateMap(
                activeYearMonth = request.targetMonth,
                lastDailyReflectionDate = request.dailyReflectionDate,
            ),
        )
    } else {
        transaction.update(
            request.metaRef,
            buildJournalMetaUpdateMap(
                activeYearMonth = request.targetMonth,
                updateLastDailyReflectionDate = request.dailyReflectionDate != null,
                lastDailyReflectionDate = request.dailyReflectionDate,
            ),
        )
    }
}

private fun checkTransactionMetaPrecondition(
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
    db: FirebaseFirestore,
    request: FirestoreRolloverRequest,
    checkMetaExistence: suspend (DocumentReference) -> MetaExistence,
    commitBatchWrite: suspend (com.google.android.gms.tasks.Task<*>, Boolean) -> Unit,
    onMetaConfirmedExisting: () -> Unit,
) {
    val metaExistence =
        if (request.advanceActiveMonth) checkMetaExistence(request.metaRef) else MetaExistence.EXISTS
    val plannedBatches =
        planRolloverBatches(
            updatedClosingTasks = request.updatedClosingTasks,
            insertedTargetTasks = request.insertedTargetTasks,
            maxOpsPerBatch = DEFAULT_MAX_ROLLOVER_BATCH_OPS,
            includeAdvanceMeta = request.advanceActiveMonth,
        )

    plannedBatches.forEach { chunk ->
        val batch = db.batch()
        chunk.forEach { op ->
            when (op) {
                is RolloverWriteOp.CloseTask -> {
                    val ref = request.tasksCol.document(op.task.id)
                    batch.update(ref, buildRolloverCloseUpdateMap(op.task))
                }

                is RolloverWriteOp.CreateTargetTask -> {
                    val ref = request.tasksCol.document(op.task.id)
                    batch.set(ref, op.task.toFirestoreCreateMap())
                }

                RolloverWriteOp.AdvanceMeta -> {
                    if (metaExistence == MetaExistence.CONFIRMED_ABSENT) {
                        batch.set(
                            request.metaRef,
                            buildJournalMetaCreateMap(
                                activeYearMonth = request.targetMonth,
                                lastDailyReflectionDate = request.dailyReflectionDate,
                            ),
                        )
                    } else {
                        batch.update(
                            request.metaRef,
                            buildJournalMetaUpdateMap(
                                activeYearMonth = request.targetMonth,
                                updateLastDailyReflectionDate = request.dailyReflectionDate != null,
                                lastDailyReflectionDate = request.dailyReflectionDate,
                            ),
                        )
                    }
                }
            }
        }
        val hasAdvanceMeta = chunk.any { it is RolloverWriteOp.AdvanceMeta }
        commitBatchWrite(
            batch.commit(),
            hasAdvanceMeta && metaExistence == MetaExistence.UNKNOWN,
        )
    }
    if (request.advanceActiveMonth && metaExistence != MetaExistence.UNKNOWN) {
        onMetaConfirmedExisting()
    }
}

private const val FIELD_STATUS = "status"

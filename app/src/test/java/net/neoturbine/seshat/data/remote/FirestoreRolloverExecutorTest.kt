package net.neoturbine.seshat.data.remote

import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class FirestoreRolloverExecutorTest {
    @Test
    fun `transaction rollover updates tasks creates targets and missing archived months and updates meta`() =
        runTest {
            val env = stubUserScope()
            val closing = closingTask("close_1", TaskStatus.MIGRATED)
            val target = targetTask("target_1", originTaskId = closing.id)
            val closingDoc = env.stubTaskDoc(closing.id)
            val targetDoc = env.stubTaskDoc(target.id)
            val octDoc = env.stubArchivedMonthDoc(YearMonth.of(2026, 10))
            val novDoc = env.stubArchivedMonthDoc(YearMonth.of(2026, 11))

            val transaction =
                stubTransaction(
                    env = env,
                    metaSnap = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11"),
                    closingDocs = mapOf(closingDoc to stubTaskStatusSnapshot(exists = true, status = TaskStatus.OPEN)),
                    targetDocs = mapOf(targetDoc to stubExistsSnapshot(exists = false)),
                    archivedDocs =
                        mapOf(
                            octDoc to stubExistsSnapshot(exists = true),
                            novDoc to stubExistsSnapshot(exists = false),
                        ),
                )

            val result =
                FirestoreRolloverExecutor.execute(
                    scope = env.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 12),
                            updatedClosingTasks = listOf(closing),
                            insertedTargetTasks = listOf(target),
                            dailyReflectionDate = LocalDate.of(2026, 12, 1),
                            advanceActiveMonth = true,
                            archivedMonths = setOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
                        ),
                )

            assertEquals(RolloverCommitResult.Committed, result)
            assertEquals(
                buildRolloverCloseUpdateMap(closing),
                captureMap { captor -> Mockito.verify(transaction).update(Mockito.eq(closingDoc), captor.capture()) },
            )
            assertEquals(
                target.toFirestoreCreateMap(),
                captureMap { captor -> Mockito.verify(transaction).set(Mockito.eq(targetDoc), captor.capture()) },
            )
            assertEquals(
                buildArchivedMonthCreateMap(YearMonth.of(2026, 11)),
                captureMap { captor -> Mockito.verify(transaction).set(Mockito.eq(novDoc), captor.capture()) },
            )
            Mockito.verify(transaction, Mockito.never()).set(Mockito.eq(octDoc), Mockito.anyMap<String, Any>())
            assertEquals(
                buildJournalMetaUpdateMap(
                    activeYearMonth = YearMonth.of(2026, 12),
                    updateLastDailyReflectionDate = true,
                    lastDailyReflectionDate = LocalDate.of(2026, 12, 1),
                ),
                captureMap { captor ->
                    Mockito.verify(transaction).update(Mockito.eq(env.metaDocument), captor.capture())
                },
            )
        }

    @Test
    fun `transaction rollover creates meta when meta snapshot does not exist`() =
        runTest {
            val env = stubUserScope()
            val closing = closingTask("close_1", TaskStatus.DONE)
            val closingDoc = env.stubTaskDoc(closing.id)
            val transaction =
                stubTransaction(
                    env = env,
                    metaSnap = stubMetaSnapshot(exists = false),
                    closingDocs = mapOf(closingDoc to stubTaskStatusSnapshot(exists = true, status = TaskStatus.OPEN)),
                )

            val result =
                FirestoreRolloverExecutor.execute(
                    scope = env.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 12),
                            updatedClosingTasks = listOf(closing),
                            insertedTargetTasks = emptyList(),
                            dailyReflectionDate = LocalDate.of(2026, 12, 1),
                            advanceActiveMonth = true,
                        ),
                )

            assertEquals(RolloverCommitResult.Committed, result)
            assertEquals(
                buildJournalMetaCreateMap(
                    activeYearMonth = YearMonth.of(2026, 12),
                    lastDailyReflectionDate = LocalDate.of(2026, 12, 1),
                ),
                captureMap { captor ->
                    Mockito.verify(transaction).set(Mockito.eq(env.metaDocument), captor.capture())
                },
            )
            Mockito
                .verify(transaction, Mockito.never())
                .update(Mockito.eq(env.metaDocument), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `transaction rollover returns AlreadyUpToDate without writing when meta precondition fails`() =
        runTest {
            val env = stubUserScope()
            val closing = closingTask("close_1", TaskStatus.DONE)
            val transaction =
                stubTransaction(
                    env = env,
                    metaSnap = stubMetaSnapshot(exists = true, activeYearMonth = "2026-12"),
                )

            val advanceResult =
                FirestoreRolloverExecutor.execute(
                    scope = env.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 12),
                            updatedClosingTasks = listOf(closing),
                            insertedTargetTasks = emptyList(),
                            dailyReflectionDate = LocalDate.of(2026, 12, 1),
                            advanceActiveMonth = true,
                        ),
                )
            val recoveryResult =
                FirestoreRolloverExecutor.execute(
                    scope = env.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 11),
                            updatedClosingTasks = listOf(closing),
                            insertedTargetTasks = emptyList(),
                            dailyReflectionDate = null,
                            advanceActiveMonth = false,
                        ),
                )

            assertEquals(RolloverCommitResult.AlreadyUpToDate(YearMonth.of(2026, 12)), advanceResult)
            assertEquals(RolloverCommitResult.AlreadyUpToDate(YearMonth.of(2026, 12)), recoveryResult)
            Mockito
                .verify(transaction, Mockito.never())
                .update(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
            Mockito
                .verify(transaction, Mockito.never())
                .set(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `transaction rollover returns TasksChanged without writing when closing task is missing or not OPEN`() =
        runTest {
            val closing = closingTask("close_1", TaskStatus.MIGRATED)

            listOf(
                stubTaskStatusSnapshot(exists = false, status = null),
                stubTaskStatusSnapshot(exists = true, status = TaskStatus.DONE),
            ).forEach { closingSnap ->
                val env = stubUserScope()
                val closingDoc = env.stubTaskDoc(closing.id)
                val transaction =
                    stubTransaction(
                        env = env,
                        metaSnap = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11"),
                        closingDocs = mapOf(closingDoc to closingSnap),
                    )

                val result =
                    FirestoreRolloverExecutor.execute(
                        scope = env.scope,
                        request =
                            FirestoreRolloverRequest(
                                targetMonth = YearMonth.of(2026, 12),
                                updatedClosingTasks = listOf(closing),
                                insertedTargetTasks = emptyList(),
                                dailyReflectionDate = LocalDate.of(2026, 12, 1),
                                advanceActiveMonth = true,
                            ),
                    )

                assertEquals(RolloverCommitResult.TasksChanged, result)
                Mockito
                    .verify(transaction, Mockito.never())
                    .update(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
                Mockito
                    .verify(transaction, Mockito.never())
                    .set(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
            }
        }

    @Test
    fun `transaction catch-up mode skips duplicate target creation and skips meta write`() =
        runTest {
            val env = stubUserScope()
            val closing = closingTask("close_1", TaskStatus.MIGRATED)
            val target = targetTask("target_1", originTaskId = closing.id)
            val closingDoc = env.stubTaskDoc(closing.id)
            val targetDoc = env.stubTaskDoc(target.id)
            val transaction =
                stubTransaction(
                    env = env,
                    metaSnap = stubMetaSnapshot(exists = true, activeYearMonth = "2026-12"),
                    closingDocs = mapOf(closingDoc to stubTaskStatusSnapshot(exists = true, status = TaskStatus.OPEN)),
                    targetDocs = mapOf(targetDoc to stubExistsSnapshot(exists = true)),
                )

            val result =
                FirestoreRolloverExecutor.execute(
                    scope = env.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 12),
                            updatedClosingTasks = listOf(closing),
                            insertedTargetTasks = listOf(target),
                            dailyReflectionDate = null,
                            advanceActiveMonth = false,
                        ),
                )

            assertEquals(RolloverCommitResult.Committed, result)
            Mockito.verify(transaction).update(Mockito.eq(closingDoc), Mockito.anyMap<String, Any>())
            Mockito
                .verify(transaction, Mockito.never())
                .update(Mockito.eq(env.metaDocument), Mockito.anyMap<String, Any>())
            Mockito
                .verify(transaction, Mockito.never())
                .set(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `chunked rollover reads meta strictly from Source SERVER and returns AlreadyUpToDate with zero batches`() =
        runTest {
            val env = stubUserScope()
            val closingTasks = (1..3).map { i -> closingTask("close_$i", TaskStatus.DONE) }
            val metaSnap = stubMetaSnapshot(activeYearMonth = "2026-12")
            Mockito.`when`(env.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnap))

            val advanceResult =
                FirestoreRolloverExecutor.execute(
                    scope = env.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 12),
                            updatedClosingTasks = closingTasks,
                            insertedTargetTasks = emptyList(),
                            dailyReflectionDate = LocalDate.of(2026, 12, 1),
                            advanceActiveMonth = true,
                        ),
                    maxOpsPerBatch = 2,
                )
            assertEquals(RolloverCommitResult.AlreadyUpToDate(YearMonth.of(2026, 12)), advanceResult)

            val recoveryResult =
                FirestoreRolloverExecutor.execute(
                    scope = env.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 11),
                            updatedClosingTasks = closingTasks,
                            insertedTargetTasks = emptyList(),
                            dailyReflectionDate = null,
                            advanceActiveMonth = false,
                        ),
                    maxOpsPerBatch = 2,
                )
            assertEquals(RolloverCommitResult.AlreadyUpToDate(YearMonth.of(2026, 12)), recoveryResult)
            Mockito.verify(env.metaDocument, Mockito.times(2)).get(Source.SERVER)
            Mockito.verify(env.metaDocument, Mockito.never()).get(Source.DEFAULT)
            Mockito.verify(env.metaDocument, Mockito.never()).get(Source.CACHE)
            Mockito.verify(env.db, Mockito.never()).batch()
        }

    @Test
    fun `chunked rollover creates or updates meta from server existence and skips existing archived months`() =
        runTest {
            // Case A: server meta absent -> creates meta with set() and writes missing archived month
            val envAbsent = stubUserScope()
            val closingA1 = closingTask("close_a1", TaskStatus.MIGRATED)
            val targetA1 = targetTask("target_a1", originTaskId = closingA1.id)
            val closingA2 = closingTask("close_a2", TaskStatus.DONE)
            val closingA1Doc = envAbsent.stubTaskDoc(closingA1.id)
            val targetA1Doc = envAbsent.stubTaskDoc(targetA1.id)
            val closingA2Doc = envAbsent.stubTaskDoc(closingA2.id)
            val octDoc = envAbsent.stubArchivedMonthDoc(YearMonth.of(2026, 10))
            val novDoc = envAbsent.stubArchivedMonthDoc(YearMonth.of(2026, 11))
            val absentMetaSnap = stubMetaSnapshot(exists = false)
            val octSnap = stubExistsSnapshot(exists = true)
            val novSnap = stubExistsSnapshot(exists = false)
            Mockito.`when`(envAbsent.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(absentMetaSnap))
            Mockito.`when`(octDoc.get(Source.SERVER)).thenReturn(Tasks.forResult(octSnap))
            Mockito.`when`(novDoc.get(Source.SERVER)).thenReturn(Tasks.forResult(novSnap))
            val absentBatch1 = stubWriteBatch()
            val absentBatch2 = stubWriteBatch()
            val absentBatch3 = stubWriteBatch()
            Mockito.`when`(envAbsent.db.batch()).thenReturn(absentBatch1, absentBatch2, absentBatch3)

            val absentResult =
                FirestoreRolloverExecutor.execute(
                    scope = envAbsent.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 12),
                            updatedClosingTasks = listOf(closingA1, closingA2),
                            insertedTargetTasks = listOf(targetA1),
                            dailyReflectionDate = LocalDate.of(2026, 12, 1),
                            advanceActiveMonth = true,
                            archivedMonths = setOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
                        ),
                    maxOpsPerBatch = 2,
                )

            assertEquals(RolloverCommitResult.Committed, absentResult)
            assertEquals(
                buildRolloverCloseUpdateMap(closingA1),
                captureMap { captor ->
                    Mockito.verify(absentBatch1).update(Mockito.eq(closingA1Doc), captor.capture())
                },
            )
            assertEquals(
                targetA1.toFirestoreCreateMap(),
                captureMap { captor -> Mockito.verify(absentBatch1).set(Mockito.eq(targetA1Doc), captor.capture()) },
            )
            assertEquals(
                buildRolloverCloseUpdateMap(closingA2),
                captureMap { captor ->
                    Mockito.verify(absentBatch2).update(Mockito.eq(closingA2Doc), captor.capture())
                },
            )
            assertEquals(
                buildArchivedMonthCreateMap(YearMonth.of(2026, 11)),
                captureMap { captor -> Mockito.verify(absentBatch2).set(Mockito.eq(novDoc), captor.capture()) },
            )
            Mockito.verify(absentBatch2, Mockito.never()).set(Mockito.eq(octDoc), Mockito.anyMap<String, Any>())
            assertEquals(
                buildJournalMetaCreateMap(
                    activeYearMonth = YearMonth.of(2026, 12),
                    lastDailyReflectionDate = LocalDate.of(2026, 12, 1),
                ),
                captureMap { captor ->
                    Mockito.verify(absentBatch3).set(Mockito.eq(envAbsent.metaDocument), captor.capture())
                },
            )
            Mockito
                .verify(absentBatch3, Mockito.never())
                .update(Mockito.eq(envAbsent.metaDocument), Mockito.anyMap<String, Any>())

            // Case B: server meta exists -> updates meta with update()
            val envPresent = stubUserScope()
            val closingTasks =
                (1..3).map { i ->
                    closingTask("close_b$i", TaskStatus.DONE).also { envPresent.stubTaskDoc(it.id) }
                }
            val presentMetaSnap = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11")
            Mockito.`when`(envPresent.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(presentMetaSnap))
            val presentBatch1 = stubWriteBatch()
            val presentBatch2 = stubWriteBatch()
            Mockito.`when`(envPresent.db.batch()).thenReturn(presentBatch1, presentBatch2)

            val presentResult =
                FirestoreRolloverExecutor.execute(
                    scope = envPresent.scope,
                    request =
                        FirestoreRolloverRequest(
                            targetMonth = YearMonth.of(2026, 12),
                            updatedClosingTasks = closingTasks,
                            insertedTargetTasks = emptyList(),
                            dailyReflectionDate = LocalDate.of(2026, 12, 1),
                            advanceActiveMonth = true,
                        ),
                    maxOpsPerBatch = 2,
                )

            assertEquals(RolloverCommitResult.Committed, presentResult)
            assertEquals(
                buildJournalMetaUpdateMap(
                    activeYearMonth = YearMonth.of(2026, 12),
                    updateLastDailyReflectionDate = true,
                    lastDailyReflectionDate = LocalDate.of(2026, 12, 1),
                ),
                captureMap { captor ->
                    Mockito.verify(presentBatch2).update(Mockito.eq(envPresent.metaDocument), captor.capture())
                },
            )
            Mockito
                .verify(presentBatch2, Mockito.never())
                .set(Mockito.eq(envPresent.metaDocument), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `chunked rollover awaits each batch strictly sequentially without early timeout`() =
        runTest {
            val env = stubUserScope()
            val closingTasks =
                (1..3).map { i ->
                    closingTask("close_$i", TaskStatus.DONE).also { env.stubTaskDoc(it.id) }
                }
            val metaSnap = stubMetaSnapshot(activeYearMonth = "2026-11")
            Mockito.`when`(env.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnap))

            val chunk1Commit = TaskCompletionSource<Void>()
            val batch1 = stubWriteBatch(commitTask = chunk1Commit.task)
            val batch2 = stubWriteBatch()
            Mockito.`when`(env.db.batch()).thenReturn(batch1, batch2)

            val deferred =
                async {
                    FirestoreRolloverExecutor.execute(
                        scope = env.scope,
                        request =
                            FirestoreRolloverRequest(
                                targetMonth = YearMonth.of(2026, 12),
                                updatedClosingTasks = closingTasks,
                                insertedTargetTasks = emptyList(),
                                dailyReflectionDate = LocalDate.of(2026, 12, 1),
                                advanceActiveMonth = true,
                            ),
                        maxOpsPerBatch = 2,
                    )
                }

            advanceTimeBy(10_000L)
            runCurrent()
            assertFalse("Chunked rollover must not complete or time out before chunk 1 acks", deferred.isCompleted)
            Mockito.verify(env.db, Mockito.times(1)).batch()
            Mockito.verify(batch1).commit()
            Mockito.verify(batch2, Mockito.never()).commit()

            chunk1Commit.setResult(null)
            assertEquals(RolloverCommitResult.Committed, deferred.await())
            Mockito.verify(batch2).commit()
        }

    @Test
    fun `chunked rollover aborts immediately when an earlier chunk fails without starting next chunk`() =
        runTest {
            listOf(
                FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE),
                FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
            ).forEach { expectedError ->
                val env = stubUserScope()
                val closingTasks =
                    (1..3).map { i -> closingTask("close_$i", TaskStatus.DONE).also { env.stubTaskDoc(it.id) } }
                val metaSnap = stubMetaSnapshot(activeYearMonth = "2026-11")
                Mockito.`when`(env.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnap))

                val batch1 = stubWriteBatch(commitTask = Tasks.forException(expectedError))
                val batch2 = stubWriteBatch()
                Mockito.`when`(env.db.batch()).thenReturn(batch1, batch2)

                val thrown =
                    runCatching {
                        FirestoreRolloverExecutor.execute(
                            scope = env.scope,
                            request =
                                FirestoreRolloverRequest(
                                    targetMonth = YearMonth.of(2026, 12),
                                    updatedClosingTasks = closingTasks,
                                    insertedTargetTasks = emptyList(),
                                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                                    advanceActiveMonth = true,
                                ),
                            maxOpsPerBatch = 2,
                        )
                    }.exceptionOrNull()

                assertSame(expectedError, thrown)
                Mockito.verify(batch1).commit()
                Mockito.verify(batch2, Mockito.never()).commit()
                Mockito.verify(env.db, Mockito.times(1)).batch()
            }
        }

    private fun stubTransaction(
        env: StubFirestoreUserScope,
        metaSnap: DocumentSnapshot,
        closingDocs: Map<DocumentReference, DocumentSnapshot> = emptyMap(),
        targetDocs: Map<DocumentReference, DocumentSnapshot> = emptyMap(),
        archivedDocs: Map<DocumentReference, DocumentSnapshot> = emptyMap(),
    ): Transaction {
        val transaction = Mockito.mock(Transaction::class.java)
        Mockito.`when`(transaction.get(env.metaDocument)).thenReturn(metaSnap)
        closingDocs.forEach { (ref, snap) -> Mockito.`when`(transaction.get(ref)).thenReturn(snap) }
        targetDocs.forEach { (ref, snap) -> Mockito.`when`(transaction.get(ref)).thenReturn(snap) }
        archivedDocs.forEach { (ref, snap) -> Mockito.`when`(transaction.get(ref)).thenReturn(snap) }
        Mockito
            .`when`(env.db.runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>()))
            .thenAnswer { invocation ->
                val fn = invocation.getArgument<Transaction.Function<RolloverCommitResult>>(0)
                Tasks.forResult(fn.apply(transaction))
            }
        return transaction
    }

    private fun stubExistsSnapshot(exists: Boolean): DocumentSnapshot =
        Mockito.mock(DocumentSnapshot::class.java).also { Mockito.`when`(it.exists()).thenReturn(exists) }

    private fun stubTaskStatusSnapshot(
        exists: Boolean,
        status: TaskStatus?,
    ): DocumentSnapshot =
        stubExistsSnapshot(exists).also {
            Mockito.`when`(it.getString("status")).thenReturn(status?.name)
        }

    private fun closingTask(
        id: String,
        status: TaskStatus,
    ): Task =
        testTask(
            id = id,
            title = "Closing $id",
            status = status,
            loggedDate = LocalDate.of(2026, 11, 20),
            activeMonth = YearMonth.of(2026, 11),
            resolvedAt = Instant.parse("2026-11-30T12:00:00Z"),
            createdAt = Instant.parse("2026-11-20T12:00:00Z"),
        )

    private fun targetTask(
        id: String,
        originTaskId: String,
    ): Task =
        testTask(
            id = id,
            title = "Carried $id",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 20),
            activeMonth = YearMonth.of(2026, 12),
            carryoverCount = 1,
            originTaskId = originTaskId,
            createdAt = Instant.parse("2026-11-30T12:00:00Z"),
        )

    @Suppress("UNCHECKED_CAST")
    private fun captureMap(verify: (ArgumentCaptor<Map<String, Any>>) -> Unit): Map<String, Any> {
        val captor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, Any>>
        verify(captor)
        return captor.value
    }
}

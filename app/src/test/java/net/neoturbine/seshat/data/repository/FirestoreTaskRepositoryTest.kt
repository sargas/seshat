package net.neoturbine.seshat.data.repository

import android.os.Looper
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.remote.FirestoreJournalMetaDto
import net.neoturbine.seshat.data.remote.FirestoreTaskDto
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.testutil.FakeClockProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.mockito.Mockito.times
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirestoreTaskRepositoryTest {
    private val uid = "alice_uid_123"
    private val db = Mockito.mock(FirebaseFirestore::class.java)
    private val auth = Mockito.mock(FirebaseAuth::class.java)
    private val user = Mockito.mock(FirebaseUser::class.java)
    private val usersCollection = Mockito.mock(CollectionReference::class.java)
    private val userDocument = Mockito.mock(DocumentReference::class.java)
    private val tasksCollection = Mockito.mock(CollectionReference::class.java)
    private val metaCollection = Mockito.mock(CollectionReference::class.java)
    private val taskDocument = Mockito.mock(DocumentReference::class.java)
    private val metaDocument = Mockito.mock(DocumentReference::class.java)
    private val offlineConnectivity =
        object : ConnectivityRepository {
            override fun observeIsOffline(): Flow<Boolean> = flowOf(true)

            override fun isCurrentlyOffline(): Boolean = true
        }

    private val task =
        Task(
            id = "task_1",
            title = "Draft monthly goals",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 29),
            activeMonth = YearMonth.of(2026, 11),
            createdAt = Instant.parse("2026-11-29T12:00:00Z"),
            sortOrder = 1,
        )

    @Before
    fun setUp() {
        Mockito.`when`(auth.currentUser).thenReturn(user)
        Mockito.`when`(user.uid).thenReturn(uid)
        Mockito.`when`(db.collection("users")).thenReturn(usersCollection)
        Mockito.`when`(usersCollection.document(uid)).thenReturn(userDocument)
        Mockito.`when`(userDocument.collection("tasks")).thenReturn(tasksCollection)
        Mockito.`when`(userDocument.collection("journal_meta")).thenReturn(metaCollection)
        Mockito.`when`(metaCollection.document("state")).thenReturn(metaDocument)
        Mockito.`when`(tasksCollection.document(task.id)).thenReturn(taskDocument)
        Mockito.`when`(taskDocument.path).thenReturn("users/$uid/tasks/${task.id}")
        Mockito.`when`(metaDocument.path).thenReturn("users/$uid/journal_meta/state")
    }

    @Test
    fun `getTaskById scopes reads to the signed in user and maps Firestore DTO fields`() =
        runTest {
            val snapshot = Mockito.mock(DocumentSnapshot::class.java)
            val dto =
                FirestoreTaskDto(
                    id = task.id,
                    title = task.title,
                    status = TaskStatus.DONE.name,
                    loggedDate = task.loggedDate.toString(),
                    activeMonth = task.activeMonth.toString(),
                    targetDate = "2026-12-05",
                    carryoverCount = 1,
                    originTaskId = "origin_task",
                    resolvedAtEpochMillis = 1_795_976_400_000L,
                    sortOrder = 7,
                    clientCreatedAtEpochMillis = task.createdAt.toEpochMilli(),
                    createdAt = Timestamp(1_700_000_000L, 0),
                    updatedAt = Timestamp(1_700_000_100L, 0),
                )
            Mockito.`when`(taskDocument.get(Source.CACHE)).thenReturn(Tasks.forResult(snapshot))
            Mockito.`when`(snapshot.exists()).thenReturn(true)
            Mockito
                .`when`(
                    snapshot.toObject(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(dto)

            val result = repository().getTaskById(task.id)

            assertEquals(
                task.copy(
                    status = TaskStatus.DONE,
                    targetDate = LocalDate.of(2026, 12, 5),
                    carryoverCount = 1,
                    originTaskId = "origin_task",
                    resolvedAt = Instant.ofEpochMilli(1_795_976_400_000L),
                    sortOrder = 7,
                ),
                result,
            )
            Mockito.verify(db).collection("users")
            Mockito.verify(usersCollection).document(uid)
            Mockito.verify(userDocument).collection("tasks")
            Mockito.verify(tasksCollection).document(task.id)
        }

    @Test
    fun `getTaskById rejects a scoped account switch before accessing Firestore`() {
        Mockito.`when`(user.uid).thenReturn("bob_uid_456")

        val error =
            assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.runBlocking {
                    repository(scopedUserId = uid).getTaskById(task.id)
                }
            }

        assertEquals("Signed-in user changed; refusing cross-user Firestore operation.", error.message)
        Mockito.verifyNoInteractions(db)
    }

    @Test
    fun `getOpenTasksBeforeMonth maps task documents and filters non-open results`() =
        runTest {
            val query = Mockito.mock(Query::class.java)
            val querySnapshot = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(query)
            Mockito.`when`(query.whereLessThan("activeMonth", "2026-12")).thenReturn(query)
            Mockito.`when`(query.get(Source.CACHE)).thenReturn(Tasks.forResult(querySnapshot))
            Mockito
                .`when`(
                    querySnapshot.toObjects(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(
                    listOf(
                        FirestoreTaskDto(
                            id = task.id,
                            title = task.title,
                            status = TaskStatus.OPEN.name,
                            loggedDate = task.loggedDate.toString(),
                            activeMonth = task.activeMonth.toString(),
                            carryoverCount = task.carryoverCount.toLong(),
                            originTaskId = task.originTaskId,
                            clientCreatedAtEpochMillis = task.createdAt.toEpochMilli(),
                            sortOrder = task.sortOrder.toLong(),
                            createdAt = Timestamp(1_700_000_000L, 0),
                            updatedAt = Timestamp(1_700_000_100L, 0),
                        ),
                        FirestoreTaskDto(
                            id = "task_done",
                            title = "Resolved item",
                            status = TaskStatus.DONE.name,
                            loggedDate = task.loggedDate.toString(),
                            activeMonth = task.activeMonth.toString(),
                            carryoverCount = 0L,
                            sortOrder = task.sortOrder.toLong(),
                            clientCreatedAtEpochMillis = task.createdAt.toEpochMilli(),
                            createdAt = Timestamp(1_700_000_000L, 0),
                            updatedAt = Timestamp(1_700_000_100L, 0),
                        ),
                    ),
                )

            assertEquals(listOf(task), repository().getOpenTasksBeforeMonth(YearMonth.of(2026, 12)))
            Mockito.verify(tasksCollection).whereEqualTo("status", TaskStatus.OPEN.name)
            Mockito.verify(query).whereLessThan("activeMonth", "2026-12")
        }

    @Test
    fun `createTask writes rule-aligned payload under the current user task path`() =
        runTest {
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository().createTask(task.copy(title = "  Draft monthly goals  "))

            val payload = captureMap { captor -> Mockito.verify(taskDocument).set(captor.capture()) }
            assertEquals("  Draft monthly goals  ", payload["title"])
            assertEquals("2026-11-29", payload["loggedDate"])
            assertEquals("2026-11", payload["activeMonth"])
            assertEquals(FieldValue.serverTimestamp(), payload["createdAt"])
            assertEquals(FieldValue.serverTimestamp(), payload["updatedAt"])
            assertFalse(payload.containsKey("id"))
            assertFalse(payload.containsKey("originTaskId"))
            assertFalse(payload.containsKey("resolvedAtEpochMillis"))
            Mockito.verify(userDocument).collection("tasks")
            Mockito.verify(tasksCollection).document(task.id)
        }

    @Test
    fun `updateTask emits a single atomic payload when details and status change together`() =
        runTest {
            Mockito.`when`(taskDocument.update(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())
            val updated =
                task.copy(
                    title = "Final title",
                    targetDate = LocalDate.of(2026, 12, 10),
                    sortOrder = 4,
                    status = TaskStatus.MIGRATED,
                    resolvedAt = Instant.parse("2026-11-30T12:00:00Z"),
                )

            repository().updateTask(task, updated)

            val payload = captureMap { captor -> Mockito.verify(taskDocument, times(1)).update(captor.capture()) }
            assertEquals(
                setOf("title", "sortOrder", "targetDate", "status", "resolvedAtEpochMillis", "updatedAt"),
                payload.keys,
            )
            assertEquals("Final title", payload["title"])
            assertEquals("2026-12-10", payload["targetDate"])
            assertEquals(TaskStatus.MIGRATED.name, payload["status"])
            assertEquals(updated.resolvedAt?.toEpochMilli(), payload["resolvedAtEpochMillis"])
        }

    @Test
    fun `createTask bootstraps journal meta when confirmed absent online`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val missingMetaSnapshot = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(missingMetaSnapshot.exists()).thenReturn(false)
            Mockito.`when`(metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(missingMetaSnapshot))
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())
            Mockito.`when`(metaDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository(connectivityRepository = onlineConnectivity).createTask(task)

            val metaPayload = captureMap { captor -> Mockito.verify(metaDocument).set(captor.capture()) }
            assertEquals("2026-11", metaPayload["activeYearMonth"])
            assertEquals(FieldValue.serverTimestamp(), metaPayload["createdAt"])
            assertEquals(FieldValue.serverTimestamp(), metaPayload["updatedAt"])
            assertFalse(metaPayload.containsKey("lastDailyReflectionDate"))
        }

    @Test
    fun `setLastDailyReflectionDate creates meta when confirmed absent and skips null clear`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val missingMetaSnapshot = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(missingMetaSnapshot.exists()).thenReturn(false)
            Mockito.`when`(metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(missingMetaSnapshot))
            Mockito.`when`(metaDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            val repo = repository(connectivityRepository = onlineConnectivity)
            repo.setLastDailyReflectionDate(null)
            Mockito.verify(metaDocument, Mockito.never()).set(Mockito.anyMap<String, Any>())
            Mockito.verify(metaDocument, Mockito.never()).update(Mockito.anyMap<String, Any>())

            repo.setLastDailyReflectionDate(LocalDate.of(2026, 11, 30))
            val metaPayload = captureMap { captor -> Mockito.verify(metaDocument).set(captor.capture()) }
            assertEquals("2026-11", metaPayload["activeYearMonth"])
            assertEquals("2026-11-30", metaPayload["lastDailyReflectionDate"])
            assertEquals(FieldValue.serverTimestamp(), metaPayload["createdAt"])
            assertEquals(FieldValue.serverTimestamp(), metaPayload["updatedAt"])
        }

    @Test
    fun `setLastDailyReflectionDate clears only the optional meta field`() =
        runTest {
            val snapshot = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(metaDocument.get(Source.CACHE)).thenReturn(Tasks.forResult(snapshot))
            Mockito.`when`(snapshot.exists()).thenReturn(true)
            Mockito.`when`(metaDocument.update(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository().setLastDailyReflectionDate(null)

            val payload = captureMap { captor -> Mockito.verify(metaDocument).update(captor.capture()) }
            assertEquals(FieldValue.delete(), payload["lastDailyReflectionDate"])
            assertEquals(FieldValue.serverTimestamp(), payload["updatedAt"])
            assertFalse(payload.containsKey("activeYearMonth"))
            assertFalse(payload.containsKey("createdAt"))
        }

    @Test
    fun `applyRollover returns Offline immediately without touching Firestore when offline`() =
        runTest {
            val result =
                repository().applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = emptyList(),
                    insertedTargetTasks = emptyList(),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                )

            assertEquals(RolloverCommitResult.Offline, result)
            Mockito.verify(db, Mockito.never()).batch()
        }

    @Test
    fun `applyRollover runs single-batch online rollover inside a Firestore transaction with OPEN preconditions`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val transaction = Mockito.mock(Transaction::class.java)
            val metaSnap = Mockito.mock(DocumentSnapshot::class.java)
            val closingSnap = Mockito.mock(DocumentSnapshot::class.java)
            val targetSnap = Mockito.mock(DocumentSnapshot::class.java)
            val targetDocument = Mockito.mock(DocumentReference::class.java)
            val targetTask =
                task.copy(
                    id = "task_2",
                    activeMonth = YearMonth.of(2026, 12),
                    carryoverCount = 1,
                    originTaskId = task.id,
                )
            Mockito.`when`(tasksCollection.document(targetTask.id)).thenReturn(targetDocument)
            Mockito.`when`(targetDocument.path).thenReturn("users/$uid/tasks/${targetTask.id}")
            Mockito.`when`(metaSnap.exists()).thenReturn(true)
            Mockito
                .`when`(
                    metaSnap.toObject(
                        FirestoreJournalMetaDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(FirestoreJournalMetaDto(activeYearMonth = "2026-11"))
            Mockito.`when`(closingSnap.exists()).thenReturn(true)
            Mockito.`when`(closingSnap.getString("status")).thenReturn(TaskStatus.OPEN.name)
            Mockito.`when`(targetSnap.exists()).thenReturn(false)

            Mockito.`when`(transaction.get(metaDocument)).thenReturn(metaSnap)
            Mockito.`when`(transaction.get(taskDocument)).thenReturn(closingSnap)
            Mockito.`when`(transaction.get(targetDocument)).thenReturn(targetSnap)
            Mockito
                .`when`(db.runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>()))
                .thenAnswer { invocation ->
                    val fn = invocation.getArgument<Transaction.Function<RolloverCommitResult>>(0)
                    Tasks.forResult(fn.apply(transaction))
                }

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks =
                        listOf(
                            task.copy(
                                status = TaskStatus.MIGRATED,
                                resolvedAt = Instant.parse("2026-11-30T12:00:00Z"),
                            ),
                        ),
                    insertedTargetTasks = listOf(targetTask),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                )

            assertEquals(RolloverCommitResult.Committed, result)
            val taskUpdates =
                captureMaps { captor ->
                    Mockito
                        .verify(transaction, times(2))
                        .update(Mockito.any(DocumentReference::class.java), captor.capture())
                }
            val createdTaskPayload =
                captureMap { captor ->
                    Mockito.verify(transaction).set(Mockito.eq(targetDocument), captor.capture())
                }
            assertEquals(TaskStatus.MIGRATED.name, taskUpdates[0]["status"])
            assertEquals(targetTask.title, createdTaskPayload["title"])
            assertEquals(1L, createdTaskPayload["carryoverCount"])
            assertEquals(task.id, createdTaskPayload["originTaskId"])
            assertEquals("2026-12", taskUpdates[1]["activeYearMonth"])
            assertEquals("2026-12-01", taskUpdates[1]["lastDailyReflectionDate"])
            assertEquals(FieldValue.serverTimestamp(), taskUpdates[1]["updatedAt"])
        }

    @Test
    fun `applyRollover transaction returns TasksChanged without writing when a closing task is no longer OPEN`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val transaction = Mockito.mock(Transaction::class.java)
            val metaSnap = Mockito.mock(DocumentSnapshot::class.java)
            val closingSnap = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(metaSnap.exists()).thenReturn(true)
            Mockito
                .`when`(
                    metaSnap.toObject(
                        FirestoreJournalMetaDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(FirestoreJournalMetaDto(activeYearMonth = "2026-11"))
            Mockito.`when`(closingSnap.exists()).thenReturn(true)
            Mockito.`when`(closingSnap.getString("status")).thenReturn(TaskStatus.DONE.name)
            Mockito.`when`(transaction.get(metaDocument)).thenReturn(metaSnap)
            Mockito.`when`(transaction.get(taskDocument)).thenReturn(closingSnap)
            Mockito
                .`when`(db.runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>()))
                .thenAnswer { invocation ->
                    val fn = invocation.getArgument<Transaction.Function<RolloverCommitResult>>(0)
                    Tasks.forResult(fn.apply(transaction))
                }

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks =
                        listOf(
                            task.copy(
                                status = TaskStatus.MIGRATED,
                                resolvedAt = Instant.parse("2026-11-30T12:00:00Z"),
                            ),
                        ),
                    insertedTargetTasks = emptyList(),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                )

            assertEquals(RolloverCommitResult.TasksChanged, result)
            Mockito
                .verify(transaction, Mockito.never())
                .update(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
            Mockito
                .verify(transaction, Mockito.never())
                .set(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `applyRollover transaction skips duplicate target create and skips meta write in catch-up mode`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val transaction = Mockito.mock(Transaction::class.java)
            val metaSnap = Mockito.mock(DocumentSnapshot::class.java)
            val closingSnap = Mockito.mock(DocumentSnapshot::class.java)
            val targetSnap = Mockito.mock(DocumentSnapshot::class.java)
            val targetDocument = Mockito.mock(DocumentReference::class.java)
            val targetTask =
                task.copy(
                    id = "deterministic-target",
                    activeMonth = YearMonth.of(2026, 12),
                    carryoverCount = 1,
                    originTaskId = task.id,
                )
            Mockito.`when`(tasksCollection.document(targetTask.id)).thenReturn(targetDocument)
            Mockito.`when`(metaSnap.exists()).thenReturn(true)
            Mockito
                .`when`(
                    metaSnap.toObject(
                        FirestoreJournalMetaDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(FirestoreJournalMetaDto(activeYearMonth = "2026-12"))
            Mockito.`when`(closingSnap.exists()).thenReturn(true)
            Mockito.`when`(closingSnap.getString("status")).thenReturn(TaskStatus.OPEN.name)
            Mockito.`when`(targetSnap.exists()).thenReturn(true)
            Mockito.`when`(transaction.get(metaDocument)).thenReturn(metaSnap)
            Mockito.`when`(transaction.get(taskDocument)).thenReturn(closingSnap)
            Mockito.`when`(transaction.get(targetDocument)).thenReturn(targetSnap)
            Mockito
                .`when`(db.runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>()))
                .thenAnswer { invocation ->
                    val fn = invocation.getArgument<Transaction.Function<RolloverCommitResult>>(0)
                    Tasks.forResult(fn.apply(transaction))
                }

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks =
                        listOf(
                            task.copy(
                                status = TaskStatus.MIGRATED,
                                resolvedAt = Instant.parse("2026-12-02T12:00:00Z"),
                            ),
                        ),
                    insertedTargetTasks = listOf(targetTask),
                    dailyReflectionDate = null,
                    advanceActiveMonth = false,
                )

            assertEquals(RolloverCommitResult.Committed, result)
            Mockito
                .verify(transaction, times(1))
                .update(Mockito.eq(taskDocument), Mockito.anyMap<String, Any>())
            Mockito
                .verify(transaction, Mockito.never())
                .update(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())
            Mockito
                .verify(transaction, Mockito.never())
                .set(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `observeActiveMonthTasks deduplicates identical consecutive snapshot emissions`() =
        runTest {
            val query = Mockito.mock(Query::class.java)
            val registration = Mockito.mock(ListenerRegistration::class.java)
            val firstSnapshot = Mockito.mock(QuerySnapshot::class.java)
            val duplicateSnapshot = Mockito.mock(QuerySnapshot::class.java)
            val updatedSnapshot = Mockito.mock(QuerySnapshot::class.java)

            val initialDto =
                FirestoreTaskDto(
                    id = task.id,
                    title = task.title,
                    status = TaskStatus.OPEN.name,
                    loggedDate = task.loggedDate.toString(),
                    activeMonth = task.activeMonth.toString(),
                    carryoverCount = task.carryoverCount.toLong(),
                    originTaskId = task.originTaskId,
                    sortOrder = task.sortOrder.toLong(),
                    clientCreatedAtEpochMillis = task.createdAt.toEpochMilli(),
                    createdAt = Timestamp(1_700_000_000L, 0),
                    updatedAt = Timestamp(1_700_000_100L, 0),
                )
            val updatedDto = initialDto.copy(status = TaskStatus.DONE.name)

            Mockito
                .`when`(tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-11"))
                .thenReturn(query)
            Mockito
                .`when`(
                    firstSnapshot.toObjects(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(listOf(initialDto))
            Mockito
                .`when`(
                    duplicateSnapshot.toObjects(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(listOf(initialDto))
            Mockito
                .`when`(
                    updatedSnapshot.toObjects(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(listOf(updatedDto))

            Mockito
                .`when`(
                    query.addSnapshotListener(
                        Mockito.any(java.util.concurrent.Executor::class.java),
                        Mockito.any(MetadataChanges::class.java),
                        Mockito.any<EventListener<QuerySnapshot>>(),
                    ),
                ).thenAnswer { invocation ->
                    val listener = invocation.getArgument<EventListener<QuerySnapshot>>(2)
                    listener.onEvent(firstSnapshot, null)
                    listener.onEvent(duplicateSnapshot, null)
                    listener.onEvent(updatedSnapshot, null)
                    registration
                }

            val emissions = repository().observeActiveMonthTasks(YearMonth.of(2026, 11)).take(2).toList()

            assertEquals(
                listOf(
                    listOf(task),
                    listOf(task.copy(status = TaskStatus.DONE)),
                ),
                emissions,
            )
            Mockito.verify(registration).remove()
        }

    @Test
    fun `setLastDailyReflectionDate ignores offline NOT_FOUND when meta existence is unknown`() =
        runTest {
            val fatalErrors = mutableListOf<Throwable>()
            val unavailable =
                FirebaseFirestoreException("cache miss", FirebaseFirestoreException.Code.UNAVAILABLE)
            val notFound =
                FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            Mockito.`when`(metaDocument.get(Source.CACHE)).thenReturn(Tasks.forException(unavailable))
            Mockito.`when`(metaDocument.update(Mockito.anyMap<String, Any>())).thenReturn(Tasks.forException(notFound))

            repository(onFatalWriteError = { fatalErrors += it })
                .setLastDailyReflectionDate(LocalDate.of(2026, 11, 30))

            assertTrue("Expected offline NOT_FOUND to be ignored, got: $fatalErrors", fatalErrors.isEmpty())
        }

    @Test
    fun `setLastDailyReflectionDate creates meta on online NOT_FOUND when date is non-null`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val fatalErrors = mutableListOf<Throwable>()
            val unavailable =
                FirebaseFirestoreException("transient lookup", FirebaseFirestoreException.Code.UNAVAILABLE)
            val notFound =
                FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            Mockito.`when`(metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forException(unavailable))
            Mockito.`when`(metaDocument.update(Mockito.anyMap<String, Any>())).thenReturn(Tasks.forException(notFound))
            Mockito.`when`(metaDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            val repo =
                repository(
                    connectivityRepository = onlineConnectivity,
                    onFatalWriteError = { fatalErrors += it },
                )
            repo.setLastDailyReflectionDate(null)
            Mockito.verify(metaDocument, Mockito.never()).set(Mockito.anyMap<String, Any>())
            assertTrue("Expected NOT_FOUND to be non-fatal on null clear, got: $fatalErrors", fatalErrors.isEmpty())

            repo.setLastDailyReflectionDate(LocalDate.of(2026, 11, 30))
            val metaPayload = captureMap { captor -> Mockito.verify(metaDocument).set(captor.capture()) }
            assertEquals("2026-11", metaPayload["activeYearMonth"])
            assertEquals("2026-11-30", metaPayload["lastDailyReflectionDate"])
            assertTrue("Expected NOT_FOUND recovery to be non-fatal, got: $fatalErrors", fatalErrors.isEmpty())
        }

    @Test
    fun `observeOpenTasksBeforeMonth queries OPEN tasks before cutoff and filters results`() =
        runTest {
            val query = Mockito.mock(Query::class.java)
            val registration = Mockito.mock(ListenerRegistration::class.java)
            val snapshot = Mockito.mock(QuerySnapshot::class.java)
            val openPriorDto =
                FirestoreTaskDto(
                    id = task.id,
                    title = task.title,
                    status = TaskStatus.OPEN.name,
                    loggedDate = task.loggedDate.toString(),
                    activeMonth = task.activeMonth.toString(),
                    carryoverCount = 0L,
                    sortOrder = task.sortOrder.toLong(),
                    clientCreatedAtEpochMillis = task.createdAt.toEpochMilli(),
                    createdAt = Timestamp(1_700_000_000L, 0),
                    updatedAt = Timestamp(1_700_000_100L, 0),
                )
            Mockito.`when`(tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(query)
            Mockito.`when`(query.whereLessThan("activeMonth", "2026-12")).thenReturn(query)
            Mockito
                .`when`(
                    snapshot.toObjects(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(listOf(openPriorDto))
            Mockito
                .`when`(
                    query.addSnapshotListener(
                        Mockito.any(java.util.concurrent.Executor::class.java),
                        Mockito.any(MetadataChanges::class.java),
                        Mockito.any<EventListener<QuerySnapshot>>(),
                    ),
                ).thenAnswer { invocation ->
                    val listener = invocation.getArgument<EventListener<QuerySnapshot>>(2)
                    listener.onEvent(snapshot, null)
                    registration
                }

            val emissions = repository().observeOpenTasksBeforeMonth(YearMonth.of(2026, 12)).take(1).toList()

            assertEquals(listOf(listOf(task)), emissions)
            Mockito.verify(registration).remove()
        }

    @Test
    fun `deleteAllUserData deletes journal meta first and wipes all task pages when online`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            Mockito.`when`(metaDocument.delete()).thenReturn(successfulWrite())

            val limitedQuery = Mockito.mock(Query::class.java)
            Mockito.`when`(tasksCollection.limit(450L)).thenReturn(limitedQuery)

            val taskDoc1 = Mockito.mock(DocumentSnapshot::class.java)
            val taskDoc2 = Mockito.mock(DocumentSnapshot::class.java)
            val ref1 = Mockito.mock(DocumentReference::class.java)
            val ref2 = Mockito.mock(DocumentReference::class.java)
            Mockito.`when`(taskDoc1.reference).thenReturn(ref1)
            Mockito.`when`(taskDoc2.reference).thenReturn(ref2)

            val firstPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(firstPage.isEmpty).thenReturn(false)
            Mockito.`when`(firstPage.documents).thenReturn(listOf(taskDoc1, taskDoc2))

            val emptyPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(emptyPage.isEmpty).thenReturn(true)

            Mockito
                .`when`(limitedQuery.get(Source.SERVER))
                .thenReturn(Tasks.forResult(firstPage), Tasks.forResult(emptyPage))

            val batch = Mockito.mock(WriteBatch::class.java)
            Mockito.`when`(db.batch()).thenReturn(batch)
            Mockito.`when`(batch.commit()).thenReturn(successfulWrite())

            repository(connectivityRepository = onlineConnectivity).deleteAllUserData()

            val inOrder = Mockito.inOrder(metaDocument, batch)
            inOrder.verify(metaDocument).delete()
            inOrder.verify(batch).delete(ref1)
            inOrder.verify(batch).delete(ref2)
            inOrder.verify(batch).commit()
            Mockito.verify(metaDocument, Mockito.never()).get(Mockito.any(Source::class.java))
        }

    @Test
    fun `deleteAllUserData deletes journal meta idempotently without pre-read and rejects when offline`() =
        runTest {
            val offlineError =
                runCatching {
                    repository().deleteAllUserData()
                }.exceptionOrNull()
            assertEquals(IllegalStateException::class.java, offlineError?.javaClass)

            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            Mockito.`when`(metaDocument.delete()).thenReturn(successfulWrite())

            val limitedQuery = Mockito.mock(Query::class.java)
            val emptyPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(emptyPage.isEmpty).thenReturn(true)
            Mockito.`when`(tasksCollection.limit(450L)).thenReturn(limitedQuery)
            Mockito.`when`(limitedQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(emptyPage))

            repository(connectivityRepository = onlineConnectivity).deleteAllUserData()

            Mockito.verify(metaDocument, Mockito.never()).get(Mockito.any(Source::class.java))
            Mockito.verify(metaDocument).delete()
            Mockito.verify(db, Mockito.never()).batch()
        }

    @Test
    fun `deleteAllUserData times out when a server write hangs`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val hangingDelete = TaskCompletionSource<Void>()
            Mockito.`when`(metaDocument.delete()).thenReturn(hangingDelete.task)

            val error =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        deleteUserDataStepTimeoutMillis = 1_000L,
                    ).deleteAllUserData()
                }.exceptionOrNull()

            assertTrue(
                "Expected TimeoutCancellationException when server delete hangs, got: $error",
                error is TimeoutCancellationException,
            )
        }

    @Test
    fun `fetchServerReflectionSnapshot reads meta and tasks strictly from Source SERVER`() =
        runTest {
            val metaSnapshot = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(metaSnapshot.exists()).thenReturn(true)
            Mockito
                .`when`(
                    metaSnapshot.toObject(
                        FirestoreJournalMetaDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(
                    FirestoreJournalMetaDto(
                        activeYearMonth = "2026-11",
                        lastDailyReflectionDate = "2026-11-26",
                    ),
                )
            Mockito.`when`(metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnapshot))

            val activeQuery = Mockito.mock(Query::class.java)
            val activeSnapshot = Mockito.mock(QuerySnapshot::class.java)
            val activeTaskDto =
                FirestoreTaskDto(
                    id = "nov_open",
                    title = "Active task",
                    status = TaskStatus.OPEN.name,
                    loggedDate = "2026-11-25",
                    activeMonth = "2026-11",
                    carryoverCount = 0L,
                    sortOrder = 0L,
                    clientCreatedAtEpochMillis = Instant.parse("2026-11-25T10:00:00Z").toEpochMilli(),
                    createdAt = Timestamp(Instant.parse("2026-11-25T10:00:00Z")),
                    updatedAt = Timestamp(Instant.parse("2026-11-25T10:00:00Z")),
                )
            val migratedTaskDto =
                FirestoreTaskDto(
                    id = "nov_migrated",
                    title = "Migrated task",
                    status = TaskStatus.MIGRATED.name,
                    loggedDate = "2026-11-20",
                    activeMonth = "2026-11",
                    carryoverCount = 0L,
                    sortOrder = 0L,
                    clientCreatedAtEpochMillis = Instant.parse("2026-11-20T10:00:00Z").toEpochMilli(),
                    createdAt = Timestamp(Instant.parse("2026-11-20T10:00:00Z")),
                    updatedAt = Timestamp(Instant.parse("2026-11-20T10:00:00Z")),
                )
            Mockito.`when`(tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-11")).thenReturn(activeQuery)
            Mockito.`when`(activeQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(activeSnapshot))
            Mockito
                .`when`(
                    activeSnapshot.toObjects(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(listOf(activeTaskDto, migratedTaskDto))

            val statusQuery = Mockito.mock(Query::class.java)
            val priorQuery = Mockito.mock(Query::class.java)
            val priorSnapshot = Mockito.mock(QuerySnapshot::class.java)
            val priorOpenDto =
                FirestoreTaskDto(
                    id = "oct_late",
                    title = "Late synced prior open task",
                    status = TaskStatus.OPEN.name,
                    loggedDate = "2026-10-29",
                    activeMonth = "2026-10",
                    carryoverCount = 0L,
                    sortOrder = 0L,
                    clientCreatedAtEpochMillis = Instant.parse("2026-10-29T10:00:00Z").toEpochMilli(),
                    createdAt = Timestamp(Instant.parse("2026-10-29T10:00:00Z")),
                    updatedAt = Timestamp(Instant.parse("2026-10-29T10:00:00Z")),
                )
            Mockito.`when`(tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(statusQuery)
            Mockito.`when`(statusQuery.whereLessThan("activeMonth", "2026-11")).thenReturn(priorQuery)
            Mockito.`when`(priorQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(priorSnapshot))
            Mockito
                .`when`(
                    priorSnapshot.toObjects(
                        FirestoreTaskDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ),
                ).thenReturn(listOf(priorOpenDto))

            val snapshot = repository().fetchServerReflectionSnapshot()

            assertEquals(YearMonth.of(2026, 11), snapshot.meta.activeYearMonth)
            assertEquals(LocalDate.of(2026, 11, 26), snapshot.meta.lastDailyReflectionDate)
            assertEquals(listOf("nov_open"), snapshot.activeTasks.map { it.id })
            assertEquals(listOf("oct_late"), snapshot.priorOpenTasks.map { it.id })
            Mockito.verify(metaDocument).get(Source.SERVER)
            Mockito.verify(activeQuery).get(Source.SERVER)
            Mockito.verify(priorQuery).get(Source.SERVER)
            Mockito.verify(metaDocument, Mockito.never()).get(Source.CACHE)
            Mockito.verify(activeQuery, Mockito.never()).get(Source.CACHE)
            Mockito.verify(priorQuery, Mockito.never()).get(Source.CACHE)
        }

    @Test
    fun `createTask reports diagnostic error exactly once on synchronous fatal online FirebaseException`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val fatalErrors = mutableListOf<Throwable>()
            val reportedErrors = mutableListOf<Throwable>()
            val permissionDenied =
                FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
            Mockito
                .`when`(
                    taskDocument.set(Mockito.anyMap<String, Any>()),
                ).thenReturn(Tasks.forException(permissionDenied))

            val thrown =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { fatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
                    ).createTask(task)
                }.exceptionOrNull()

            assertEquals(permissionDenied, thrown)
            assertEquals(1, fatalErrors.size)
            assertEquals(1, reportedErrors.size)
        }

    @Test
    fun `createTask reports diagnostic error exactly once on synchronous fatal online IllegalStateException`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val fatalErrors = mutableListOf<Throwable>()
            val reportedErrors = mutableListOf<Throwable>()
            val cacheFailure = IllegalStateException("cache failure")
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenReturn(Tasks.forException(cacheFailure))

            val thrown =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { fatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
                    ).createTask(task)
                }.exceptionOrNull()

            assertTrue(thrown is IllegalStateException)
            assertEquals("cache failure", thrown?.message)
            assertEquals(1, fatalErrors.size)
            assertEquals(1, reportedErrors.size)
        }

    @Test
    fun `createTask reports once on offline async fatal failure and zero times on online UNAVAILABLE`() =
        runTest {
            val offlineFatalErrors = mutableListOf<Throwable>()
            val offlineReportedErrors = mutableListOf<Throwable>()
            val permissionDenied =
                FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
            Mockito
                .`when`(
                    taskDocument.set(Mockito.anyMap<String, Any>()),
                ).thenReturn(Tasks.forException(permissionDenied))

            repository(
                onFatalWriteError = { offlineFatalErrors += it },
                diagnosticReporter = { _, _, error, _ -> offlineReportedErrors += error },
            ).createTask(task)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, offlineFatalErrors.size)
            assertEquals(1, offlineReportedErrors.size)

            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val onlineFatalErrors = mutableListOf<Throwable>()
            val onlineReportedErrors = mutableListOf<Throwable>()
            val unavailable =
                FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE)
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenReturn(Tasks.forException(unavailable))

            val thrown =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { onlineFatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> onlineReportedErrors += error },
                    ).createTask(task)
                }.exceptionOrNull()

            assertEquals(unavailable, thrown)
            assertTrue(onlineFatalErrors.isEmpty())
            assertTrue(onlineReportedErrors.isEmpty())
        }

    @Test
    fun `setLastDailyReflectionDate logs once on online NOT_FOUND when meta was known to exist`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val fatalErrors = mutableListOf<Throwable>()
            val reportedErrors = mutableListOf<Throwable>()
            val existingMetaSnapshot = Mockito.mock(DocumentSnapshot::class.java)
            val notFound =
                FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            Mockito.`when`(existingMetaSnapshot.exists()).thenReturn(true)
            Mockito.`when`(metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(existingMetaSnapshot))
            Mockito.`when`(metaDocument.update(Mockito.anyMap<String, Any>())).thenReturn(Tasks.forException(notFound))
            Mockito.`when`(metaDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository(
                connectivityRepository = onlineConnectivity,
                onFatalWriteError = { fatalErrors += it },
                diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
            ).setLastDailyReflectionDate(LocalDate.of(2026, 11, 30))

            assertEquals(1, fatalErrors.size)
            assertEquals(1, reportedErrors.size)
        }

    @Test
    fun `setLastDailyReflectionDate skips logging on online NOT_FOUND when user changed mid-write`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val fatalErrors = mutableListOf<Throwable>()
            val reportedErrors = mutableListOf<Throwable>()
            val existingMetaSnapshot = Mockito.mock(DocumentSnapshot::class.java)
            val notFound =
                FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            Mockito.`when`(existingMetaSnapshot.exists()).thenReturn(true)
            Mockito.`when`(metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(existingMetaSnapshot))
            Mockito.`when`(metaDocument.update(Mockito.anyMap<String, Any>())).thenAnswer {
                Mockito.`when`(user.uid).thenReturn("bob_uid_456")
                Tasks.forException<Void>(notFound)
            }

            repository(
                connectivityRepository = onlineConnectivity,
                onFatalWriteError = { fatalErrors += it },
                diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
            ).setLastDailyReflectionDate(null)

            assertTrue("Expected no fatal crash after user change, got: $fatalErrors", fatalErrors.isEmpty())
            assertTrue(
                "Expected no diagnostic report after user change, got: $reportedErrors",
                reportedErrors.isEmpty(),
            )
        }

    @Test
    fun `createTask reports once on online IOException and wrapped fatal Firestore cancellation`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val ioFatalErrors = mutableListOf<Throwable>()
            val ioReportedErrors = mutableListOf<Throwable>()
            val ioFailure = IOException("SQLite disk I/O error")
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenReturn(Tasks.forException(ioFailure))

            val ioThrown =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { ioFatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> ioReportedErrors += error },
                    ).createTask(task)
                }.exceptionOrNull()

            assertTrue(ioThrown is IOException)
            assertEquals(1, ioFatalErrors.size)
            assertEquals(1, ioReportedErrors.size)

            val wrappedFatalErrors = mutableListOf<Throwable>()
            val wrappedReportedErrors = mutableListOf<Throwable>()
            val wrappedFailure =
                CancellationException(
                    "stream aborted",
                    FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
                )
            Mockito
                .`when`(taskDocument.set(Mockito.anyMap<String, Any>()))
                .thenReturn(Tasks.forException(wrappedFailure))

            val wrappedThrown =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { wrappedFatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> wrappedReportedErrors += error },
                    ).createTask(task)
                }.exceptionOrNull()

            assertTrue(wrappedThrown is CancellationException)
            assertEquals(1, wrappedFatalErrors.size)
            assertEquals(1, wrappedReportedErrors.size)
        }

    @Test
    fun `applyRollover transaction creates journal meta when meta snapshot does not exist yet`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val transaction = Mockito.mock(Transaction::class.java)
            val metaSnap = Mockito.mock(DocumentSnapshot::class.java)
            val closingSnap = Mockito.mock(DocumentSnapshot::class.java)
            val targetSnap = Mockito.mock(DocumentSnapshot::class.java)
            val targetDocument = Mockito.mock(DocumentReference::class.java)
            val targetTask =
                task.copy(
                    id = "task_2",
                    activeMonth = YearMonth.of(2026, 12),
                    carryoverCount = 1,
                    originTaskId = task.id,
                )
            Mockito.`when`(tasksCollection.document(targetTask.id)).thenReturn(targetDocument)
            Mockito.`when`(metaSnap.exists()).thenReturn(false)
            Mockito.`when`(closingSnap.exists()).thenReturn(true)
            Mockito.`when`(closingSnap.getString("status")).thenReturn(TaskStatus.OPEN.name)
            Mockito.`when`(targetSnap.exists()).thenReturn(false)
            Mockito.`when`(transaction.get(metaDocument)).thenReturn(metaSnap)
            Mockito.`when`(transaction.get(taskDocument)).thenReturn(closingSnap)
            Mockito.`when`(transaction.get(targetDocument)).thenReturn(targetSnap)
            Mockito
                .`when`(db.runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>()))
                .thenAnswer { invocation ->
                    val fn = invocation.getArgument<Transaction.Function<RolloverCommitResult>>(0)
                    Tasks.forResult(fn.apply(transaction))
                }

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks =
                        listOf(
                            task.copy(
                                status = TaskStatus.MIGRATED,
                                resolvedAt = Instant.parse("2026-11-30T12:00:00Z"),
                            ),
                        ),
                    insertedTargetTasks = listOf(targetTask),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                    advanceActiveMonth = true,
                )

            assertEquals(RolloverCommitResult.Committed, result)
            val metaPayload =
                captureMap { captor ->
                    Mockito.verify(transaction).set(Mockito.eq(metaDocument), captor.capture())
                }
            assertEquals("2026-12", metaPayload["activeYearMonth"])
            assertEquals("2026-12-01", metaPayload["lastDailyReflectionDate"])
            assertEquals(FieldValue.serverTimestamp(), metaPayload["createdAt"])
            assertEquals(FieldValue.serverTimestamp(), metaPayload["updatedAt"])
            Mockito
                .verify(transaction, Mockito.never())
                .update(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `applyRollover chunked batches respect MetaExistence tri-state when writes exceed transaction limit`() =
        runTest {
            val onlineConnectivity =
                object : ConnectivityRepository {
                    override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                    override fun isCurrentlyOffline(): Boolean = false
                }
            val closingTasks =
                (1..451).map { index ->
                    task.copy(
                        id = "task_$index",
                        status = TaskStatus.DONE,
                        resolvedAt = Instant.parse("2026-11-30T12:00:00Z"),
                    )
                }
            Mockito.`when`(tasksCollection.document(Mockito.anyString())).thenReturn(taskDocument)

            // Case A: CONFIRMED_ABSENT creates meta via batch.set with createdAt
            val absentSnapshot = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(absentSnapshot.exists()).thenReturn(false)
            Mockito.`when`(metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(absentSnapshot))
            val batchAbsent1 = Mockito.mock(WriteBatch::class.java)
            val batchAbsent2 = Mockito.mock(WriteBatch::class.java)
            Mockito.`when`(batchAbsent1.commit()).thenReturn(successfulWrite())
            Mockito.`when`(batchAbsent2.commit()).thenReturn(successfulWrite())
            Mockito.`when`(db.batch()).thenReturn(batchAbsent1, batchAbsent2)

            val absentResult =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = closingTasks,
                    insertedTargetTasks = emptyList(),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                    advanceActiveMonth = true,
                )

            assertEquals(RolloverCommitResult.Committed, absentResult)
            val createMetaPayload =
                captureMap { captor ->
                    Mockito.verify(batchAbsent2).set(Mockito.eq(metaDocument), captor.capture())
                }
            assertEquals("2026-12", createMetaPayload["activeYearMonth"])
            assertEquals("2026-12-01", createMetaPayload["lastDailyReflectionDate"])
            assertEquals(FieldValue.serverTimestamp(), createMetaPayload["createdAt"])
            assertEquals(FieldValue.serverTimestamp(), createMetaPayload["updatedAt"])
            Mockito
                .verify(batchAbsent2, Mockito.never())
                .update(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())

            // Case B: UNKNOWN updates meta without createdAt and ignores NOT_FOUND on final commit
            val fatalErrors = mutableListOf<Throwable>()
            val unavailable =
                FirebaseFirestoreException("transient lookup", FirebaseFirestoreException.Code.UNAVAILABLE)
            val notFound =
                FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            Mockito.`when`(metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forException(unavailable))
            val batchUnknown1 = Mockito.mock(WriteBatch::class.java)
            val batchUnknown2 = Mockito.mock(WriteBatch::class.java)
            Mockito.`when`(batchUnknown1.commit()).thenReturn(successfulWrite())
            Mockito.`when`(batchUnknown2.commit()).thenReturn(Tasks.forException(notFound))
            Mockito.`when`(db.batch()).thenReturn(batchUnknown1, batchUnknown2)

            val thrown =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { fatalErrors += it },
                    ).applyRollover(
                        targetMonth = YearMonth.of(2026, 12),
                        updatedClosingTasks = closingTasks,
                        insertedTargetTasks = emptyList(),
                        dailyReflectionDate = LocalDate.of(2026, 12, 1),
                        advanceActiveMonth = true,
                    )
                }.exceptionOrNull()

            assertEquals(notFound, thrown)
            assertTrue("Expected NOT_FOUND to be non-fatal when MetaExistence is UNKNOWN", fatalErrors.isEmpty())
            val updateMetaPayload =
                captureMap { captor ->
                    Mockito.verify(batchUnknown2).update(Mockito.eq(metaDocument), captor.capture())
                }
            assertEquals("2026-12", updateMetaPayload["activeYearMonth"])
            assertEquals("2026-12-01", updateMetaPayload["lastDailyReflectionDate"])
            assertFalse(updateMetaPayload.containsKey("createdAt"))
            Mockito
                .verify(batchUnknown2, Mockito.never())
                .set(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())
        }

    private fun repository(
        scopedUserId: String? = uid,
        connectivityRepository: ConnectivityRepository = offlineConnectivity,
        onFatalWriteError: (Throwable) -> Unit = {},
        deleteUserDataStepTimeoutMillis: Long = 30_000L,
        diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
    ): FirestoreTaskRepository =
        FirestoreTaskRepository(
            db = db,
            clockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 30)),
            connectivityRepository = connectivityRepository,
            scopedUserId = scopedUserId,
            auth = auth,
            onFatalWriteError = onFatalWriteError,
            deleteUserDataStepTimeoutMillis = deleteUserDataStepTimeoutMillis,
            diagnosticReporter = diagnosticReporter,
        )

    private fun successfulWrite() = Tasks.forResult<Void>(null)

    private fun captureMap(verify: (ArgumentCaptor<Map<String, Any>>) -> Unit): Map<String, Any> =
        captureMaps { captor -> verify(captor) }.single()

    @Suppress("UNCHECKED_CAST")
    private fun captureMaps(verify: (ArgumentCaptor<Map<String, Any>>) -> Unit): List<Map<String, Any>> {
        val captor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, Any>>
        verify(captor)
        return captor.allValues
    }
}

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
import com.google.firebase.firestore.FieldPath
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
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.remote.FirestoreJournalMetaDto
import net.neoturbine.seshat.data.remote.FirestoreTaskDto
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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
import java.util.concurrent.Executor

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
    private val archivedMonthsCollection = Mockito.mock(CollectionReference::class.java)
    private val taskDocument = Mockito.mock(DocumentReference::class.java)
    private val metaDocument = Mockito.mock(DocumentReference::class.java)
    private val offlineConnectivity = FakeConnectivityRepository(initialOffline = true)
    private val onlineConnectivity = FakeConnectivityRepository(initialOffline = false)

    private val task =
        testTask(
            id = "task_1",
            title = "Draft monthly goals",
            loggedDate = LocalDate.of(2026, 11, 29),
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
        Mockito.`when`(userDocument.collection("archived_months")).thenReturn(archivedMonthsCollection)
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
                taskDto(
                    status = TaskStatus.DONE,
                    targetDate = "2026-12-05",
                    carryoverCount = 1L,
                    originTaskId = "origin_task",
                    resolvedAtEpochMillis = 1_795_976_400_000L,
                    sortOrder = 7L,
                )
            Mockito.`when`(taskDocument.get(Source.CACHE)).thenReturn(Tasks.forResult(snapshot))
            Mockito.`when`(snapshot.exists()).thenReturn(true)
            Mockito
                .`when`(
                    snapshot.toObject(FirestoreTaskDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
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
                runBlocking { repository(scopedUserId = uid).getTaskById(task.id) }
            }

        assertEquals("Signed-in user changed; refusing cross-user Firestore operation.", error.message)
        Mockito.verifyNoInteractions(db)
    }

    @Test
    fun `getOpenTasksBeforeMonth maps task documents and filters non-open results`() =
        runTest {
            val query = Mockito.mock(Query::class.java)
            val querySnapshot =
                stubQuerySnapshot(
                    taskDto(),
                    taskDto(id = "task_done", title = "Resolved item", status = TaskStatus.DONE),
                )
            Mockito.`when`(tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(query)
            Mockito.`when`(query.whereLessThan("activeMonth", "2026-12")).thenReturn(query)
            Mockito.`when`(query.get(Source.CACHE)).thenReturn(Tasks.forResult(querySnapshot))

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
            stubMetaGet(Source.DEFAULT, exists = false)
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
            stubMetaGet(Source.DEFAULT, exists = false)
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
            stubMetaGet(Source.CACHE, exists = true)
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
            val targetTask =
                task.copy(
                    id = "task_2",
                    activeMonth = YearMonth.of(2026, 12),
                    carryoverCount = 1,
                    originTaskId = task.id,
                )
            val targetDocument = stubTaskDocument(targetTask.id)
            val transaction =
                stubTransaction(
                    metaSnap = stubMetaSnapshot(activeYearMonth = "2026-11"),
                    closingStatus = TaskStatus.OPEN,
                    targetDocument = targetDocument,
                    targetExists = false,
                )

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = listOf(migratedClosingTask()),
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
            val transaction =
                stubTransaction(
                    metaSnap = stubMetaSnapshot(activeYearMonth = "2026-11"),
                    closingStatus = TaskStatus.DONE,
                )

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = listOf(migratedClosingTask()),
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
            val targetTask =
                task.copy(
                    id = "deterministic-target",
                    activeMonth = YearMonth.of(2026, 12),
                    carryoverCount = 1,
                    originTaskId = task.id,
                )
            val targetDocument = stubTaskDocument(targetTask.id)
            val transaction =
                stubTransaction(
                    metaSnap = stubMetaSnapshot(activeYearMonth = "2026-12"),
                    closingStatus = TaskStatus.OPEN,
                    targetDocument = targetDocument,
                    targetExists = true,
                )

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = listOf(migratedClosingTask(Instant.parse("2026-12-02T12:00:00Z"))),
                    insertedTargetTasks = listOf(targetTask),
                    dailyReflectionDate = null,
                    advanceActiveMonth = false,
                )

            assertEquals(RolloverCommitResult.Committed, result)
            Mockito.verify(transaction, times(1)).update(Mockito.eq(taskDocument), Mockito.anyMap<String, Any>())
            Mockito.verify(transaction, Mockito.never()).update(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())
            Mockito
                .verify(transaction, Mockito.never())
                .set(Mockito.any(DocumentReference::class.java), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `observeActiveMonthTasks deduplicates identical consecutive snapshot emissions`() =
        runTest {
            val query = Mockito.mock(Query::class.java)
            val initialDto = taskDto()
            val updatedDto = initialDto.copy(status = TaskStatus.DONE.name)
            Mockito.`when`(tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-11")).thenReturn(query)
            val registration =
                stubSnapshotListener(
                    query,
                    stubQuerySnapshot(initialDto),
                    stubQuerySnapshot(initialDto),
                    stubQuerySnapshot(updatedDto),
                )

            val emissions = repository().observeActiveMonthTasks(YearMonth.of(2026, 11)).take(2).toList()

            assertEquals(listOf(listOf(task), listOf(task.copy(status = TaskStatus.DONE))), emissions)
            Mockito.verify(registration).remove()
        }

    @Test
    fun `setLastDailyReflectionDate ignores offline NOT_FOUND when meta existence is unknown`() =
        runTest {
            val fatalErrors = mutableListOf<Throwable>()
            val unavailable = FirebaseFirestoreException("cache miss", FirebaseFirestoreException.Code.UNAVAILABLE)
            val notFound = FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            Mockito.`when`(metaDocument.get(Source.CACHE)).thenReturn(Tasks.forException(unavailable))
            Mockito.`when`(metaDocument.update(Mockito.anyMap<String, Any>())).thenReturn(Tasks.forException(notFound))

            repository(onFatalWriteError = { fatalErrors += it }).setLastDailyReflectionDate(LocalDate.of(2026, 11, 30))

            assertTrue("Expected offline NOT_FOUND to be ignored, got: $fatalErrors", fatalErrors.isEmpty())
        }

    @Test
    fun `setLastDailyReflectionDate creates meta on online NOT_FOUND when date is non-null`() =
        runTest {
            val fatalErrors = mutableListOf<Throwable>()
            val unavailable =
                FirebaseFirestoreException("transient lookup", FirebaseFirestoreException.Code.UNAVAILABLE)
            val notFound = FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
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
            Mockito.`when`(tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(query)
            Mockito.`when`(query.whereLessThan("activeMonth", "2026-12")).thenReturn(query)
            val registration = stubSnapshotListener(query, stubQuerySnapshot(taskDto()))

            val emissions = repository().observeOpenTasksBeforeMonth(YearMonth.of(2026, 12)).take(1).toList()

            assertEquals(listOf(listOf(task)), emissions)
            Mockito.verify(registration).remove()
        }

    @Test
    fun `deleteAllUserData deletes journal meta first and wipes all task pages when online`() =
        runTest {
            Mockito.`when`(metaDocument.delete()).thenReturn(successfulWrite())

            val limitedQuery = Mockito.mock(Query::class.java)
            Mockito.`when`(tasksCollection.limit(450L)).thenReturn(limitedQuery)

            val taskDoc1 = Mockito.mock(DocumentSnapshot::class.java)
            val taskDoc2 = Mockito.mock(DocumentSnapshot::class.java)
            val ref1 = Mockito.mock(DocumentReference::class.java)
            val ref2 = Mockito.mock(DocumentReference::class.java)
            Mockito.`when`(taskDoc1.reference).thenReturn(ref1)
            Mockito.`when`(taskDoc2.reference).thenReturn(ref2)

            val archivedLimitQuery = Mockito.mock(Query::class.java)
            val archivedDoc = Mockito.mock(DocumentSnapshot::class.java)
            val archivedRef = Mockito.mock(DocumentReference::class.java)
            Mockito.`when`(archivedDoc.reference).thenReturn(archivedRef)
            val archivedPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(archivedPage.isEmpty).thenReturn(false)
            Mockito.`when`(archivedPage.documents).thenReturn(listOf(archivedDoc))
            val archivedEmptyPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(archivedEmptyPage.isEmpty).thenReturn(true)
            Mockito.`when`(archivedMonthsCollection.limit(450L)).thenReturn(archivedLimitQuery)
            Mockito
                .`when`(archivedLimitQuery.get(Source.SERVER))
                .thenReturn(Tasks.forResult(archivedPage), Tasks.forResult(archivedEmptyPage))

            val firstPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(firstPage.isEmpty).thenReturn(false)
            Mockito.`when`(firstPage.documents).thenReturn(listOf(taskDoc1, taskDoc2))

            val emptyPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(emptyPage.isEmpty).thenReturn(true)
            Mockito
                .`when`(limitedQuery.get(Source.SERVER))
                .thenReturn(Tasks.forResult(firstPage), Tasks.forResult(emptyPage))

            val archivedBatch = Mockito.mock(WriteBatch::class.java)
            val batch = Mockito.mock(WriteBatch::class.java)
            Mockito.`when`(db.batch()).thenReturn(archivedBatch, batch)
            Mockito.`when`(archivedBatch.commit()).thenReturn(successfulWrite())
            Mockito.`when`(batch.commit()).thenReturn(successfulWrite())

            repository(connectivityRepository = onlineConnectivity).deleteAllUserData()

            val inOrder = Mockito.inOrder(metaDocument, archivedBatch, batch)
            inOrder.verify(metaDocument).delete()
            inOrder.verify(archivedBatch).delete(archivedRef)
            inOrder.verify(archivedBatch).commit()
            inOrder.verify(batch).delete(ref1)
            inOrder.verify(batch).delete(ref2)
            inOrder.verify(batch).commit()
            Mockito.verify(metaDocument, Mockito.never()).get(Mockito.any(Source::class.java))
        }

    @Test
    fun `deleteAllUserData deletes journal meta idempotently without pre-read and rejects when offline`() =
        runTest {
            val offlineError = runCatching { repository().deleteAllUserData() }.exceptionOrNull()
            assertEquals(IllegalStateException::class.java, offlineError?.javaClass)

            Mockito.`when`(metaDocument.delete()).thenReturn(successfulWrite())
            val archivedLimitedQuery = Mockito.mock(Query::class.java)
            val limitedQuery = Mockito.mock(Query::class.java)
            val emptyPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(emptyPage.isEmpty).thenReturn(true)
            Mockito.`when`(archivedMonthsCollection.limit(450L)).thenReturn(archivedLimitedQuery)
            Mockito.`when`(archivedLimitedQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(emptyPage))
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
            val metaSnapshot = stubMetaSnapshot(activeYearMonth = "2026-11", lastDailyReflectionDate = "2026-11-26")
            Mockito.`when`(metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnapshot))

            val activeQuery = Mockito.mock(Query::class.java)
            val activeSnapshot =
                stubQuerySnapshot(
                    taskDto(id = "nov_open", title = "Active task", loggedDate = "2026-11-25", activeMonth = "2026-11"),
                    taskDto(
                        id = "nov_migrated",
                        title = "Migrated task",
                        status = TaskStatus.MIGRATED,
                        loggedDate = "2026-11-20",
                        activeMonth = "2026-11",
                    ),
                )
            Mockito.`when`(tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-11")).thenReturn(activeQuery)
            Mockito.`when`(activeQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(activeSnapshot))

            val statusQuery = Mockito.mock(Query::class.java)
            val priorQuery = Mockito.mock(Query::class.java)
            val priorSnapshot =
                stubQuerySnapshot(
                    taskDto(
                        id = "oct_late",
                        title = "Late synced prior open task",
                        loggedDate = "2026-10-29",
                        activeMonth = "2026-10",
                    ),
                )
            Mockito.`when`(tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(statusQuery)
            Mockito.`when`(statusQuery.whereLessThan("activeMonth", "2026-11")).thenReturn(priorQuery)
            Mockito.`when`(priorQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(priorSnapshot))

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
    fun `fetchJournalExportData paginates all server tasks and returns meta strictly from Source SERVER`() =
        runTest {
            val metaSnapshot = stubMetaSnapshot(activeYearMonth = "2026-12", lastDailyReflectionDate = "2026-12-24")
            Mockito.`when`(metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnapshot))

            val archivedOrdered = Mockito.mock(Query::class.java)
            val archivedPage1Query = Mockito.mock(Query::class.java)
            val archivedPage2Start = Mockito.mock(Query::class.java)
            val archivedPage2Query = Mockito.mock(Query::class.java)
            val archivedOctDoc = stubArchivedMonthSnapshot("2026-10")
            val archivedPage1 = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(archivedPage1.isEmpty).thenReturn(false)
            Mockito.`when`(archivedPage1.documents).thenReturn(listOf(archivedOctDoc))
            val archivedEmptyPage = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(archivedEmptyPage.isEmpty).thenReturn(true)
            Mockito.`when`(archivedEmptyPage.documents).thenReturn(emptyList())
            Mockito.`when`(archivedMonthsCollection.orderBy(FieldPath.documentId())).thenReturn(archivedOrdered)
            Mockito.`when`(archivedOrdered.limit(1L)).thenReturn(archivedPage1Query)
            Mockito.`when`(archivedPage1Query.get(Source.SERVER)).thenReturn(Tasks.forResult(archivedPage1))
            Mockito.`when`(archivedOrdered.startAfter(archivedOctDoc)).thenReturn(archivedPage2Start)
            Mockito.`when`(archivedPage2Start.limit(1L)).thenReturn(archivedPage2Query)
            Mockito.`when`(archivedPage2Query.get(Source.SERVER)).thenReturn(Tasks.forResult(archivedEmptyPage))

            val orderedQuery = Mockito.mock(Query::class.java)
            val firstPageQuery = Mockito.mock(Query::class.java)
            val secondPageStartQuery = Mockito.mock(Query::class.java)
            val secondPageQuery = Mockito.mock(Query::class.java)

            val doc1 = Mockito.mock(DocumentSnapshot::class.java)
            val doc2 = Mockito.mock(DocumentSnapshot::class.java)
            val task1Dto =
                taskDto(
                    id = "task_1",
                    title = "October migrated",
                    status = TaskStatus.MIGRATED,
                    loggedDate = "2026-10-12",
                    activeMonth = "2026-10",
                )
            val task2Dto =
                taskDto(
                    id = "task_2",
                    title = "December open",
                    status = TaskStatus.OPEN,
                    loggedDate = "2026-12-01",
                    activeMonth = "2026-12",
                )

            val page1 = stubQuerySnapshot(task1Dto)
            Mockito.`when`(page1.size()).thenReturn(1)
            Mockito.`when`(page1.isEmpty).thenReturn(false)
            Mockito.`when`(page1.documents).thenReturn(listOf(doc1))

            val page2 = stubQuerySnapshot(task2Dto)
            Mockito.`when`(page2.size()).thenReturn(1)
            Mockito.`when`(page2.isEmpty).thenReturn(false)
            Mockito.`when`(page2.documents).thenReturn(listOf(doc2))

            val emptyPage = stubQuerySnapshot()
            Mockito.`when`(emptyPage.size()).thenReturn(0)
            Mockito.`when`(emptyPage.isEmpty).thenReturn(true)
            Mockito.`when`(emptyPage.documents).thenReturn(emptyList())

            val thirdPageStartQuery = Mockito.mock(Query::class.java)
            val thirdPageQuery = Mockito.mock(Query::class.java)

            Mockito.`when`(tasksCollection.orderBy(FieldPath.documentId())).thenReturn(orderedQuery)
            Mockito.`when`(orderedQuery.limit(1L)).thenReturn(firstPageQuery)
            Mockito.`when`(firstPageQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(page1))
            Mockito.`when`(orderedQuery.startAfter(doc1)).thenReturn(secondPageStartQuery)
            Mockito.`when`(secondPageStartQuery.limit(1L)).thenReturn(secondPageQuery)
            Mockito.`when`(secondPageQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(page2))
            Mockito.`when`(orderedQuery.startAfter(doc2)).thenReturn(thirdPageStartQuery)
            Mockito.`when`(thirdPageStartQuery.limit(1L)).thenReturn(thirdPageQuery)
            Mockito.`when`(thirdPageQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(emptyPage))

            val data =
                repository(
                    connectivityRepository = onlineConnectivity,
                    exportPageSize = 1L,
                ).fetchJournalExportData()

            assertEquals(YearMonth.of(2026, 12), data.journalMeta?.activeYearMonth)
            assertEquals(LocalDate.of(2026, 12, 24), data.journalMeta?.lastDailyReflectionDate)
            assertEquals(listOf(YearMonth.of(2026, 10)), data.archivedMonths)
            assertEquals(listOf("task_1", "task_2"), data.tasks.map { it.id })
            Mockito.verify(metaDocument).get(Source.SERVER)
            Mockito.verify(firstPageQuery).get(Source.SERVER)
            Mockito.verify(secondPageQuery).get(Source.SERVER)
            Mockito.verify(thirdPageQuery).get(Source.SERVER)
        }

    @Test
    fun `fetchJournalExportData returns null meta when absent rejects offline and times out cleanly`() =
        runTest {
            val offlineError = runCatching { repository().fetchJournalExportData() }.exceptionOrNull()
            assertEquals(IllegalStateException::class.java, offlineError?.javaClass)

            val missingMeta = stubMetaSnapshot(exists = false)
            Mockito.`when`(metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(missingMeta))
            val archivedOrdered = Mockito.mock(Query::class.java)
            val archivedPageQuery = Mockito.mock(Query::class.java)
            val orderedQuery = Mockito.mock(Query::class.java)
            val pageQuery = Mockito.mock(Query::class.java)
            val emptyPage = stubQuerySnapshot()
            Mockito.`when`(emptyPage.size()).thenReturn(0)
            Mockito.`when`(emptyPage.isEmpty).thenReturn(true)
            Mockito.`when`(emptyPage.documents).thenReturn(emptyList())
            Mockito.`when`(archivedMonthsCollection.orderBy(FieldPath.documentId())).thenReturn(archivedOrdered)
            Mockito.`when`(archivedOrdered.limit(500L)).thenReturn(archivedPageQuery)
            Mockito.`when`(archivedPageQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(emptyPage))
            Mockito.`when`(tasksCollection.orderBy(FieldPath.documentId())).thenReturn(orderedQuery)
            Mockito.`when`(orderedQuery.limit(500L)).thenReturn(pageQuery)
            Mockito.`when`(pageQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(emptyPage))

            val emptyData = repository(connectivityRepository = onlineConnectivity).fetchJournalExportData()
            assertEquals(null, emptyData.journalMeta)
            assertTrue(emptyData.archivedMonths.isEmpty())
            assertTrue(emptyData.tasks.isEmpty())

            val hangingMeta = TaskCompletionSource<DocumentSnapshot>()
            Mockito.`when`(metaDocument.get(Source.SERVER)).thenReturn(hangingMeta.task)
            val timeoutError =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        exportStepTimeoutMillis = 1_000L,
                    ).fetchJournalExportData()
                }.exceptionOrNull()
            assertTrue(
                "Expected TimeoutCancellationException when server export hangs, got: $timeoutError",
                timeoutError is TimeoutCancellationException,
            )
        }

    @Test
    fun `createTask reports diagnostic error exactly once on synchronous fatal online FirebaseException`() =
        runTest {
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
            assertSame(permissionDenied, offlineReportedErrors.single())

            val onlineFatalErrors = mutableListOf<Throwable>()
            val onlineReportedErrors = mutableListOf<Throwable>()
            val unavailable = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE)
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
            val fatalErrors = mutableListOf<Throwable>()
            val reportedErrors = mutableListOf<Throwable>()
            val notFound = FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            stubMetaGet(Source.DEFAULT, exists = true)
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
            val fatalErrors = mutableListOf<Throwable>()
            val reportedErrors = mutableListOf<Throwable>()
            val notFound = FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
            stubMetaGet(Source.DEFAULT, exists = true)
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
                .`when`(
                    taskDocument.set(Mockito.anyMap<String, Any>()),
                ).thenReturn(Tasks.forException(wrappedFailure))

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
            val targetTask =
                task.copy(
                    id = "task_2",
                    activeMonth = YearMonth.of(2026, 12),
                    carryoverCount = 1,
                    originTaskId = task.id,
                )
            val targetDocument = stubTaskDocument(targetTask.id)
            val transaction =
                stubTransaction(
                    metaSnap = stubMetaSnapshot(exists = false),
                    closingStatus = TaskStatus.OPEN,
                    targetDocument = targetDocument,
                    targetExists = false,
                )

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = listOf(migratedClosingTask()),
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
            Mockito.verify(transaction, Mockito.never()).update(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `applyRollover chunked batches respect MetaExistence tri-state when writes exceed transaction limit`() =
        runTest {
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
            stubMetaGet(Source.DEFAULT, exists = false)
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
                captureMap { captor -> Mockito.verify(batchAbsent2).set(Mockito.eq(metaDocument), captor.capture()) }
            assertEquals("2026-12", createMetaPayload["activeYearMonth"])
            assertEquals("2026-12-01", createMetaPayload["lastDailyReflectionDate"])
            assertEquals(FieldValue.serverTimestamp(), createMetaPayload["createdAt"])
            assertEquals(FieldValue.serverTimestamp(), createMetaPayload["updatedAt"])
            Mockito
                .verify(
                    batchAbsent2,
                    Mockito.never(),
                ).update(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())

            // Case B: UNKNOWN updates meta without createdAt and ignores NOT_FOUND on final commit
            val fatalErrors = mutableListOf<Throwable>()
            val unavailable =
                FirebaseFirestoreException("transient lookup", FirebaseFirestoreException.Code.UNAVAILABLE)
            val notFound = FirebaseFirestoreException("missing meta", FirebaseFirestoreException.Code.NOT_FOUND)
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
            Mockito.verify(batchUnknown2, Mockito.never()).set(Mockito.eq(metaDocument), Mockito.anyMap<String, Any>())
        }

    @Test
    fun `getArchivedMonthsPage queries descending with limit plus one and respects online vs offline source`() =
        runTest {
            val whereQuery = Mockito.mock(Query::class.java)
            val orderedQuery = Mockito.mock(Query::class.java)
            val limitedQuery = Mockito.mock(Query::class.java)
            val snap = Mockito.mock(QuerySnapshot::class.java)
            val snapDocs =
                listOf(
                    stubArchivedMonthSnapshot("2026-11"),
                    stubArchivedMonthSnapshot("2026-10"),
                    stubArchivedMonthSnapshot("2026-09"),
                )
            Mockito.`when`(snap.documents).thenReturn(snapDocs)
            Mockito
                .`when`(archivedMonthsCollection.whereLessThan("yearMonth", "2026-12"))
                .thenReturn(whereQuery)
            Mockito
                .`when`(whereQuery.orderBy("yearMonth", Query.Direction.DESCENDING))
                .thenReturn(orderedQuery)
            Mockito.`when`(orderedQuery.limit(3L)).thenReturn(limitedQuery)
            Mockito.`when`(limitedQuery.get(Source.SERVER)).thenReturn(Tasks.forResult(snap))

            val onlinePage =
                repository(connectivityRepository = onlineConnectivity).getArchivedMonthsPage(
                    beforeMonth = YearMonth.of(2026, 12),
                    pageSize = 2,
                )

            assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 10)), onlinePage.months)
            assertTrue(onlinePage.hasMore)
            Mockito.verify(limitedQuery).get(Source.SERVER)

            val offlineSnap = Mockito.mock(QuerySnapshot::class.java)
            val offlineDocs = listOf(stubArchivedMonthSnapshot("2026-09"))
            Mockito.`when`(offlineSnap.documents).thenReturn(offlineDocs)
            Mockito.`when`(limitedQuery.get(Source.CACHE)).thenReturn(Tasks.forResult(offlineSnap))

            val offlinePage =
                repository(connectivityRepository = offlineConnectivity).getArchivedMonthsPage(
                    beforeMonth = YearMonth.of(2026, 12),
                    pageSize = 2,
                )

            assertEquals(listOf(YearMonth.of(2026, 9)), offlinePage.months)
            assertFalse(offlinePage.hasMore)
            Mockito.verify(limitedQuery).get(Source.CACHE)
        }

    @Test
    fun `getNonEmptyMonthsInRange skips known months and steps with bounded limit 1 probes`() =
        runTest {
            // Known month covers the whole single-month range -> zero Firestore queries
            val zeroProbeResult =
                repository(connectivityRepository = onlineConnectivity).getNonEmptyMonthsInRange(
                    startInclusive = YearMonth.of(2026, 11),
                    endExclusive = YearMonth.of(2026, 12),
                    knownNonEmptyMonths = setOf(YearMonth.of(2026, 11)),
                )
            assertTrue(zeroProbeResult.isEmpty())
            Mockito.verifyNoInteractions(tasksCollection)

            // Multi-month gap [2026-09, 2026-12) where 2026-09 has a task and 2026-10..11 are empty
            val q1Gte = Mockito.mock(Query::class.java)
            val q1Lt = Mockito.mock(Query::class.java)
            val q1Order = Mockito.mock(Query::class.java)
            val q1Limit = Mockito.mock(Query::class.java)
            val sepDoc = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(sepDoc.getString("activeMonth")).thenReturn("2026-09")
            val sepSnap = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(sepSnap.documents).thenReturn(listOf(sepDoc))

            Mockito.`when`(tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-09")).thenReturn(q1Gte)
            Mockito.`when`(q1Gte.whereLessThan("activeMonth", "2026-12")).thenReturn(q1Lt)
            Mockito.`when`(q1Lt.orderBy("activeMonth", Query.Direction.ASCENDING)).thenReturn(q1Order)
            Mockito.`when`(q1Order.limit(1L)).thenReturn(q1Limit)
            Mockito.`when`(q1Limit.get(Source.SERVER)).thenReturn(Tasks.forResult(sepSnap))

            val q2Gte = Mockito.mock(Query::class.java)
            val q2Lt = Mockito.mock(Query::class.java)
            val q2Order = Mockito.mock(Query::class.java)
            val q2Limit = Mockito.mock(Query::class.java)
            val emptySnap = Mockito.mock(QuerySnapshot::class.java)
            Mockito.`when`(emptySnap.documents).thenReturn(emptyList())

            Mockito.`when`(tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-10")).thenReturn(q2Gte)
            Mockito.`when`(q2Gte.whereLessThan("activeMonth", "2026-12")).thenReturn(q2Lt)
            Mockito.`when`(q2Lt.orderBy("activeMonth", Query.Direction.ASCENDING)).thenReturn(q2Order)
            Mockito.`when`(q2Order.limit(1L)).thenReturn(q2Limit)
            Mockito.`when`(q2Limit.get(Source.SERVER)).thenReturn(Tasks.forResult(emptySnap))

            val discovered =
                repository(connectivityRepository = onlineConnectivity).getNonEmptyMonthsInRange(
                    startInclusive = YearMonth.of(2026, 9),
                    endExclusive = YearMonth.of(2026, 12),
                )

            assertEquals(setOf(YearMonth.of(2026, 9)), discovered)
        }

    @Test
    fun `applyRollover transaction creates missing archived_months records and skips existing ones`() =
        runTest {
            val octDocRef = Mockito.mock(DocumentReference::class.java)
            val novDocRef = Mockito.mock(DocumentReference::class.java)
            Mockito.`when`(archivedMonthsCollection.document("2026-10")).thenReturn(octDocRef)
            Mockito.`when`(archivedMonthsCollection.document("2026-11")).thenReturn(novDocRef)

            val transaction =
                stubTransaction(
                    metaSnap = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11"),
                    closingStatus = TaskStatus.OPEN,
                )
            val octExistingSnap = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(octExistingSnap.exists()).thenReturn(true)
            val novMissingSnap = Mockito.mock(DocumentSnapshot::class.java)
            Mockito.`when`(novMissingSnap.exists()).thenReturn(false)
            Mockito.`when`(transaction.get(octDocRef)).thenReturn(octExistingSnap)
            Mockito.`when`(transaction.get(novDocRef)).thenReturn(novMissingSnap)

            val result =
                repository(connectivityRepository = onlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = listOf(migratedClosingTask()),
                    insertedTargetTasks = emptyList(),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                    advanceActiveMonth = true,
                    archivedMonths = setOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
                )

            assertEquals(RolloverCommitResult.Committed, result)
            val novPayload =
                captureMap { captor ->
                    Mockito.verify(transaction).set(Mockito.eq(novDocRef), captor.capture())
                }
            assertEquals("2026-11", novPayload["yearMonth"])
            assertEquals(FieldValue.serverTimestamp(), novPayload["archivedAt"])
            Mockito.verify(transaction, Mockito.never()).set(Mockito.eq(octDocRef), Mockito.anyMap<String, Any>())
        }

    private fun stubArchivedMonthSnapshot(monthId: String): DocumentSnapshot =
        Mockito.mock(DocumentSnapshot::class.java).also { snap ->
            Mockito.`when`(snap.id).thenReturn(monthId)
            Mockito.`when`(snap.getString("yearMonth")).thenReturn(monthId)
        }

    private fun repository(
        scopedUserId: String? = uid,
        connectivityRepository: ConnectivityRepository = offlineConnectivity,
        onFatalWriteError: (Throwable) -> Unit = {},
        deleteUserDataStepTimeoutMillis: Long = 30_000L,
        exportStepTimeoutMillis: Long = 30_000L,
        exportPageSize: Long = 500L,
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
            exportStepTimeoutMillis = exportStepTimeoutMillis,
            exportPageSize = exportPageSize,
            diagnosticReporter = diagnosticReporter,
        )

    private fun taskDto(
        id: String = task.id,
        title: String = task.title,
        status: TaskStatus = TaskStatus.OPEN,
        loggedDate: String = task.loggedDate.toString(),
        activeMonth: String = task.activeMonth.toString(),
        targetDate: String? = null,
        carryoverCount: Long = task.carryoverCount.toLong(),
        originTaskId: String? = task.originTaskId,
        resolvedAtEpochMillis: Long? = null,
        sortOrder: Long = task.sortOrder.toLong(),
    ): FirestoreTaskDto =
        FirestoreTaskDto(
            id = id,
            title = title,
            status = status.name,
            loggedDate = loggedDate,
            activeMonth = activeMonth,
            targetDate = targetDate,
            carryoverCount = carryoverCount,
            originTaskId = originTaskId,
            resolvedAtEpochMillis = resolvedAtEpochMillis,
            sortOrder = sortOrder,
            clientCreatedAtEpochMillis = task.createdAt.toEpochMilli(),
            createdAt = Timestamp(1_700_000_000L, 0),
            updatedAt = Timestamp(1_700_000_100L, 0),
        )

    private fun stubMetaGet(
        source: Source,
        exists: Boolean,
    ) {
        val snap = stubMetaSnapshot(exists = exists)
        Mockito.`when`(metaDocument.get(source)).thenReturn(Tasks.forResult(snap))
    }

    private fun stubMetaSnapshot(
        exists: Boolean = true,
        activeYearMonth: String? = null,
        lastDailyReflectionDate: String? = null,
    ): DocumentSnapshot =
        Mockito.mock(DocumentSnapshot::class.java).also { snap ->
            Mockito.`when`(snap.exists()).thenReturn(exists)
            if (exists && activeYearMonth != null) {
                Mockito
                    .`when`(
                        snap.toObject(
                            FirestoreJournalMetaDto::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        ),
                    ).thenReturn(
                        FirestoreJournalMetaDto(
                            activeYearMonth = activeYearMonth,
                            lastDailyReflectionDate = lastDailyReflectionDate,
                        ),
                    )
            }
        }

    private fun stubQuerySnapshot(vararg dtos: FirestoreTaskDto): QuerySnapshot =
        Mockito.mock(QuerySnapshot::class.java).also { snap ->
            Mockito
                .`when`(snap.toObjects(FirestoreTaskDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
                .thenReturn(dtos.toList())
        }

    private fun stubSnapshotListener(
        query: Query,
        vararg snapshots: QuerySnapshot,
    ): ListenerRegistration {
        val registration = Mockito.mock(ListenerRegistration::class.java)
        Mockito
            .`when`(
                query.addSnapshotListener(
                    Mockito.any(Executor::class.java),
                    Mockito.any(MetadataChanges::class.java),
                    Mockito.any<EventListener<QuerySnapshot>>(),
                ),
            ).thenAnswer { invocation ->
                val listener = invocation.getArgument<EventListener<QuerySnapshot>>(2)
                snapshots.forEach { listener.onEvent(it, null) }
                registration
            }
        return registration
    }

    private fun stubTaskDocument(id: String): DocumentReference =
        Mockito.mock(DocumentReference::class.java).also { doc ->
            Mockito.`when`(tasksCollection.document(id)).thenReturn(doc)
            Mockito.`when`(doc.path).thenReturn("users/$uid/tasks/$id")
        }

    private fun stubTransaction(
        metaSnap: DocumentSnapshot,
        closingStatus: TaskStatus,
        targetDocument: DocumentReference? = null,
        targetExists: Boolean = false,
    ): Transaction {
        val transaction = Mockito.mock(Transaction::class.java)
        val closingSnap =
            Mockito.mock(DocumentSnapshot::class.java).also {
                Mockito.`when`(it.exists()).thenReturn(true)
                Mockito.`when`(it.getString("status")).thenReturn(closingStatus.name)
            }
        Mockito.`when`(transaction.get(metaDocument)).thenReturn(metaSnap)
        Mockito.`when`(transaction.get(taskDocument)).thenReturn(closingSnap)
        if (targetDocument != null) {
            val targetSnap =
                Mockito.mock(DocumentSnapshot::class.java).also {
                    Mockito.`when`(it.exists()).thenReturn(targetExists)
                }
            Mockito.`when`(transaction.get(targetDocument)).thenReturn(targetSnap)
        }
        Mockito
            .`when`(db.runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>()))
            .thenAnswer { invocation ->
                val fn = invocation.getArgument<Transaction.Function<RolloverCommitResult>>(0)
                Tasks.forResult(fn.apply(transaction))
            }
        return transaction
    }

    private fun migratedClosingTask(resolvedAt: Instant = Instant.parse("2026-11-30T12:00:00Z")): Task =
        task.copy(status = TaskStatus.MIGRATED, resolvedAt = resolvedAt)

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

package net.neoturbine.seshat.data.repository

import android.os.Looper
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.remote.FirestoreTaskDto
import net.neoturbine.seshat.data.remote.StubFirestoreUserScope
import net.neoturbine.seshat.data.remote.TEST_UID
import net.neoturbine.seshat.data.remote.buildFirestoreTaskUpdateMap
import net.neoturbine.seshat.data.remote.buildJournalMetaCreateMap
import net.neoturbine.seshat.data.remote.buildJournalMetaUpdateMap
import net.neoturbine.seshat.data.remote.findFirestoreException
import net.neoturbine.seshat.data.remote.stubArchivedMonthSnapshot
import net.neoturbine.seshat.data.remote.stubEmptyPage
import net.neoturbine.seshat.data.remote.stubMetaSnapshot
import net.neoturbine.seshat.data.remote.stubQueryPage
import net.neoturbine.seshat.data.remote.stubSelfReturningQuery
import net.neoturbine.seshat.data.remote.stubTaskDto
import net.neoturbine.seshat.data.remote.stubTaskPage
import net.neoturbine.seshat.data.remote.stubUserScope
import net.neoturbine.seshat.data.remote.stubWriteBatch
import net.neoturbine.seshat.data.remote.toFirestoreCreateMap
import net.neoturbine.seshat.domain.model.JournalMeta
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
class FirestoreTaskRepositoryTest {
    private data class WriteErrorCase(
        val label: String,
        val error: Throwable,
        val offline: Boolean,
        val expectFatal: Int,
        val expectReported: Int,
        val expectThrown: Boolean,
    )

    private lateinit var env: StubFirestoreUserScope
    private lateinit var taskDocument: DocumentReference
    private val auth = Mockito.mock(FirebaseAuth::class.java)
    private val user = Mockito.mock(FirebaseUser::class.java)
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
        env = stubUserScope(TEST_UID)
        taskDocument = env.stubTaskDoc(task.id)
        Mockito.`when`(auth.currentUser).thenReturn(user)
        Mockito.`when`(user.uid).thenReturn(TEST_UID)
    }

    @Test
    fun `pre-flight auth offline and invalid ID checks reject before touching Firestore without logging`() =
        runTest {
            val reported = mutableListOf<Throwable>()
            val offlineRepo =
                repository(
                    connectivityRepository = offlineConnectivity,
                    diagnosticReporter = { _, _, error, _ -> reported += error },
                )

            // Signed out
            Mockito.`when`(auth.currentUser).thenReturn(null)
            assertTrue(runCatching { offlineRepo.getTaskById(task.id) }.exceptionOrNull() is IllegalStateException)
            assertTrue(runCatching { offlineRepo.createTask(task) }.exceptionOrNull() is IllegalStateException)

            // Switched account against scopedUserId
            Mockito.`when`(auth.currentUser).thenReturn(user)
            Mockito.`when`(user.uid).thenReturn("bob_uid_456")
            val switchedGet = runCatching { offlineRepo.getTaskById(task.id) }.exceptionOrNull()
            val switchedCreate = runCatching { offlineRepo.createTask(task) }.exceptionOrNull()
            assertTrue(switchedGet is IllegalStateException)
            assertTrue(switchedCreate is IllegalStateException)
            assertEquals("Signed-in user changed; refusing cross-user Firestore operation.", switchedGet?.message)
            assertEquals("Signed-in user changed; refusing cross-user Firestore operation.", switchedCreate?.message)

            // Invalid document IDs and offline-only operations
            Mockito.`when`(user.uid).thenReturn(TEST_UID)
            assertTrue(
                runCatching { offlineRepo.getTaskById("task.with.dot") }.exceptionOrNull() is IllegalArgumentException,
            )
            assertTrue(
                runCatching { offlineRepo.deleteTask("task.with.dot") }.exceptionOrNull() is IllegalArgumentException,
            )
            assertTrue(runCatching { offlineRepo.deleteAllUserData() }.exceptionOrNull() is IllegalStateException)
            assertTrue(runCatching { offlineRepo.fetchJournalExportData() }.exceptionOrNull() is IllegalStateException)

            Mockito.verifyNoInteractions(env.db)
            assertTrue("Pre-flight rejections must never log Firestore diagnostics, got: $reported", reported.isEmpty())
        }

    @Test
    fun `mid-operation user switch suppresses diagnostics and fatal callbacks across reads writes and streams`() =
        runTest {
            val denied = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
            val reported = mutableListOf<Throwable>()
            val fatal = mutableListOf<Throwable>()
            val repo =
                repository(
                    connectivityRepository = onlineConnectivity,
                    onFatalWriteError = { fatal += it },
                    diagnosticReporter = { _, _, error, _ -> reported += error },
                )

            // Read fails after user switches
            Mockito.`when`(taskDocument.get(Source.DEFAULT)).thenAnswer {
                Mockito.`when`(user.uid).thenReturn("bob_uid_456")
                Tasks.forException<DocumentSnapshot>(denied)
            }
            assertSame(denied, runCatching { repo.getTaskById(task.id) }.exceptionOrNull())

            // Write fails after user switches
            Mockito.`when`(user.uid).thenReturn(TEST_UID)
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenAnswer {
                Mockito.`when`(user.uid).thenReturn("bob_uid_456")
                Tasks.forException<Void>(denied)
            }
            assertSame(denied, runCatching { repo.createTask(task) }.exceptionOrNull())

            // Snapshot stream fails after user switches
            Mockito.`when`(user.uid).thenReturn(TEST_UID)
            val query = Mockito.mock(Query::class.java)
            Mockito.`when`(env.tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-11")).thenReturn(query)
            stubSnapshotError(query) {
                Mockito.`when`(user.uid).thenReturn("bob_uid_456")
                denied
            }
            val streamError =
                runCatching { repo.observeActiveMonthTasks(YearMonth.of(2026, 11)).first() }.exceptionOrNull()
            assertSame(denied, streamError?.let(::findFirestoreException))

            assertTrue("Expected zero diagnostic reports after user switch, got: $reported", reported.isEmpty())
            assertTrue("Expected zero fatal crashes after user switch, got: $fatal", fatal.isEmpty())
        }

    @Test
    fun `createTask error reporting matrix matches fatal vs transient and cancellation policy`() =
        runTest {
            val cases =
                listOf(
                    WriteErrorCase(
                        label = "online PERMISSION_DENIED",
                        error = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
                        offline = false,
                        expectFatal = 1,
                        expectReported = 1,
                        expectThrown = true,
                    ),
                    WriteErrorCase(
                        label = "online IllegalStateException",
                        error = IllegalStateException("cache failure"),
                        offline = false,
                        expectFatal = 1,
                        expectReported = 1,
                        expectThrown = true,
                    ),
                    WriteErrorCase(
                        label = "online IOException",
                        error = IOException("SQLite disk I/O error"),
                        offline = false,
                        expectFatal = 1,
                        expectReported = 1,
                        expectThrown = true,
                    ),
                    WriteErrorCase(
                        label = "online CancellationException wrapping fatal Firestore error",
                        error =
                            CancellationException(
                                "stream aborted",
                                FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
                            ),
                        offline = false,
                        expectFatal = 1,
                        expectReported = 1,
                        expectThrown = true,
                    ),
                    WriteErrorCase(
                        label = "online transient UNAVAILABLE",
                        error = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE),
                        offline = false,
                        expectFatal = 0,
                        expectReported = 0,
                        expectThrown = true,
                    ),
                    WriteErrorCase(
                        label = "online plain CancellationException",
                        error = CancellationException("scope cancelled"),
                        offline = false,
                        expectFatal = 0,
                        expectReported = 0,
                        expectThrown = true,
                    ),
                    WriteErrorCase(
                        label = "offline async PERMISSION_DENIED",
                        error = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
                        offline = true,
                        expectFatal = 1,
                        expectReported = 1,
                        expectThrown = false,
                    ),
                )

            cases.forEach { case ->
                val fatal = mutableListOf<Throwable>()
                val reported = mutableListOf<Throwable>()
                Mockito
                    .`when`(taskDocument.set(Mockito.anyMap<String, Any>()))
                    .thenReturn(Tasks.forException(case.error as Exception))

                val thrown =
                    runCatching {
                        repository(
                            connectivityRepository = if (case.offline) offlineConnectivity else onlineConnectivity,
                            onFatalWriteError = { fatal += it },
                            diagnosticReporter = { _, _, error, _ -> reported += error },
                        ).createTask(task)
                    }.exceptionOrNull()
                if (case.offline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                }

                val expectedFirestoreCause = findFirestoreException(case.error)
                if (case.expectThrown) {
                    assertEquals("${case.label}: thrown class", case.error::class.java, thrown?.javaClass)
                    assertEquals("${case.label}: thrown message", case.error.message, thrown?.message)
                    assertSame(
                        "${case.label}: thrown firestore cause",
                        expectedFirestoreCause,
                        thrown?.let(::findFirestoreException),
                    )
                } else {
                    assertNull("${case.label}: expected no synchronous throw, got $thrown", thrown)
                }
                assertEquals("${case.label}: fatal count", case.expectFatal, fatal.size)
                assertEquals("${case.label}: reported count", case.expectReported, reported.size)
                if (case.expectFatal == 1) {
                    val recordedFatal = fatal.single()
                    assertEquals("${case.label}: fatal class", case.error::class.java, recordedFatal::class.java)
                    assertEquals("${case.label}: fatal message", case.error.message, recordedFatal.message)
                    assertSame(
                        "${case.label}: fatal firestore cause",
                        expectedFirestoreCause,
                        findFirestoreException(recordedFatal),
                    )
                }
                if (case.expectReported == 1) {
                    val recordedReport = reported.single()
                    val expectedReported = expectedFirestoreCause ?: case.error
                    assertEquals(
                        "${case.label}: reported class",
                        expectedReported::class.java,
                        recordedReport::class.java,
                    )
                    assertEquals("${case.label}: reported message", expectedReported.message, recordedReport.message)
                    if (expectedFirestoreCause != null) {
                        assertSame("${case.label}: reported firestore error", expectedFirestoreCause, recordedReport)
                    }
                }
            }
        }

    @Test
    fun `getTaskById scopes reads to signed-in user and maps Firestore DTO fields`() =
        runTest {
            val expected =
                task.copy(
                    status = TaskStatus.DONE,
                    targetDate = LocalDate.of(2026, 12, 5),
                    carryoverCount = 1,
                    originTaskId = "origin_task",
                    resolvedAt = Instant.ofEpochMilli(1_795_976_400_000L),
                    sortOrder = 7,
                )
            val snapshot = stubTaskDocumentSnapshot(exists = true, dto = stubTaskDto(expected))
            Mockito.`when`(taskDocument.get(Source.CACHE)).thenReturn(Tasks.forResult(snapshot))

            assertEquals(expected, repository().getTaskById(task.id))
            Mockito.verify(env.db).collection("users")
            Mockito.verify(env.usersCollection).document(TEST_UID)
            Mockito.verify(env.userDocument).collection("tasks")
            Mockito.verify(env.tasksCollection).document(task.id)
        }

    @Test
    fun `createTask writes exact create map and bootstraps meta online when confirmed absent`() =
        runTest {
            val taskToCreate = task.copy(title = "  Draft monthly goals  ")
            val absentMeta = stubMetaSnapshot(exists = false)
            Mockito.`when`(env.metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(absentMeta))
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())
            Mockito.`when`(env.metaDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository(connectivityRepository = onlineConnectivity).createTask(taskToCreate)

            assertEquals(
                taskToCreate.toFirestoreCreateMap(),
                captureMap { captor -> Mockito.verify(taskDocument).set(captor.capture()) },
            )
            assertEquals(
                buildJournalMetaCreateMap(activeYearMonth = YearMonth.of(2026, 11)),
                captureMap { captor -> Mockito.verify(env.metaDocument).set(captor.capture()) },
            )
        }

    @Test
    fun `updateTask writes exact atomic update map and skips Firestore on no-op`() =
        runTest {
            Mockito.`when`(taskDocument.update(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())
            val repo = repository()

            repo.updateTask(task, task.copy())
            Mockito.verify(taskDocument, Mockito.never()).update(Mockito.anyMap<String, Any>())

            val updated =
                task.copy(
                    title = "Final title",
                    targetDate = LocalDate.of(2026, 12, 10),
                    sortOrder = 4,
                    status = TaskStatus.MIGRATED,
                    resolvedAt = Instant.parse("2026-11-30T12:00:00Z"),
                )
            repo.updateTask(task, updated)

            assertEquals(
                buildFirestoreTaskUpdateMap(task, updated),
                captureMap { captor -> Mockito.verify(taskDocument).update(captor.capture()) },
            )
        }

    @Test
    fun `upsertTask updates existing task creates missing task and fails on offline cache miss`() =
        runTest {
            val updated = task.copy(title = "Updated title")
            val existingSnap = stubTaskDocumentSnapshot(exists = true, dto = stubTaskDto(task))
            Mockito.`when`(taskDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(existingSnap))
            Mockito.`when`(taskDocument.update(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository(connectivityRepository = onlineConnectivity).upsertTask(updated)
            assertEquals(
                buildFirestoreTaskUpdateMap(task, updated),
                captureMap { captor -> Mockito.verify(taskDocument).update(captor.capture()) },
            )

            // Confirmed missing -> creates document
            val missingSnap = stubTaskDocumentSnapshot(exists = false, dto = null)
            val existingMeta = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11")
            Mockito.`when`(taskDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(missingSnap))
            Mockito.`when`(env.metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(existingMeta))
            Mockito.`when`(taskDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository(connectivityRepository = onlineConnectivity).upsertTask(task)
            assertEquals(
                task.toFirestoreCreateMap(),
                captureMap { captor -> Mockito.verify(taskDocument).set(captor.capture()) },
            )

            // Offline cache miss -> throws IllegalStateException and reports once without writing
            Mockito.clearInvocations(taskDocument)
            val reported = mutableListOf<Throwable>()
            val cacheMiss = FirebaseFirestoreException("miss", FirebaseFirestoreException.Code.UNAVAILABLE)
            Mockito.`when`(taskDocument.get(Source.CACHE)).thenReturn(Tasks.forException(cacheMiss))

            val thrown =
                runCatching {
                    repository(
                        connectivityRepository = offlineConnectivity,
                        diagnosticReporter = { _, _, error, _ -> reported += error },
                    ).upsertTask(task)
                }.exceptionOrNull()
            assertTrue(thrown is IllegalStateException)
            assertEquals(1, reported.size)
            Mockito.verify(taskDocument, Mockito.never()).set(Mockito.anyMap<String, Any>())
            Mockito.verify(taskDocument, Mockito.never()).update(Mockito.anyMap<String, Any>())
        }

    @Test
    fun `deleteTask deletes validated task document under signed-in user scope`() =
        runTest {
            Mockito.`when`(taskDocument.delete()).thenReturn(successfulWrite())

            repository().deleteTask(task.id)

            Mockito.verify(env.tasksCollection).document(task.id)
            Mockito.verify(taskDocument).delete()
        }

    @Test
    fun `resolveMetaExistence table covers known online offline and cache-miss combinations`() {
        val cases =
            listOf(
                Triple(true, true, DocumentLookupResult.CacheMissUnavailable) to MetaExistence.EXISTS,
                Triple(false, false, DocumentLookupResult.ConfirmedMissing) to MetaExistence.CONFIRMED_ABSENT,
                Triple(false, true, DocumentLookupResult.ConfirmedMissing) to MetaExistence.UNKNOWN,
                Triple(false, true, DocumentLookupResult.CacheMissUnavailable) to MetaExistence.UNKNOWN,
                Triple(false, false, DocumentLookupResult.CacheMissUnavailable) to MetaExistence.UNKNOWN,
                Triple(false, true, DocumentLookupResult.Found(Unit)) to MetaExistence.EXISTS,
            )

        cases.forEach { (inputs, expected) ->
            val (knownToExist, isOffline, lookupResult) = inputs
            assertEquals(
                "known=$knownToExist offline=$isOffline lookup=$lookupResult",
                expected,
                resolveMetaExistence(
                    knownToExist = knownToExist,
                    isOffline = isOffline,
                    lookupResult = lookupResult,
                ),
            )
        }
    }

    @Test
    fun `setLastDailyReflectionDate creates meta when absent skips null clear and clears existing optional field`() =
        runTest {
            val absentMeta = stubMetaSnapshot(exists = false)
            Mockito.`when`(env.metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(absentMeta))
            Mockito.`when`(env.metaDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            val onlineRepo = repository(connectivityRepository = onlineConnectivity)
            onlineRepo.setLastDailyReflectionDate(null)
            Mockito.verify(env.metaDocument, Mockito.never()).set(Mockito.anyMap<String, Any>())
            Mockito.verify(env.metaDocument, Mockito.never()).update(Mockito.anyMap<String, Any>())

            val reflectedDate = LocalDate.of(2026, 11, 30)
            onlineRepo.setLastDailyReflectionDate(reflectedDate)
            assertEquals(
                buildJournalMetaCreateMap(
                    activeYearMonth = YearMonth.of(2026, 11),
                    lastDailyReflectionDate = reflectedDate,
                ),
                captureMap { captor -> Mockito.verify(env.metaDocument).set(captor.capture()) },
            )

            // Existing cached meta -> clears only optional field
            val existingMeta = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11")
            Mockito.`when`(env.metaDocument.get(Source.CACHE)).thenReturn(Tasks.forResult(existingMeta))
            Mockito.`when`(env.metaDocument.update(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            repository(connectivityRepository = offlineConnectivity).setLastDailyReflectionDate(null)
            assertEquals(
                buildJournalMetaUpdateMap(updateLastDailyReflectionDate = true, lastDailyReflectionDate = null),
                captureMap { captor -> Mockito.verify(env.metaDocument).update(captor.capture()) },
            )
        }

    @Test
    fun `setLastDailyReflectionDate handles NOT_FOUND for UNKNOWN EXISTS and mid-write user switch`() =
        runTest {
            val unavailable = FirebaseFirestoreException("unavailable", FirebaseFirestoreException.Code.UNAVAILABLE)
            val notFound = FirebaseFirestoreException("missing", FirebaseFirestoreException.Code.NOT_FOUND)

            // Offline UNKNOWN -> ignores NOT_FOUND without fatal crash or diagnostic log
            val offlineFatal = mutableListOf<Throwable>()
            val offlineReported = mutableListOf<Throwable>()
            Mockito.`when`(env.metaDocument.get(Source.CACHE)).thenReturn(Tasks.forException(unavailable))
            Mockito
                .`when`(
                    env.metaDocument.update(Mockito.anyMap<String, Any>()),
                ).thenReturn(Tasks.forException(notFound))
            repository(
                connectivityRepository = offlineConnectivity,
                onFatalWriteError = { offlineFatal += it },
                diagnosticReporter = { _, _, error, _ -> offlineReported += error },
            ).setLastDailyReflectionDate(LocalDate.of(2026, 11, 30))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(offlineFatal.isEmpty())
            assertTrue(offlineReported.isEmpty())

            // Online UNKNOWN -> skips create on null, creates on non-null, 0 fatal, 0 reported
            val unknownFatal = mutableListOf<Throwable>()
            val unknownReported = mutableListOf<Throwable>()
            Mockito.`when`(env.metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forException(unavailable))
            Mockito.`when`(env.metaDocument.set(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())
            val unknownRepo =
                repository(
                    connectivityRepository = onlineConnectivity,
                    onFatalWriteError = { unknownFatal += it },
                    diagnosticReporter = { _, _, error, _ -> unknownReported += error },
                )
            unknownRepo.setLastDailyReflectionDate(null)
            Mockito.verify(env.metaDocument, Mockito.never()).set(Mockito.anyMap<String, Any>())
            val reflectionDate = LocalDate.of(2026, 11, 30)
            unknownRepo.setLastDailyReflectionDate(reflectionDate)
            assertEquals(
                buildJournalMetaCreateMap(
                    activeYearMonth = YearMonth.of(2026, 11),
                    lastDailyReflectionDate = reflectionDate,
                ),
                captureMap { captor -> Mockito.verify(env.metaDocument).set(captor.capture()) },
            )
            assertTrue(unknownFatal.isEmpty())
            assertTrue(unknownReported.isEmpty())

            // Online EXISTS -> logs once, triggers onFatalWriteError, recovers by creating meta
            val existsFatal = mutableListOf<Throwable>()
            val existsReported = mutableListOf<Throwable>()
            val existingMeta = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11")
            Mockito.clearInvocations(env.metaDocument)
            Mockito.`when`(env.metaDocument.get(Source.DEFAULT)).thenReturn(Tasks.forResult(existingMeta))
            repository(
                connectivityRepository = onlineConnectivity,
                onFatalWriteError = { existsFatal += it },
                diagnosticReporter = { _, _, error, _ -> existsReported += error },
            ).setLastDailyReflectionDate(reflectionDate)
            assertEquals(listOf<Throwable>(notFound), existsFatal)
            assertEquals(listOf<Throwable>(notFound), existsReported)
            assertEquals(
                buildJournalMetaCreateMap(
                    activeYearMonth = YearMonth.of(2026, 11),
                    lastDailyReflectionDate = reflectionDate,
                ),
                captureMap { captor -> Mockito.verify(env.metaDocument).set(captor.capture()) },
            )

            // Online EXISTS + mid-write user switch -> skips crash, log, and recovery create
            val switchedFatal = mutableListOf<Throwable>()
            val switchedReported = mutableListOf<Throwable>()
            Mockito.clearInvocations(env.metaDocument)
            Mockito.`when`(env.metaDocument.update(Mockito.anyMap<String, Any>())).thenAnswer {
                Mockito.`when`(user.uid).thenReturn("bob_uid_456")
                Tasks.forException<Void>(notFound)
            }
            repository(
                connectivityRepository = onlineConnectivity,
                onFatalWriteError = { switchedFatal += it },
                diagnosticReporter = { _, _, error, _ -> switchedReported += error },
            ).setLastDailyReflectionDate(LocalDate.of(2026, 11, 30))
            assertTrue(switchedFatal.isEmpty())
            assertTrue(switchedReported.isEmpty())
            Mockito.verify(env.metaDocument, Mockito.never()).set(Mockito.anyMap<String, Any>())
        }

    @Test
    fun `observe streams deduplicate emissions and filter migrated or non-open tasks`() =
        runTest {
            val metaSnap =
                stubMetaSnapshot(exists = true, activeYearMonth = "2026-11", lastDailyReflectionDate = "2026-11-29")
            val updatedMetaSnap =
                stubMetaSnapshot(exists = true, activeYearMonth = "2026-11", lastDailyReflectionDate = "2026-11-30")
            val metaReg = stubDocumentSnapshotListener(env.metaDocument, metaSnap, metaSnap, updatedMetaSnap)
            val metaEmissions = repository().observeJournalMeta().take(2).toList()
            assertEquals(
                listOf(
                    JournalMeta(YearMonth.of(2026, 11), LocalDate.of(2026, 11, 29)),
                    JournalMeta(YearMonth.of(2026, 11), LocalDate.of(2026, 11, 30)),
                ),
                metaEmissions,
            )
            Mockito.verify(metaReg).remove()

            val activeQuery = stubSelfReturningQuery(Source.CACHE)
            val openDto = stubTaskDto(task)
            val migratedDto = stubTaskDto(task.copy(id = "task_mig", status = TaskStatus.MIGRATED))
            val doneDto = stubTaskDto(task.copy(status = TaskStatus.DONE))
            Mockito
                .`when`(env.tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-11"))
                .thenReturn(activeQuery)
            val activeReg =
                stubQuerySnapshotListener(
                    activeQuery,
                    stubTaskPage(openDto, migratedDto),
                    stubTaskPage(openDto, migratedDto),
                    stubTaskPage(doneDto),
                )
            val activeEmissions = repository().observeActiveMonthTasks(YearMonth.of(2026, 11)).take(2).toList()
            assertEquals(listOf(listOf(task), listOf(task.copy(status = TaskStatus.DONE))), activeEmissions)
            Mockito.verify(activeReg).remove()

            val priorQuery = stubSelfReturningQuery(Source.CACHE)
            Mockito.`when`(env.tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(priorQuery)
            val priorReg = stubQuerySnapshotListener(priorQuery, stubTaskPage(openDto))
            assertEquals(
                listOf(listOf(task)),
                repository().observeOpenTasksBeforeMonth(YearMonth.of(2026, 12)).take(1).toList(),
            )
            Mockito.verify(priorReg).remove()

            val monthQuery = stubSelfReturningQuery(Source.CACHE)
            Mockito.`when`(env.tasksCollection.whereEqualTo("activeMonth", "2026-11")).thenReturn(monthQuery)
            val monthReg = stubQuerySnapshotListener(monthQuery, stubTaskPage(openDto, migratedDto))
            assertEquals(
                listOf(listOf(task, task.copy(id = "task_mig", status = TaskStatus.MIGRATED))),
                repository().observeAllTasksForMonth(YearMonth.of(2026, 11)).take(1).toList(),
            )
            Mockito.verify(monthReg).remove()
        }

    @Test
    fun `getOpenTasksBeforeMonth filters non-open tasks and respects connectivity source`() =
        runTest {
            val doneDto = stubTaskDto(task.copy(id = "task_done", status = TaskStatus.DONE))
            val cacheQuery =
                stubSelfReturningQuery(Source.CACHE, Tasks.forResult(stubTaskPage(stubTaskDto(task), doneDto)))
            Mockito.`when`(env.tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(cacheQuery)

            val cacheResult =
                repository(connectivityRepository = offlineConnectivity)
                    .getOpenTasksBeforeMonth(YearMonth.of(2026, 12))
            assertEquals(listOf(task), cacheResult)
            Mockito.verify(cacheQuery).whereLessThan("activeMonth", "2026-12")
            Mockito.verify(cacheQuery).get(Source.CACHE)

            val serverQuery = stubSelfReturningQuery(Source.SERVER, Tasks.forResult(stubTaskPage(stubTaskDto(task))))
            Mockito.`when`(env.tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(serverQuery)

            val serverResult =
                repository(connectivityRepository = onlineConnectivity)
                    .getOpenTasksBeforeMonth(YearMonth.of(2026, 12))
            assertEquals(listOf(task), serverResult)
            Mockito.verify(serverQuery).get(Source.SERVER)
        }

    @Test
    fun `fetchServerReflectionSnapshot reads meta active tasks and prior open tasks strictly from Source SERVER`() =
        runTest {
            val metaSnap = stubMetaSnapshot(activeYearMonth = "2026-11", lastDailyReflectionDate = "2026-11-26")
            Mockito.`when`(env.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnap))

            val activeTask = task.copy(id = "nov_open", activeMonth = YearMonth.of(2026, 11))
            val migratedTask =
                task.copy(
                    id = "nov_mig",
                    status = TaskStatus.MIGRATED,
                    activeMonth = YearMonth.of(2026, 11),
                )
            val priorTask = task.copy(id = "oct_open", activeMonth = YearMonth.of(2026, 10))
            val activeQuery =
                stubSelfReturningQuery(
                    Source.SERVER,
                    Tasks.forResult(stubTaskPage(stubTaskDto(activeTask), stubTaskDto(migratedTask))),
                )
            val priorQuery =
                stubSelfReturningQuery(Source.SERVER, Tasks.forResult(stubTaskPage(stubTaskDto(priorTask))))
            Mockito
                .`when`(env.tasksCollection.whereGreaterThanOrEqualTo("activeMonth", "2026-11"))
                .thenReturn(activeQuery)
            Mockito.`when`(env.tasksCollection.whereEqualTo("status", TaskStatus.OPEN.name)).thenReturn(priorQuery)

            val snapshot = repository().fetchServerReflectionSnapshot()

            assertEquals(JournalMeta(YearMonth.of(2026, 11), LocalDate.of(2026, 11, 26)), snapshot.meta)
            assertEquals(listOf("nov_open"), snapshot.activeTasks.map { it.id })
            assertEquals(listOf("oct_open"), snapshot.priorOpenTasks.map { it.id })
            Mockito.verify(env.metaDocument).get(Source.SERVER)
            Mockito.verify(activeQuery).get(Source.SERVER)
            Mockito.verify(priorQuery).get(Source.SERVER)
        }

    @Test
    fun `applyRollover returns Offline when offline commits online and applies fatal vs transient error policy`() =
        runTest {
            assertEquals(
                RolloverCommitResult.Offline,
                repository(connectivityRepository = offlineConnectivity).applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = emptyList(),
                    insertedTargetTasks = emptyList(),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                ),
            )
            Mockito.verifyNoInteractions(env.db)

            // Online commit marks metaDocKnownToExist = true so follow-up reflection update skips meta get()
            val transaction = Mockito.mock(Transaction::class.java)
            val metaSnap = stubMetaSnapshot(exists = true, activeYearMonth = "2026-11")
            Mockito.`when`(transaction.get(env.metaDocument)).thenReturn(metaSnap)
            Mockito
                .`when`(env.db.runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>()))
                .thenAnswer { invocation ->
                    val fn = invocation.getArgument<Transaction.Function<RolloverCommitResult>>(0)
                    Tasks.forResult(fn.apply(transaction))
                }
            Mockito.`when`(env.metaDocument.update(Mockito.anyMap<String, Any>())).thenReturn(successfulWrite())

            val repo = repository(connectivityRepository = onlineConnectivity)
            assertEquals(
                RolloverCommitResult.Committed,
                repo.applyRollover(
                    targetMonth = YearMonth.of(2026, 12),
                    updatedClosingTasks = emptyList(),
                    insertedTargetTasks = emptyList(),
                    dailyReflectionDate = LocalDate.of(2026, 12, 1),
                    advanceActiveMonth = true,
                ),
            )
            repo.setLastDailyReflectionDate(LocalDate.of(2026, 12, 2))
            Mockito.verify(env.metaDocument, Mockito.never()).get(Mockito.any(Source::class.java))

            // Fatal vs transient vs mid-rollover user switch
            val denied = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
            val unavailable = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE)
            val fatalErrors = mutableListOf<Throwable>()
            val reportedErrors = mutableListOf<Throwable>()
            Mockito
                .doReturn(Tasks.forException<RolloverCommitResult>(denied))
                .`when`(env.db)
                .runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>())
            assertSame(
                denied,
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { fatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
                    ).applyRollover(YearMonth.of(2026, 12), emptyList(), emptyList(), null)
                }.exceptionOrNull(),
            )
            assertEquals(listOf<Throwable>(denied), fatalErrors)
            assertEquals(listOf<Throwable>(denied), reportedErrors)

            fatalErrors.clear()
            reportedErrors.clear()
            Mockito
                .doReturn(Tasks.forException<RolloverCommitResult>(unavailable))
                .`when`(env.db)
                .runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>())
            assertSame(
                unavailable,
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { fatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
                    ).applyRollover(YearMonth.of(2026, 12), emptyList(), emptyList(), null)
                }.exceptionOrNull(),
            )
            assertTrue(fatalErrors.isEmpty())
            assertTrue(reportedErrors.isEmpty())

            Mockito
                .doAnswer {
                    Mockito.`when`(user.uid).thenReturn("bob_uid_456")
                    Tasks.forException<RolloverCommitResult>(denied)
                }.`when`(env.db)
                .runTransaction(Mockito.any<Transaction.Function<RolloverCommitResult>>())
            assertSame(
                denied,
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        onFatalWriteError = { fatalErrors += it },
                        diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
                    ).applyRollover(YearMonth.of(2026, 12), emptyList(), emptyList(), null)
                }.exceptionOrNull(),
            )
            assertTrue(fatalErrors.isEmpty())
            assertTrue(reportedErrors.isEmpty())
        }

    @Test
    fun `getArchivedMonthsPage and getNonEmptyMonthsInRange delegate with source selection and zero-probe shortcut`() =
        runTest {
            val zeroProbe =
                repository(connectivityRepository = onlineConnectivity).getNonEmptyMonthsInRange(
                    startInclusive = YearMonth.of(2026, 11),
                    endExclusive = YearMonth.of(2026, 12),
                    knownNonEmptyMonths = setOf(YearMonth.of(2026, 11)),
                )
            assertTrue(zeroProbe.isEmpty())
            Mockito.verifyNoInteractions(env.tasksCollection)

            val archivedQuery =
                stubSelfReturningQuery(
                    Source.SERVER,
                    Tasks.forResult(stubQueryPage(stubArchivedMonthSnapshot("2026-11"))),
                )
            Mockito.`when`(env.archivedMonthsCollection.whereLessThan("yearMonth", "2026-12")).thenReturn(archivedQuery)
            val page =
                repository(connectivityRepository = onlineConnectivity).getArchivedMonthsPage(
                    beforeMonth = YearMonth.of(2026, 12),
                    pageSize = 2,
                )
            assertEquals(listOf(YearMonth.of(2026, 11)), page.months)
            assertFalse(page.hasMore)
            Mockito.verify(archivedQuery).get(Source.SERVER)

            val sepDoc =
                Mockito.mock(DocumentSnapshot::class.java).also {
                    Mockito.`when`(it.getString("activeMonth")).thenReturn("2026-09")
                }
            val probeQuery =
                stubSelfReturningQuery(
                    Source.CACHE,
                    Tasks.forResult(stubQueryPage(sepDoc)),
                    Tasks.forResult(stubEmptyPage()),
                )
            Mockito
                .`when`(env.tasksCollection.whereGreaterThanOrEqualTo(Mockito.eq("activeMonth"), Mockito.anyString()))
                .thenReturn(probeQuery)
            val discovered =
                repository(connectivityRepository = offlineConnectivity).getNonEmptyMonthsInRange(
                    startInclusive = YearMonth.of(2026, 9),
                    endExclusive = YearMonth.of(2026, 12),
                )
            assertEquals(setOf(YearMonth.of(2026, 9)), discovered)
            Mockito.verify(probeQuery, Mockito.times(2)).get(Source.CACHE)
        }

    @Test
    fun `fetchJournalExportData and deleteAllUserData run online server operations in meta-first order`() =
        runTest {
            val metaSnap = stubMetaSnapshot(activeYearMonth = "2026-12", lastDailyReflectionDate = "2026-12-24")
            Mockito.`when`(env.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(metaSnap))

            val archivedExportQuery =
                stubSelfReturningQuery(
                    Source.SERVER,
                    Tasks.forResult(stubQueryPage(stubArchivedMonthSnapshot("2026-10"))),
                )
            Mockito.`when`(env.archivedMonthsCollection.orderBy(FieldPath.documentId())).thenReturn(archivedExportQuery)

            val tasksExportQuery =
                stubSelfReturningQuery(Source.SERVER, Tasks.forResult(stubTaskPage(stubTaskDto(task))))
            Mockito.`when`(env.tasksCollection.orderBy(FieldPath.documentId())).thenReturn(tasksExportQuery)

            val exportData = repository(connectivityRepository = onlineConnectivity).fetchJournalExportData()
            assertEquals(JournalMeta(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 24)), exportData.journalMeta)
            assertEquals(listOf(YearMonth.of(2026, 10)), exportData.archivedMonths)
            assertEquals(listOf(task.id), exportData.tasks.map { it.id })

            // Meta-first deletion order without pre-read
            Mockito.clearInvocations(env.metaDocument)
            Mockito.`when`(env.metaDocument.delete()).thenReturn(successfulWrite())
            val archivedRef = Mockito.mock(DocumentReference::class.java)
            val archivedDoc =
                Mockito.mock(DocumentSnapshot::class.java).also {
                    Mockito.`when`(it.reference).thenReturn(archivedRef)
                }
            val taskRef = Mockito.mock(DocumentReference::class.java)
            val taskDocSnap =
                Mockito
                    .mock(
                        DocumentSnapshot::class.java,
                    ).also { Mockito.`when`(it.reference).thenReturn(taskRef) }

            val archivedDelQuery =
                stubSelfReturningQuery(
                    Source.SERVER,
                    Tasks.forResult(stubQueryPage(archivedDoc)),
                    Tasks.forResult(stubEmptyPage()),
                )
            val tasksDelQuery =
                stubSelfReturningQuery(
                    Source.SERVER,
                    Tasks.forResult(stubQueryPage(taskDocSnap)),
                    Tasks.forResult(stubEmptyPage()),
                )
            Mockito.`when`(env.archivedMonthsCollection.limit(450L)).thenReturn(archivedDelQuery)
            Mockito.`when`(env.tasksCollection.limit(450L)).thenReturn(tasksDelQuery)
            val archivedBatch = stubWriteBatch()
            val tasksBatch = stubWriteBatch()
            Mockito.`when`(env.db.batch()).thenReturn(archivedBatch, tasksBatch)

            repository(connectivityRepository = onlineConnectivity).deleteAllUserData()
            val inOrder = Mockito.inOrder(env.metaDocument, archivedBatch, tasksBatch)
            inOrder.verify(env.metaDocument).delete()
            inOrder.verify(archivedBatch).delete(archivedRef)
            inOrder.verify(archivedBatch).commit()
            inOrder.verify(tasksBatch).delete(taskRef)
            inOrder.verify(tasksBatch).commit()
            Mockito.verify(env.metaDocument, Mockito.never()).get(Mockito.any(Source::class.java))

            // Hanging server delete times out cleanly without logging fatal diagnostics
            val reported = mutableListOf<Throwable>()
            val hangingDelete = TaskCompletionSource<Void>()
            Mockito.`when`(env.metaDocument.delete()).thenReturn(hangingDelete.task)
            val timeoutError =
                runCatching {
                    repository(
                        connectivityRepository = onlineConnectivity,
                        deleteUserDataStepTimeoutMillis = 1_000L,
                        diagnosticReporter = { _, _, error, _ -> reported += error },
                    ).deleteAllUserData()
                }.exceptionOrNull()
            assertTrue(timeoutError is TimeoutCancellationException)
            assertTrue(reported.isEmpty())

            // Null meta export returns null journalMeta
            val absentMeta = stubMetaSnapshot(exists = false)
            Mockito.`when`(env.metaDocument.get(Source.SERVER)).thenReturn(Tasks.forResult(absentMeta))
            val emptyExportQuery = stubSelfReturningQuery(Source.SERVER, Tasks.forResult(stubEmptyPage()))
            Mockito.`when`(env.archivedMonthsCollection.orderBy(FieldPath.documentId())).thenReturn(emptyExportQuery)
            Mockito.`when`(env.tasksCollection.orderBy(FieldPath.documentId())).thenReturn(emptyExportQuery)
            assertNull(repository(connectivityRepository = onlineConnectivity).fetchJournalExportData().journalMeta)
        }

    private fun repository(
        scopedUserId: String? = TEST_UID,
        connectivityRepository: ConnectivityRepository = offlineConnectivity,
        onFatalWriteError: (Throwable) -> Unit = {},
        deleteUserDataStepTimeoutMillis: Long = 30_000L,
        exportStepTimeoutMillis: Long = 30_000L,
        exportPageSize: Long = 500L,
        diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
    ): FirestoreTaskRepository =
        FirestoreTaskRepository(
            db = env.db,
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

    private fun stubTaskDocumentSnapshot(
        exists: Boolean,
        dto: FirestoreTaskDto?,
    ): DocumentSnapshot =
        Mockito.mock(DocumentSnapshot::class.java).also { snap ->
            Mockito.`when`(snap.exists()).thenReturn(exists)
            Mockito
                .`when`(snap.toObject(FirestoreTaskDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
                .thenReturn(dto)
        }

    private fun stubDocumentSnapshotListener(
        doc: DocumentReference,
        vararg snapshots: DocumentSnapshot,
    ): ListenerRegistration {
        val registration = Mockito.mock(ListenerRegistration::class.java)
        Mockito
            .`when`(
                doc.addSnapshotListener(
                    Mockito.any(Executor::class.java),
                    Mockito.any(MetadataChanges::class.java),
                    Mockito.any<EventListener<DocumentSnapshot>>(),
                ),
            ).thenAnswer { invocation ->
                val listener = invocation.getArgument<EventListener<DocumentSnapshot>>(2)
                snapshots.forEach { listener.onEvent(it, null) }
                registration
            }
        return registration
    }

    private fun stubQuerySnapshotListener(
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

    private fun stubSnapshotError(
        query: Query,
        errorProvider: () -> FirebaseFirestoreException,
    ) {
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
                listener.onEvent(null, errorProvider())
                registration
            }
    }

    private fun successfulWrite() = Tasks.forResult<Void>(null)

    @Suppress("UNCHECKED_CAST")
    private fun captureMap(verify: (ArgumentCaptor<Map<String, Any>>) -> Unit): Map<String, Any> {
        val captor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, Any>>
        verify(captor)
        return captor.value
    }
}

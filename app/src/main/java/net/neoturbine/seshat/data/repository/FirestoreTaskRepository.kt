package net.neoturbine.seshat.data.repository

import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import net.neoturbine.seshat.data.remote.FirestoreRolloverExecutor
import net.neoturbine.seshat.data.remote.FirestoreRolloverRequest
import net.neoturbine.seshat.data.remote.FirestoreUserScope
import net.neoturbine.seshat.data.remote.buildFirestoreTaskUpdateMap
import net.neoturbine.seshat.data.remote.buildJournalMetaCreateMap
import net.neoturbine.seshat.data.remote.buildJournalMetaUpdateMap
import net.neoturbine.seshat.data.remote.commitFirestoreWrite
import net.neoturbine.seshat.data.remote.crashOnMainLooper
import net.neoturbine.seshat.data.remote.deleteCollectionInServerBatches
import net.neoturbine.seshat.data.remote.fetchArchivedMonthsPage
import net.neoturbine.seshat.data.remote.fetchNonEmptyMonthsInRange
import net.neoturbine.seshat.data.remote.fetchPaginatedServerDocuments
import net.neoturbine.seshat.data.remote.findFirestoreException
import net.neoturbine.seshat.data.remote.isFatalFirestoreWriteFailure
import net.neoturbine.seshat.data.remote.logFirestoreFailure
import net.neoturbine.seshat.data.remote.nextUnknownMonth
import net.neoturbine.seshat.data.remote.requireValidFirestoreDocumentId
import net.neoturbine.seshat.data.remote.toArchivedYearMonthOrNull
import net.neoturbine.seshat.data.remote.toDomainTaskOrNull
import net.neoturbine.seshat.data.remote.toDomainTasks
import net.neoturbine.seshat.data.remote.toFirestoreCreateMap
import net.neoturbine.seshat.data.remote.toJournalMeta
import net.neoturbine.seshat.data.remote.toJournalMetaOrNull
import net.neoturbine.seshat.domain.model.ArchivedMonthsPage
import net.neoturbine.seshat.domain.model.JournalExportData
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionSnapshot
import net.neoturbine.seshat.domain.model.RolloverCommitResult
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.TaskRepository
import java.time.LocalDate
import java.time.YearMonth

/**
 * Tri-state existence result for `users/{uid}/journal_meta/state`, confined to
 * [FirestoreTaskRepository.setLastDailyReflectionDate].
 *
 * Separating [CONFIRMED_ABSENT] from [UNKNOWN] prevents offline cache misses or transient
 * exceptions from speculatively issuing `set(... createdAt)` against an existing server document
 * (which `firestore.rules` rejects with `PERMISSION_DENIED`).
 */
internal enum class MetaExistence {
    EXISTS,
    CONFIRMED_ABSENT,
    UNKNOWN,
}

internal sealed interface DocumentLookupResult<out T> {
    data class Found<T>(
        val value: T,
    ) : DocumentLookupResult<T>

    data object ConfirmedMissing : DocumentLookupResult<Nothing>

    data object CacheMissUnavailable : DocumentLookupResult<Nothing>
}

internal fun resolveMetaExistence(
    knownToExist: Boolean,
    isOffline: Boolean,
    lookupResult: DocumentLookupResult<*>,
): MetaExistence {
    if (knownToExist) return MetaExistence.EXISTS
    return when (lookupResult) {
        is DocumentLookupResult.Found -> {
            MetaExistence.EXISTS
        }

        DocumentLookupResult.ConfirmedMissing -> {
            if (isOffline) MetaExistence.UNKNOWN else MetaExistence.CONFIRMED_ABSENT
        }

        DocumentLookupResult.CacheMissUnavailable -> {
            MetaExistence.UNKNOWN
        }
    }
}

/**
 * Cloud-backed [TaskRepository] adapter using user-scoped Firebase Firestore collections:
 * - `/users/{uid}/journal_meta/state`
 * - `/users/{uid}/tasks/{taskId}`
 * - `/users/{uid}/archived_months/{YYYY-MM}`
 *
 * All reads and writes enforce authenticated ownership via [requireUserScope] and mirror
 * `firestore.rules` 1:1. Firestore's built-in persistent local cache keeps reads and
 * writes responsive offline.
 */
class FirestoreTaskRepository(
    private val db: FirebaseFirestore,
    private val clockProvider: ClockProvider,
    private val connectivityRepository: ConnectivityRepository,
    private val scopedUserId: String? = null,
    private val auth: FirebaseAuth = Firebase.auth,
    private val onFatalWriteError: (Throwable) -> Unit = ::crashOnMainLooper,
    private val deleteUserDataStepTimeoutMillis: Long = DELETE_USER_DATA_STEP_TIMEOUT_MILLIS,
    private val exportStepTimeoutMillis: Long = EXPORT_STEP_TIMEOUT_MILLIS,
    private val exportPageSize: Long = EXPORT_PAGE_SIZE,
    private val diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) : TaskRepository {
    @Volatile
    private var metaDocKnownToExist: Boolean = false

    private fun requireUserScope(): FirestoreUserScope {
        val currentUid = auth.currentUser?.uid
        check(!currentUid.isNullOrBlank()) {
            "User must be signed in with Google before accessing Firestore."
        }
        check(scopedUserId == null || scopedUserId == currentUid) {
            "Signed-in user changed; refusing cross-user Firestore operation."
        }
        return FirestoreUserScope(db, currentUid)
    }

    private fun QuerySnapshot.toActiveMonthTasks(): List<Task> =
        toDomainTasks().filter { it.status != TaskStatus.MIGRATED }

    private fun QuerySnapshot.toPriorOpenTasks(beforeMonth: YearMonth): List<Task> =
        toDomainTasks().filter {
            it.status == TaskStatus.OPEN && it.activeMonth.isBefore(beforeMonth)
        }

    private fun <T> observeUserStream(createStream: (scope: FirestoreUserScope) -> Pair<String, Flow<T>>): Flow<T> =
        flow {
            val scope = requireUserScope()
            val (path, upstream) = createStream(scope)
            emitAll(
                upstream
                    .distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, path, scope.uid)
                        throw error
                    },
            )
        }

    private fun parseJournalMeta(snapshot: DocumentSnapshot): JournalMeta {
        if (snapshot.exists()) {
            metaDocKnownToExist = true
        }
        return snapshot.toJournalMeta(fallbackMonth = clockProvider.currentYearMonth())
    }

    override fun observeJournalMeta(): Flow<JournalMeta> =
        observeUserStream { scope ->
            scope.metaPath to scope.metaDoc.snapshots().map(::parseJournalMeta)
        }

    override suspend fun setLastDailyReflectionDate(date: LocalDate?) {
        val scope = requireUserScope()
        runFirestoreOp(scope.metaPath, scope.uid) {
            when (val metaExistence = checkMetaExistence(scope.metaDoc)) {
                MetaExistence.EXISTS, MetaExistence.UNKNOWN -> {
                    val updateMap =
                        buildJournalMetaUpdateMap(
                            updateLastDailyReflectionDate = true,
                            lastDailyReflectionDate = date,
                        )
                    try {
                        commitWrite(
                            task = scope.metaDoc.update(updateMap),
                            path = scope.metaPath,
                            uid = scope.uid,
                            ignoreNotFound = metaExistence == MetaExistence.UNKNOWN,
                        )
                    } catch (e: FirebaseFirestoreException) {
                        if (e.code != FirebaseFirestoreException.Code.NOT_FOUND) throw e
                        if (metaExistence == MetaExistence.EXISTS && auth.currentUser?.uid == scope.uid) {
                            logFirestoreFailure(scope.metaPath, e, diagnosticReporter)
                        }
                        if (date != null && auth.currentUser?.uid == scope.uid) {
                            createJournalMeta(
                                scope = scope,
                                activeYearMonth = clockProvider.currentYearMonth(),
                                lastDailyReflectionDate = date,
                            )
                        }
                    }
                }

                MetaExistence.CONFIRMED_ABSENT -> {
                    if (date != null) {
                        createJournalMeta(
                            scope = scope,
                            activeYearMonth = clockProvider.currentYearMonth(),
                            lastDailyReflectionDate = date,
                        )
                    }
                }
            }
        }
    }

    override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
        observeUserStream { scope ->
            scope.tasksPath to
                scope
                    .activeMonthTasksQuery(activeMonth)
                    .snapshots()
                    .map { it.toActiveMonthTasks() }
        }

    override fun observeOpenTasksBeforeMonth(beforeMonth: YearMonth): Flow<List<Task>> =
        observeUserStream { scope ->
            scope.tasksPath to
                scope
                    .priorOpenTasksQuery(beforeMonth)
                    .snapshots()
                    .map { it.toPriorOpenTasks(beforeMonth) }
        }

    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
        val scope = requireUserScope()
        return runFirestoreOp(scope.tasksPath, scope.uid) {
            val source = if (connectivityRepository.isCurrentlyOffline()) Source.CACHE else Source.SERVER
            scope
                .priorOpenTasksQuery(beforeMonth)
                .get(source)
                .await()
                .toPriorOpenTasks(beforeMonth)
        }
    }

    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
        val scope = requireUserScope()
        val meta =
            runFirestoreOp(scope.metaPath, scope.uid) {
                parseJournalMeta(scope.metaDoc.get(Source.SERVER).await())
            }
        val (activeTasks, priorOpenTasks) =
            runFirestoreOp(scope.tasksPath, scope.uid) {
                coroutineScope {
                    val activeDeferred =
                        async {
                            scope
                                .activeMonthTasksQuery(meta.activeYearMonth)
                                .get(Source.SERVER)
                                .await()
                                .toActiveMonthTasks()
                        }
                    val priorOpenDeferred =
                        async {
                            scope
                                .priorOpenTasksQuery(meta.activeYearMonth)
                                .get(Source.SERVER)
                                .await()
                                .toPriorOpenTasks(meta.activeYearMonth)
                        }
                    activeDeferred.await() to priorOpenDeferred.await()
                }
            }
        return ReflectionSnapshot(
            meta = meta,
            activeTasks = activeTasks,
            priorOpenTasks = priorOpenTasks,
        )
    }

    override suspend fun getTaskById(id: String): Task? {
        requireValidFirestoreDocumentId(id)
        val scope = requireUserScope()
        return runFirestoreOp(scope.taskPath(id), scope.uid) {
            getDocumentSnapshotOrNull(scope.taskDoc(id))?.toDomainTaskOrNull()
        }
    }

    override suspend fun createTask(task: Task) {
        val scope = requireUserScope()
        runFirestoreOp(scope.taskPath(task.id), scope.uid) {
            createTaskDocument(scope = scope, task = task)
        }
    }

    override suspend fun updateTask(
        existing: Task,
        updated: Task,
    ) {
        val scope = requireUserScope()
        val updatePayload = buildFirestoreTaskUpdateMap(existing, updated) ?: return
        val docPath = scope.taskPath(updated.id)
        runFirestoreOp(docPath, scope.uid) {
            commitWrite(scope.taskDoc(updated.id).update(updatePayload), docPath, scope.uid)
        }
    }

    override suspend fun upsertTask(task: Task) {
        val scope = requireUserScope()
        val docPath = scope.taskPath(task.id)
        runFirestoreOp(docPath, scope.uid) {
            val docRef = scope.taskDoc(task.id)
            when (val lookup = lookupDocumentSnapshot(docRef)) {
                is DocumentLookupResult.Found -> {
                    val existingTask = lookup.value.toDomainTaskOrNull()
                    if (existingTask == null) {
                        createTaskDocument(scope = scope, task = task)
                    } else {
                        buildFirestoreTaskUpdateMap(existingTask, task)?.let { updatePayload ->
                            commitWrite(docRef.update(updatePayload), docPath, scope.uid)
                        }
                    }
                }

                DocumentLookupResult.ConfirmedMissing -> {
                    createTaskDocument(scope = scope, task = task)
                }

                DocumentLookupResult.CacheMissUnavailable -> {
                    error(
                        "Cannot upsert task ${task.id} while offline without a cached document snapshot",
                    )
                }
            }
        }
    }

    override suspend fun deleteTask(id: String) {
        requireValidFirestoreDocumentId(id)
        val scope = requireUserScope()
        val docPath = scope.taskPath(id)
        runFirestoreOp(docPath, scope.uid) {
            commitWrite(scope.taskDoc(id).delete(), docPath, scope.uid)
        }
    }

    override suspend fun applyRollover(
        targetMonth: YearMonth,
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>,
        dailyReflectionDate: LocalDate?,
        advanceActiveMonth: Boolean,
        archivedMonths: Set<YearMonth>,
    ): RolloverCommitResult {
        if (connectivityRepository.isCurrentlyOffline()) {
            return RolloverCommitResult.Offline
        }
        val scope = requireUserScope()
        val request =
            FirestoreRolloverRequest(
                targetMonth = targetMonth,
                updatedClosingTasks = updatedClosingTasks,
                insertedTargetTasks = insertedTargetTasks,
                dailyReflectionDate = dailyReflectionDate,
                advanceActiveMonth = advanceActiveMonth,
                archivedMonths = archivedMonths,
            )
        val result =
            runFirestoreOp(scope.metaPath, scope.uid) {
                runCatching {
                    FirestoreRolloverExecutor.execute(
                        scope = scope,
                        request = request,
                    )
                }.getOrElse { error ->
                    if (error is Exception &&
                        auth.currentUser?.uid == scope.uid &&
                        isFatalFirestoreWriteFailure(error)
                    ) {
                        onFatalWriteError(error)
                    }
                    throw error
                }
            }
        if (result == RolloverCommitResult.Committed && advanceActiveMonth) {
            metaDocKnownToExist = true
        }
        return result
    }

    override suspend fun getNonEmptyMonthsInRange(
        startInclusive: YearMonth,
        endExclusive: YearMonth,
        knownNonEmptyMonths: Set<YearMonth>,
    ): Set<YearMonth> {
        val firstUnknown = nextUnknownMonth(startInclusive, endExclusive, knownNonEmptyMonths) ?: return emptySet()
        val scope = requireUserScope()
        return runFirestoreOp(scope.tasksPath, scope.uid) {
            val source = if (connectivityRepository.isCurrentlyOffline()) Source.CACHE else Source.SERVER
            fetchNonEmptyMonthsInRange(
                tasksCol = scope.tasksCollection,
                startInclusive = firstUnknown,
                endExclusive = endExclusive,
                knownNonEmptyMonths = knownNonEmptyMonths,
                source = source,
            )
        }
    }

    override suspend fun getArchivedMonthsPage(
        beforeMonth: YearMonth,
        pageSize: Int,
    ): ArchivedMonthsPage {
        require(pageSize > 0) { "pageSize must be positive, was $pageSize" }
        val scope = requireUserScope()
        return runFirestoreOp(scope.archivedMonthsPath, scope.uid) {
            val source = if (connectivityRepository.isCurrentlyOffline()) Source.CACHE else Source.SERVER
            fetchArchivedMonthsPage(
                archivedMonthsCol = scope.archivedMonthsCollection,
                beforeMonth = beforeMonth,
                pageSize = pageSize,
                source = source,
            )
        }
    }

    override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
        observeUserStream { scope ->
            scope.tasksPath to
                scope
                    .monthTasksQuery(yearMonth)
                    .snapshots()
                    .map { it.toDomainTasks() }
        }

    override suspend fun fetchJournalExportData(): JournalExportData {
        check(!connectivityRepository.isCurrentlyOffline()) {
            "Journal export requires an active internet connection."
        }
        val scope = requireUserScope()
        val journalMeta =
            runFirestoreOp(scope.metaPath, scope.uid) {
                withTimeout(exportStepTimeoutMillis) {
                    scope.metaDoc.get(Source.SERVER).await()
                }.toJournalMetaOrNull()
            }
        val archivedMonths =
            runFirestoreOp(scope.archivedMonthsPath, scope.uid) {
                fetchPaginatedServerDocuments(
                    collectionRef = scope.archivedMonthsCollection,
                    pageSize = exportPageSize,
                    stepTimeoutMillis = exportStepTimeoutMillis,
                ) { page -> page.documents.mapNotNull { it.toArchivedYearMonthOrNull() } }
            }
        val tasks =
            runFirestoreOp(scope.tasksPath, scope.uid) {
                fetchPaginatedServerDocuments(
                    collectionRef = scope.tasksCollection,
                    pageSize = exportPageSize,
                    stepTimeoutMillis = exportStepTimeoutMillis,
                ) { page -> page.toDomainTasks() }
            }
        return JournalExportData(
            journalMeta = journalMeta,
            tasks = tasks,
            archivedMonths = archivedMonths,
        )
    }

    override suspend fun deleteAllUserData() {
        check(!connectivityRepository.isCurrentlyOffline()) {
            "Account deletion requires an active internet connection."
        }
        val scope = requireUserScope()
        runFirestoreOp(scope.metaPath, scope.uid) {
            withTimeout(deleteUserDataStepTimeoutMillis) {
                scope.metaDoc.delete().await()
            }
            metaDocKnownToExist = false
        }
        runFirestoreOp(scope.archivedMonthsPath, scope.uid) {
            deleteCollectionInServerBatches(
                db = db,
                collectionRef = scope.archivedMonthsCollection,
                batchSize = DELETE_USER_DATA_BATCH_SIZE,
                stepTimeoutMillis = deleteUserDataStepTimeoutMillis,
            )
        }
        runFirestoreOp(scope.tasksPath, scope.uid) {
            deleteCollectionInServerBatches(
                db = db,
                collectionRef = scope.tasksCollection,
                batchSize = DELETE_USER_DATA_BATCH_SIZE,
                stepTimeoutMillis = deleteUserDataStepTimeoutMillis,
            )
        }
    }

    private suspend fun <T> runFirestoreOp(
        path: String,
        uid: String,
        block: suspend () -> T,
    ): T =
        runCatching {
            block()
        }.getOrElse { error ->
            val firestoreError = findFirestoreException(error)
            val isPlainCancellation = error is CancellationException && firestoreError == null
            if (error is Exception && !isPlainCancellation && auth.currentUser?.uid == uid) {
                logFirestoreFailure(path, error, diagnosticReporter)
            }
            throw error
        }

    private suspend fun checkMetaExistence(metaRef: DocumentReference): MetaExistence {
        if (metaDocKnownToExist) return MetaExistence.EXISTS
        val isOffline = connectivityRepository.isCurrentlyOffline()
        val lookupResult =
            try {
                lookupDocumentSnapshot(metaRef)
            } catch (e: CancellationException) {
                throw e
            } catch (_: FirebaseException) {
                DocumentLookupResult.CacheMissUnavailable
            }
        val existence =
            resolveMetaExistence(
                knownToExist = metaDocKnownToExist,
                isOffline = isOffline,
                lookupResult = lookupResult,
            )
        if (existence == MetaExistence.EXISTS) {
            metaDocKnownToExist = true
        }
        return existence
    }

    private suspend fun createTaskDocument(
        scope: FirestoreUserScope,
        task: Task,
    ) {
        commitWrite(
            task = scope.taskDoc(task.id).set(task.toFirestoreCreateMap()),
            path = scope.taskPath(task.id),
            uid = scope.uid,
        )
        ensureMetaInitializedIfConfirmedAbsent(scope = scope, fallbackActiveMonth = task.activeMonth)
    }

    private suspend fun createJournalMeta(
        scope: FirestoreUserScope,
        activeYearMonth: YearMonth,
        lastDailyReflectionDate: LocalDate? = null,
    ) {
        commitWrite(
            task =
                scope.metaDoc.set(
                    buildJournalMetaCreateMap(
                        activeYearMonth = activeYearMonth,
                        lastDailyReflectionDate = lastDailyReflectionDate,
                    ),
                ),
            path = scope.metaPath,
            uid = scope.uid,
        )
        metaDocKnownToExist = true
    }

    private suspend fun ensureMetaInitializedIfConfirmedAbsent(
        scope: FirestoreUserScope,
        fallbackActiveMonth: YearMonth,
    ) {
        if (metaDocKnownToExist || connectivityRepository.isCurrentlyOffline()) return
        val exists =
            try {
                scope.metaDoc
                    .get(Source.DEFAULT)
                    .await()
                    .exists()
            } catch (e: CancellationException) {
                throw e
            } catch (_: FirebaseException) {
                return
            }
        if (exists) {
            metaDocKnownToExist = true
            return
        }
        try {
            createJournalMeta(
                scope = scope,
                activeYearMonth = fallbackActiveMonth,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseException) {
            if (auth.currentUser?.uid == scope.uid) {
                logFirestoreFailure(scope.metaPath, e, diagnosticReporter)
            }
        }
    }

    private suspend fun lookupDocumentSnapshot(docRef: DocumentReference): DocumentLookupResult<DocumentSnapshot> {
        val snapshot =
            if (connectivityRepository.isCurrentlyOffline()) {
                try {
                    docRef.get(Source.CACHE).await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                        return DocumentLookupResult.CacheMissUnavailable
                    }
                    throw e
                }
            } else {
                docRef.get(Source.DEFAULT).await()
            }
        return if (snapshot.exists()) {
            DocumentLookupResult.Found(snapshot)
        } else {
            DocumentLookupResult.ConfirmedMissing
        }
    }

    private suspend fun getDocumentSnapshotOrNull(docRef: DocumentReference): DocumentSnapshot? =
        when (val lookup = lookupDocumentSnapshot(docRef)) {
            is DocumentLookupResult.Found -> lookup.value
            DocumentLookupResult.ConfirmedMissing, DocumentLookupResult.CacheMissUnavailable -> null
        }

    private suspend fun commitWrite(
        task: com.google.android.gms.tasks.Task<*>,
        path: String,
        uid: String,
        ignoreNotFound: Boolean = false,
    ) = commitFirestoreWrite(
        task = task,
        isOffline = connectivityRepository.isCurrentlyOffline(),
        path = path,
        isSameSignedInUser = { auth.currentUser?.uid == uid },
        onFatalWriteError = onFatalWriteError,
        ignoreNotFound = ignoreNotFound,
        diagnosticReporter = diagnosticReporter,
    )

    private fun handleFlowError(
        error: Throwable,
        path: String,
        uid: String,
    ) {
        val firestoreError = findFirestoreException(error)
        if (firestoreError == null && error is CancellationException) {
            throw error
        }
        if (auth.currentUser?.uid == uid) {
            logFirestoreFailure(path, error, diagnosticReporter)
        }
    }

    private companion object {
        const val DELETE_USER_DATA_BATCH_SIZE = 450L
        const val DELETE_USER_DATA_STEP_TIMEOUT_MILLIS = 30_000L
        const val EXPORT_PAGE_SIZE = 500L
        const val EXPORT_STEP_TIMEOUT_MILLIS = 30_000L
    }
}

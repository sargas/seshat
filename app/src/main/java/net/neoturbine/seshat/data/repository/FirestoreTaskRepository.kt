package net.neoturbine.seshat.data.repository

import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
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
import net.neoturbine.seshat.data.remote.DocumentLookupResult
import net.neoturbine.seshat.data.remote.FirestoreRolloverExecutor
import net.neoturbine.seshat.data.remote.FirestoreRolloverRequest
import net.neoturbine.seshat.data.remote.FirestoreUserScope
import net.neoturbine.seshat.data.remote.MetaExistence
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
import net.neoturbine.seshat.data.remote.lookupFirestoreDocument
import net.neoturbine.seshat.data.remote.nextUnknownMonth
import net.neoturbine.seshat.data.remote.requireValidFirestoreDocumentId
import net.neoturbine.seshat.data.remote.resolveMetaExistence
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
 * Cloud-backed [TaskRepository] adapter using user-scoped Firebase Firestore collections:
 * - `/users/{uid}/journal_meta/state`
 * - `/users/{uid}/tasks/{taskId}`
 *
 * All reads and writes enforce authenticated ownership via [requireUserId] and mirror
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

    private fun requireUserId(): String {
        val currentUid = auth.currentUser?.uid
        check(!currentUid.isNullOrBlank()) {
            "User must be signed in with Google before accessing Firestore."
        }
        check(scopedUserId == null || scopedUserId == currentUid) {
            "Signed-in user changed; refusing cross-user Firestore operation."
        }
        return currentUid
    }

    private fun userScope(uid: String): FirestoreUserScope = FirestoreUserScope(db, uid)

    private fun metaDocRef(uid: String): DocumentReference = userScope(uid).metaDoc

    private fun tasksCollection(uid: String) = userScope(uid).tasksCollection

    private fun archivedMonthsCollection(uid: String) = userScope(uid).archivedMonthsCollection

    private fun tasksPath(uid: String): String = userScope(uid).tasksPath

    private fun archivedMonthsPath(uid: String): String = userScope(uid).archivedMonthsPath

    private fun activeMonthTasksQuery(
        uid: String,
        activeMonth: YearMonth,
    ): Query = userScope(uid).activeMonthTasksQuery(activeMonth)

    private fun priorOpenTasksQuery(
        uid: String,
        beforeMonth: YearMonth,
    ): Query = userScope(uid).priorOpenTasksQuery(beforeMonth)

    private fun QuerySnapshot.toActiveMonthTasks(): List<Task> =
        toDomainTasks().filter { it.status != TaskStatus.MIGRATED }

    private fun QuerySnapshot.toPriorOpenTasks(beforeMonth: YearMonth): List<Task> =
        toDomainTasks().filter {
            it.status == TaskStatus.OPEN && it.activeMonth.isBefore(beforeMonth)
        }

    private fun <T> observeUserStream(createStream: (uid: String) -> Pair<String, Flow<T>>): Flow<T> =
        flow {
            val uid = requireUserId()
            val (path, upstream) = createStream(uid)
            emitAll(
                upstream
                    .distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, path, uid)
                        throw error
                    },
            )
        }

    private fun fallbackMetaPath(): String = userScope(auth.currentUser?.uid ?: "unauthenticated").metaPath

    private fun fallbackTaskPath(taskId: String): String =
        userScope(auth.currentUser?.uid ?: "unauthenticated").taskPath(taskId)

    private fun parseJournalMeta(snapshot: DocumentSnapshot): JournalMeta {
        if (snapshot.exists()) {
            metaDocKnownToExist = true
        }
        return snapshot.toJournalMeta(fallbackMonth = clockProvider.currentYearMonth())
    }

    override fun observeJournalMeta(): Flow<JournalMeta> =
        observeUserStream { uid ->
            val docRef = metaDocRef(uid)
            docRef.path to docRef.snapshots().map(::parseJournalMeta)
        }

    override suspend fun setLastDailyReflectionDate(date: LocalDate?) =
        runFirestoreWrite(
            initialPath = fallbackMetaPath(),
        ) { setPath ->
            val uid = requireUserId()
            val metaRef = metaDocRef(uid)
            val docPath = metaRef.path
            setPath(docPath)

            when (val metaExistence = checkMetaExistence(metaRef)) {
                MetaExistence.EXISTS, MetaExistence.UNKNOWN -> {
                    val updateMap =
                        buildJournalMetaUpdateMap(
                            updateLastDailyReflectionDate = true,
                            lastDailyReflectionDate = date,
                        )
                    try {
                        commitWrite(
                            task = metaRef.update(updateMap),
                            path = docPath,
                            uid = uid,
                            ignoreNotFound = metaExistence == MetaExistence.UNKNOWN,
                        )
                    } catch (e: FirebaseFirestoreException) {
                        if (e.code != FirebaseFirestoreException.Code.NOT_FOUND) throw e
                        if (metaExistence == MetaExistence.EXISTS && auth.currentUser?.uid == uid) {
                            logFirestoreFailure(docPath, e, diagnosticReporter)
                        }
                        if (date != null) {
                            createJournalMeta(
                                metaRef = metaRef,
                                uid = uid,
                                activeYearMonth = clockProvider.currentYearMonth(),
                                lastDailyReflectionDate = date,
                            )
                        }
                    }
                }

                MetaExistence.CONFIRMED_ABSENT -> {
                    if (date != null) {
                        createJournalMeta(
                            metaRef = metaRef,
                            uid = uid,
                            activeYearMonth = clockProvider.currentYearMonth(),
                            lastDailyReflectionDate = date,
                        )
                    }
                }
            }
        }

    override fun observeActiveMonthTasks(activeMonth: YearMonth): Flow<List<Task>> =
        observeUserStream { uid ->
            tasksPath(uid) to
                activeMonthTasksQuery(uid, activeMonth)
                    .snapshots()
                    .map { it.toActiveMonthTasks() }
        }

    override fun observeOpenTasksBeforeMonth(beforeMonth: YearMonth): Flow<List<Task>> =
        observeUserStream { uid ->
            tasksPath(uid) to
                priorOpenTasksQuery(uid, beforeMonth)
                    .snapshots()
                    .map { it.toPriorOpenTasks(beforeMonth) }
        }

    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
        val uid = requireUserId()
        return runFirestoreRead(tasksPath(uid)) {
            val source = if (connectivityRepository.isCurrentlyOffline()) Source.CACHE else Source.SERVER
            priorOpenTasksQuery(uid, beforeMonth)
                .get(source)
                .await()
                .toPriorOpenTasks(beforeMonth)
        }
    }

    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
        val uid = requireUserId()
        val metaRef = metaDocRef(uid)
        val meta =
            runFirestoreRead(metaRef.path) {
                parseJournalMeta(metaRef.get(Source.SERVER).await())
            }
        val (activeTasks, priorOpenTasks) =
            runFirestoreRead(tasksPath(uid)) {
                coroutineScope {
                    val activeDeferred =
                        async {
                            activeMonthTasksQuery(uid, meta.activeYearMonth)
                                .get(Source.SERVER)
                                .await()
                                .toActiveMonthTasks()
                        }
                    val priorOpenDeferred =
                        async {
                            priorOpenTasksQuery(uid, meta.activeYearMonth)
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
        val uid = requireUserId()
        val docRef = tasksCollection(uid).document(id)
        return runFirestoreRead(docRef.path) {
            val snapshot = getDocumentSnapshotOrNull(docRef)
            snapshot?.toDomainTaskOrNull()
        }
    }

    override suspend fun createTask(task: Task) =
        runFirestoreWrite(
            initialPath = fallbackTaskPath(task.id),
        ) { setPath ->
            val uid = requireUserId()
            val docRef = tasksCollection(uid).document(task.id)
            setPath(docRef.path)
            createTaskDocument(docRef = docRef, task = task, uid = uid)
        }

    override suspend fun updateTask(
        existing: Task,
        updated: Task,
    ) = runFirestoreWrite(
        initialPath = fallbackTaskPath(updated.id),
    ) { setPath ->
        val uid = requireUserId()
        val docRef = tasksCollection(uid).document(updated.id)
        val docPath = docRef.path
        setPath(docPath)

        buildFirestoreTaskUpdateMap(existing, updated)?.let { updatePayload ->
            commitWrite(docRef.update(updatePayload), docPath, uid)
        }
    }

    override suspend fun upsertTask(task: Task) =
        runFirestoreWrite(
            initialPath = fallbackTaskPath(task.id),
        ) { setPath ->
            val uid = requireUserId()
            val docRef = tasksCollection(uid).document(task.id)
            val docPath = docRef.path
            setPath(docPath)

            when (val lookup = lookupDocumentSnapshot(docRef)) {
                is DocumentLookupResult.Found -> {
                    val existingTask = lookup.value.toDomainTaskOrNull()
                    if (existingTask == null) {
                        createTaskDocument(docRef = docRef, task = task, uid = uid)
                    } else {
                        buildFirestoreTaskUpdateMap(existingTask, task)?.let { updatePayload ->
                            commitWrite(docRef.update(updatePayload), docPath, uid)
                        }
                    }
                }

                DocumentLookupResult.ConfirmedMissing -> {
                    createTaskDocument(docRef = docRef, task = task, uid = uid)
                }

                DocumentLookupResult.CacheMissUnavailable -> {
                    error(
                        "Cannot upsert task ${task.id} while offline without a cached document snapshot",
                    )
                }
            }
        }

    override suspend fun deleteTask(id: String) =
        runFirestoreWrite(
            initialPath = fallbackTaskPath(id),
        ) { setPath ->
            requireValidFirestoreDocumentId(id)
            val uid = requireUserId()
            val docRef = tasksCollection(uid).document(id)
            setPath(docRef.path)
            commitWrite(docRef.delete(), docRef.path, uid)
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
        var result: RolloverCommitResult = RolloverCommitResult.Committed
        runFirestoreWrite(
            initialPath = fallbackMetaPath(),
        ) { setPath ->
            val scope = userScope(requireUserId())
            setPath(scope.metaPath)

            val request =
                FirestoreRolloverRequest(
                    targetMonth = targetMonth,
                    updatedClosingTasks = updatedClosingTasks,
                    insertedTargetTasks = insertedTargetTasks,
                    dailyReflectionDate = dailyReflectionDate,
                    advanceActiveMonth = advanceActiveMonth,
                    archivedMonths = archivedMonths,
                )

            result =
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
        val uid = requireUserId()
        return runFirestoreRead(tasksPath(uid)) {
            val source = if (connectivityRepository.isCurrentlyOffline()) Source.CACHE else Source.SERVER
            fetchNonEmptyMonthsInRange(
                tasksCol = tasksCollection(uid),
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
        val uid = requireUserId()
        return runFirestoreRead(archivedMonthsPath(uid)) {
            val source = if (connectivityRepository.isCurrentlyOffline()) Source.CACHE else Source.SERVER
            fetchArchivedMonthsPage(
                archivedMonthsCol = archivedMonthsCollection(uid),
                beforeMonth = beforeMonth,
                pageSize = pageSize,
                source = source,
            )
        }
    }

    override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
        observeUserStream { uid ->
            val scope = userScope(uid)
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
        val uid = requireUserId()
        val metaRef = metaDocRef(uid)
        val journalMeta =
            runFirestoreRead(metaRef.path) {
                withTimeout(exportStepTimeoutMillis) {
                    metaRef.get(Source.SERVER).await()
                }.toJournalMetaOrNull()
            }
        val archivedMonths =
            runFirestoreRead(archivedMonthsPath(uid)) {
                fetchPaginatedServerDocuments(
                    collectionRef = archivedMonthsCollection(uid),
                    pageSize = exportPageSize,
                    stepTimeoutMillis = exportStepTimeoutMillis,
                ) { page -> page.documents.mapNotNull { it.toArchivedYearMonthOrNull() } }
            }
        val tasks =
            runFirestoreRead(tasksPath(uid)) {
                fetchPaginatedServerDocuments(
                    collectionRef = tasksCollection(uid),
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

    override suspend fun deleteAllUserData() =
        runFirestoreWrite(
            initialPath = fallbackMetaPath(),
        ) { setPath ->
            check(!connectivityRepository.isCurrentlyOffline()) {
                "Account deletion requires an active internet connection."
            }
            val uid = requireUserId()
            val metaRef = metaDocRef(uid)
            setPath(metaRef.path)
            withTimeout(deleteUserDataStepTimeoutMillis) {
                metaRef.delete().await()
            }
            metaDocKnownToExist = false

            setPath(archivedMonthsPath(uid))
            deleteCollectionInServerBatches(
                db = db,
                collectionRef = archivedMonthsCollection(uid),
                batchSize = DELETE_USER_DATA_BATCH_SIZE,
                stepTimeoutMillis = deleteUserDataStepTimeoutMillis,
            )
            setPath(tasksPath(uid))
            deleteCollectionInServerBatches(
                db = db,
                collectionRef = tasksCollection(uid),
                batchSize = DELETE_USER_DATA_BATCH_SIZE,
                stepTimeoutMillis = deleteUserDataStepTimeoutMillis,
            )
        }

    private suspend fun <T> runFirestoreRead(
        path: String,
        block: suspend () -> T,
    ): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseException) {
            logFirestoreFailure(path, e, diagnosticReporter)
            throw e
        } catch (e: IllegalStateException) {
            logFirestoreFailure(path, e, diagnosticReporter)
            throw e
        }

    private suspend fun runFirestoreWrite(
        initialPath: String,
        block: suspend (updatePath: (String) -> Unit) -> Unit,
    ) {
        var docPath = initialPath
        runCatching {
            block { docPath = it }
        }.getOrElse { error ->
            val isPlainCancellation =
                error is CancellationException && findFirestoreException(error) == null
            if (error is Exception && !isPlainCancellation) {
                logFirestoreFailure(docPath, error, diagnosticReporter)
            }
            throw error
        }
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
        docRef: DocumentReference,
        task: Task,
        uid: String,
    ) {
        commitWrite(docRef.set(task.toFirestoreCreateMap()), docRef.path, uid)
        ensureMetaInitializedIfConfirmedAbsent(uid, task.activeMonth)
    }

    private suspend fun createJournalMeta(
        metaRef: DocumentReference,
        uid: String,
        activeYearMonth: YearMonth,
        lastDailyReflectionDate: LocalDate? = null,
    ) {
        commitWrite(
            metaRef.set(
                buildJournalMetaCreateMap(
                    activeYearMonth = activeYearMonth,
                    lastDailyReflectionDate = lastDailyReflectionDate,
                ),
            ),
            metaRef.path,
            uid,
        )
        metaDocKnownToExist = true
    }

    private suspend fun ensureMetaInitializedIfConfirmedAbsent(
        uid: String,
        fallbackActiveMonth: YearMonth,
    ) {
        if (metaDocKnownToExist || connectivityRepository.isCurrentlyOffline()) return
        val metaRef = metaDocRef(uid)
        if (checkMetaExistence(metaRef) != MetaExistence.CONFIRMED_ABSENT) return
        try {
            createJournalMeta(
                metaRef = metaRef,
                uid = uid,
                activeYearMonth = fallbackActiveMonth,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseException) {
            logFirestoreFailure(metaRef.path, e, diagnosticReporter)
        }
    }

    private suspend fun lookupDocumentSnapshot(docRef: DocumentReference): DocumentLookupResult<DocumentSnapshot> =
        lookupFirestoreDocument(docRef, isOffline = connectivityRepository.isCurrentlyOffline())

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
        val exceptionToLog = firestoreError ?: error
        if (auth.currentUser?.uid == uid) {
            logFirestoreFailure(path, exceptionToLog, diagnosticReporter)
        }
    }

    private companion object {
        const val DELETE_USER_DATA_BATCH_SIZE = 450L
        const val DELETE_USER_DATA_STEP_TIMEOUT_MILLIS = 30_000L
        const val EXPORT_PAGE_SIZE = 500L
        const val EXPORT_STEP_TIMEOUT_MILLIS = 30_000L
    }
}

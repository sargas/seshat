package net.neoturbine.seshat.data.repository

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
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
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.remote.DocumentLookupResult
import net.neoturbine.seshat.data.remote.FirestoreRolloverExecutor
import net.neoturbine.seshat.data.remote.FirestoreRolloverRequest
import net.neoturbine.seshat.data.remote.FirestoreTaskDto
import net.neoturbine.seshat.data.remote.MetaExistence
import net.neoturbine.seshat.data.remote.buildFirestoreTaskUpdateMap
import net.neoturbine.seshat.data.remote.buildJournalMetaCreateMap
import net.neoturbine.seshat.data.remote.buildJournalMetaUpdateMap
import net.neoturbine.seshat.data.remote.commitFirestoreWrite
import net.neoturbine.seshat.data.remote.crashOnMainLooper
import net.neoturbine.seshat.data.remote.findFirestoreException
import net.neoturbine.seshat.data.remote.logFirestoreFailure
import net.neoturbine.seshat.data.remote.lookupFirestoreDocument
import net.neoturbine.seshat.data.remote.requireValidFirestoreDocumentId
import net.neoturbine.seshat.data.remote.resolveMetaExistence
import net.neoturbine.seshat.data.remote.toDomainOrNull
import net.neoturbine.seshat.data.remote.toDomainTasks
import net.neoturbine.seshat.data.remote.toFirestoreCreateMap
import net.neoturbine.seshat.data.remote.toJournalMeta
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
    private val diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
) : TaskRepository {
    constructor(
        context: Context,
        clockProvider: ClockProvider,
        connectivityRepository: ConnectivityRepository,
        scopedUserId: String? = null,
    ) : this(
        db =
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id),
            ),
        clockProvider = clockProvider,
        connectivityRepository = connectivityRepository,
        scopedUserId = scopedUserId,
    )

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

    private fun metaDocRef(uid: String): DocumentReference =
        db
            .collection(COLLECTION_USERS)
            .document(uid)
            .collection(COLLECTION_JOURNAL_META)
            .document(DOC_META_STATE)

    private fun tasksCollection(uid: String) =
        db
            .collection(COLLECTION_USERS)
            .document(uid)
            .collection(COLLECTION_TASKS)

    private fun fallbackMetaPath(): String {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        return "$COLLECTION_USERS/$uid/$COLLECTION_JOURNAL_META/$DOC_META_STATE"
    }

    private fun fallbackTaskPath(taskId: String): String {
        val uid = auth.currentUser?.uid ?: "unauthenticated"
        return "$COLLECTION_USERS/$uid/$COLLECTION_TASKS/$taskId"
    }

    private fun parseJournalMeta(snapshot: DocumentSnapshot): JournalMeta {
        if (snapshot.exists()) {
            metaDocKnownToExist = true
        }
        return snapshot.toJournalMeta(fallbackMonth = clockProvider.currentYearMonth())
    }

    override fun observeJournalMeta(): Flow<JournalMeta> =
        flow {
            val uid = requireUserId()
            val docRef = metaDocRef(uid)
            emitAll(
                docRef
                    .snapshots()
                    .map(::parseJournalMeta)
                    .distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, docRef.path, uid)
                        throw error
                    },
            )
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
                        if (metaExistence == MetaExistence.EXISTS) {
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
        flow {
            val uid = requireUserId()
            val path = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
            val query =
                tasksCollection(uid)
                    .whereGreaterThanOrEqualTo(FIELD_ACTIVE_MONTH, activeMonth.toString())
            emitAll(
                query
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toDomainTasks().filter { it.status != TaskStatus.MIGRATED }
                    }.distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, path, uid)
                        throw error
                    },
            )
        }

    override fun observeOpenTasksBeforeMonth(beforeMonth: YearMonth): Flow<List<Task>> =
        flow {
            val uid = requireUserId()
            val path = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
            val query =
                tasksCollection(uid)
                    .whereEqualTo(FIELD_STATUS, TaskStatus.OPEN.name)
                    .whereLessThan(FIELD_ACTIVE_MONTH, beforeMonth.toString())
            emitAll(
                query
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toDomainTasks().filter {
                            it.status == TaskStatus.OPEN && it.activeMonth.isBefore(beforeMonth)
                        }
                    }.distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, path, uid)
                        throw error
                    },
            )
        }

    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
        val uid = requireUserId()
        val path = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
        return runFirestoreRead(path) {
            val query =
                tasksCollection(uid)
                    .whereEqualTo(FIELD_STATUS, TaskStatus.OPEN.name)
                    .whereLessThan(FIELD_ACTIVE_MONTH, beforeMonth.toString())
            val snapshot =
                if (connectivityRepository.isCurrentlyOffline()) {
                    query.get(Source.CACHE).await()
                } else {
                    query.get(Source.SERVER).await()
                }
            snapshot.toDomainTasks().filter {
                it.status == TaskStatus.OPEN && it.activeMonth.isBefore(beforeMonth)
            }
        }
    }

    override suspend fun fetchServerReflectionSnapshot(): ReflectionSnapshot {
        val uid = requireUserId()
        val metaRef = metaDocRef(uid)
        val meta =
            runFirestoreRead(metaRef.path) {
                parseJournalMeta(metaRef.get(Source.SERVER).await())
            }
        val tasksPath = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
        val (activeTasks, priorOpenTasks) =
            runFirestoreRead(tasksPath) {
                coroutineScope {
                    val activeDeferred =
                        async {
                            tasksCollection(uid)
                                .whereGreaterThanOrEqualTo(FIELD_ACTIVE_MONTH, meta.activeYearMonth.toString())
                                .get(Source.SERVER)
                                .await()
                                .toDomainTasks()
                                .filter { it.status != TaskStatus.MIGRATED }
                        }
                    val priorOpenDeferred =
                        async {
                            tasksCollection(uid)
                                .whereEqualTo(FIELD_STATUS, TaskStatus.OPEN.name)
                                .whereLessThan(FIELD_ACTIVE_MONTH, meta.activeYearMonth.toString())
                                .get(Source.SERVER)
                                .await()
                                .toDomainTasks()
                                .filter {
                                    it.status == TaskStatus.OPEN && it.activeMonth.isBefore(meta.activeYearMonth)
                                }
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
            if (snapshot == null || !snapshot.exists()) return@runFirestoreRead null
            snapshot
                .toObject(
                    FirestoreTaskDto::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )?.toDomainOrNull()
        }
    }

    override suspend fun createTask(task: Task) =
        runFirestoreWrite(
            initialPath = fallbackTaskPath(task.id),
        ) { setPath ->
            validateTaskForWrite(task)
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
        validateTaskForWrite(updated)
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
            validateTaskForWrite(task)

            val uid = requireUserId()
            val docRef = tasksCollection(uid).document(task.id)
            val docPath = docRef.path
            setPath(docPath)

            when (val lookup = lookupDocumentSnapshot(docRef)) {
                is DocumentLookupResult.Found -> {
                    val existingTask =
                        lookup.value
                            .toObject(
                                FirestoreTaskDto::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                            )?.toDomainOrNull()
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
    ): RolloverCommitResult {
        if (connectivityRepository.isCurrentlyOffline()) {
            return RolloverCommitResult.Offline
        }
        var result: RolloverCommitResult = RolloverCommitResult.Committed
        runFirestoreWrite(
            initialPath = fallbackMetaPath(),
        ) { setPath ->
            val uid = requireUserId()
            val metaRef = metaDocRef(uid)
            val path = metaRef.path
            setPath(path)

            val request =
                FirestoreRolloverRequest(
                    uid = uid,
                    metaRef = metaRef,
                    tasksCol = tasksCollection(uid),
                    path = path,
                    targetMonth = targetMonth,
                    updatedClosingTasks = updatedClosingTasks,
                    insertedTargetTasks = insertedTargetTasks,
                    dailyReflectionDate = dailyReflectionDate,
                    advanceActiveMonth = advanceActiveMonth,
                )

            result =
                FirestoreRolloverExecutor.execute(
                    db = db,
                    request = request,
                    checkMetaExistence = ::checkMetaExistence,
                    commitBatchWrite = { task, ignoreNotFound ->
                        commitWrite(task = task, path = path, uid = uid, ignoreNotFound = ignoreNotFound)
                    },
                    onMetaConfirmedExisting = { metaDocKnownToExist = true },
                )
        }
        return result
    }

    override fun observeClosedMonthsTasks(beforeMonth: YearMonth): Flow<List<Task>> =
        flow {
            val uid = requireUserId()
            val path = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
            val query =
                tasksCollection(uid)
                    .whereLessThan(FIELD_ACTIVE_MONTH, beforeMonth.toString())
            emitAll(
                query
                    .snapshots()
                    .map { snapshot -> snapshot.toDomainTasks() }
                    .distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, path, uid)
                        throw error
                    },
            )
        }

    override fun observeAllTasksForMonth(yearMonth: YearMonth): Flow<List<Task>> =
        flow {
            val uid = requireUserId()
            val path = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
            val query =
                tasksCollection(uid)
                    .whereEqualTo(FIELD_ACTIVE_MONTH, yearMonth.toString())
            emitAll(
                query
                    .snapshots()
                    .map { snapshot -> snapshot.toDomainTasks() }
                    .distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, path, uid)
                        throw error
                    },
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

            val tasksCol = tasksCollection(uid)
            val tasksPath = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
            setPath(tasksPath)
            while (true) {
                val page =
                    withTimeout(deleteUserDataStepTimeoutMillis) {
                        tasksCol.limit(DELETE_USER_DATA_BATCH_SIZE).get(Source.SERVER).await()
                    }
                if (page.isEmpty) break
                val batch = db.batch()
                page.documents.forEach { doc ->
                    batch.delete(doc.reference)
                }
                withTimeout(deleteUserDataStepTimeoutMillis) {
                    batch.commit().await()
                }
            }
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
        try {
            block { docPath = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseException) {
            rethrowFirestoreError(e, docPath)
        } catch (e: IllegalArgumentException) {
            rethrowFirestoreError(e, docPath)
        } catch (e: IllegalStateException) {
            rethrowFirestoreError(e, docPath)
        }
    }

    private fun rethrowFirestoreError(
        error: Exception,
        path: String,
    ): Nothing {
        logFirestoreFailure(path, error, diagnosticReporter)
        throw error
    }

    private fun validateTaskForWrite(task: Task) {
        requireValidFirestoreDocumentId(task.id)
        val safeTitle = task.title.trim()
        require(safeTitle.isNotEmpty() && safeTitle.length <= Task.MAX_TITLE_LENGTH) {
            "Task title must be between 1 and ${Task.MAX_TITLE_LENGTH} characters"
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
        const val COLLECTION_USERS = "users"
        const val COLLECTION_JOURNAL_META = "journal_meta"
        const val COLLECTION_TASKS = "tasks"
        const val DOC_META_STATE = "state"
        const val DELETE_USER_DATA_BATCH_SIZE = 450L
        const val DELETE_USER_DATA_STEP_TIMEOUT_MILLIS = 30_000L

        const val FIELD_ACTIVE_MONTH = "activeMonth"
        const val FIELD_STATUS = "status"
    }
}

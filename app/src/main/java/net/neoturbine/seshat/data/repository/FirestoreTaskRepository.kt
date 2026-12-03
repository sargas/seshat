package net.neoturbine.seshat.data.repository

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import net.neoturbine.seshat.R
import net.neoturbine.seshat.data.remote.DEFAULT_MAX_ROLLOVER_BATCH_OPS
import net.neoturbine.seshat.data.remote.FirestoreJournalMetaDto
import net.neoturbine.seshat.data.remote.FirestoreTaskDto
import net.neoturbine.seshat.data.remote.OperationType
import net.neoturbine.seshat.data.remote.RolloverWriteOp
import net.neoturbine.seshat.data.remote.buildFirestoreTaskUpdateMaps
import net.neoturbine.seshat.data.remote.buildRolloverCloseUpdateMap
import net.neoturbine.seshat.data.remote.findFirestoreException
import net.neoturbine.seshat.data.remote.handleFirestoreError
import net.neoturbine.seshat.data.remote.planRolloverBatches
import net.neoturbine.seshat.data.remote.toDomainOrNull
import net.neoturbine.seshat.data.remote.toFirestoreCreateMap
import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.port.ClockProvider
import net.neoturbine.seshat.domain.port.ConnectivityRepository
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

    override fun observeJournalMeta(): Flow<JournalMeta> =
        flow {
            val uid = requireUserId()
            val docRef = metaDocRef(uid)
            emitAll(
                docRef
                    .snapshots()
                    .map { snapshot ->
                        if (snapshot.exists()) {
                            metaDocKnownToExist = true
                        }
                        val dto =
                            snapshot.toObject(
                                FirestoreJournalMetaDto::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                            )
                        val activeMonth =
                            dto
                                ?.activeYearMonth
                                ?.takeIf { it.isNotBlank() }
                                ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
                                ?: clockProvider.currentYearMonth()
                        val lastDailyReflectionDate =
                            dto
                                ?.lastDailyReflectionDate
                                ?.takeIf { it.isNotBlank() }
                                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        JournalMeta(
                            activeYearMonth = activeMonth,
                            lastDailyReflectionDate = lastDailyReflectionDate,
                        )
                    }.distinctUntilChanged()
                    .catch { error ->
                        handleFlowError(error, OperationType.GET, docRef.path, uid)
                        throw error
                    },
            )
        }

    override suspend fun setLastDailyReflectionDate(date: LocalDate?) =
        runFirestoreWrite(
            operationType = OperationType.WRITE,
            initialPath = fallbackMetaPath(),
        ) { setPath ->
            val uid = requireUserId()
            val metaRef = metaDocRef(uid)
            val docPath = metaRef.path
            setPath(docPath)
            val metaExists = checkMetaExists(metaRef)

            if (metaExists) {
                val updateMap =
                    if (date != null) {
                        mapOf(
                            FIELD_LAST_DAILY_REFLECTION_DATE to date.toString(),
                            FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
                        )
                    } else {
                        mapOf(
                            FIELD_LAST_DAILY_REFLECTION_DATE to FieldValue.delete(),
                            FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
                        )
                    }
                commitWrite(metaRef.update(updateMap), OperationType.UPDATE, docPath)
            } else if (date != null) {
                commitWrite(
                    metaRef.set(
                        mapOf(
                            FIELD_ACTIVE_YEAR_MONTH to clockProvider.currentYearMonth().toString(),
                            FIELD_LAST_DAILY_REFLECTION_DATE to date.toString(),
                            FIELD_CREATED_AT to FieldValue.serverTimestamp(),
                            FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
                        ),
                    ),
                    OperationType.CREATE,
                    docPath,
                )
                metaDocKnownToExist = true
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
                        snapshot
                            .toObjects(
                                FirestoreTaskDto::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                            ).mapNotNull { it.toDomainOrNull() }
                            .filter { it.status != TaskStatus.MIGRATED }
                    }.catch { error ->
                        handleFlowError(error, OperationType.LIST, path, uid)
                        throw error
                    },
            )
        }

    override suspend fun getOpenTasksBeforeMonth(beforeMonth: YearMonth): List<Task> {
        val uid = requireUserId()
        val path = "$COLLECTION_USERS/$uid/$COLLECTION_TASKS"
        return runFirestoreRead(OperationType.LIST, path) {
            val query =
                tasksCollection(uid)
                    .whereEqualTo(FIELD_STATUS, TaskStatus.OPEN.name)
                    .whereLessThan(FIELD_ACTIVE_MONTH, beforeMonth.toString())
            val snapshot = getQuerySnapshot(query)
            snapshot
                .toObjects(
                    FirestoreTaskDto::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ).mapNotNull { it.toDomainOrNull() }
                .filter { it.status == TaskStatus.OPEN }
        }
    }

    override suspend fun getTaskById(id: String): Task? {
        require(id.isNotBlank()) { "Task ID must not be blank" }
        val uid = requireUserId()
        val docRef = tasksCollection(uid).document(id)
        return runFirestoreRead(OperationType.GET, docRef.path) {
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
            operationType = OperationType.CREATE,
            initialPath = fallbackTaskPath(task.id),
        ) { setPath ->
            validateTaskForWrite(task)
            val uid = requireUserId()
            val docRef = tasksCollection(uid).document(task.id)
            val docPath = docRef.path
            setPath(docPath)

            val createPayload = task.toFirestoreCreateMap()
            val metaRef = metaDocRef(uid)
            if (!checkMetaExists(metaRef)) {
                val batch = db.batch()
                batch.set(docRef, createPayload)
                batch.set(
                    metaRef,
                    mapOf(
                        FIELD_ACTIVE_YEAR_MONTH to task.activeMonth.toString(),
                        FIELD_CREATED_AT to FieldValue.serverTimestamp(),
                        FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
                    ),
                )
                commitWrite(batch.commit(), OperationType.CREATE, docPath)
                metaDocKnownToExist = true
            } else {
                commitWrite(docRef.set(createPayload), OperationType.CREATE, docPath)
            }
        }

    override suspend fun updateTask(
        existing: Task,
        updated: Task,
    ) = runFirestoreWrite(
        operationType = OperationType.UPDATE,
        initialPath = fallbackTaskPath(updated.id),
    ) { setPath ->
        validateTaskForWrite(updated)
        val uid = requireUserId()
        val docRef = tasksCollection(uid).document(updated.id)
        val docPath = docRef.path
        setPath(docPath)

        val updatePayloads = buildFirestoreTaskUpdateMaps(existing, updated)
        updatePayloads.forEach { updatePayload ->
            commitWrite(docRef.update(updatePayload), OperationType.UPDATE, docPath)
        }
    }

    override suspend fun upsertTask(task: Task) =
        runFirestoreWrite(
            operationType = OperationType.WRITE,
            initialPath = fallbackTaskPath(task.id),
        ) { setPath ->
            validateTaskForWrite(task)

            val uid = requireUserId()
            val docRef = tasksCollection(uid).document(task.id)
            val docPath = docRef.path
            setPath(docPath)

            val existingSnapshot = getDocumentSnapshotOrNull(docRef)
            val existingTask =
                if (existingSnapshot != null && existingSnapshot.exists()) {
                    existingSnapshot
                        .toObject(
                            FirestoreTaskDto::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )?.toDomainOrNull()
                } else {
                    null
                }

            if (existingTask == null) {
                val metaRef = metaDocRef(uid)
                val metaExists = checkMetaExists(metaRef)
                val createPayload = task.toFirestoreCreateMap()
                if (!metaExists) {
                    val batch = db.batch()
                    batch.set(docRef, createPayload)
                    batch.set(
                        metaRef,
                        mapOf(
                            FIELD_ACTIVE_YEAR_MONTH to task.activeMonth.toString(),
                            FIELD_CREATED_AT to FieldValue.serverTimestamp(),
                            FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
                        ),
                    )
                    commitWrite(batch.commit(), OperationType.CREATE, docPath)
                    metaDocKnownToExist = true
                } else {
                    commitWrite(docRef.set(createPayload), OperationType.CREATE, docPath)
                }
            } else {
                val updatePayloads = buildFirestoreTaskUpdateMaps(existingTask, task)
                updatePayloads.forEach { updatePayload ->
                    commitWrite(docRef.update(updatePayload), OperationType.UPDATE, docPath)
                }
            }
        }

    override suspend fun deleteTask(id: String) =
        runFirestoreWrite(
            operationType = OperationType.DELETE,
            initialPath = fallbackTaskPath(id),
        ) { setPath ->
            require(id.isNotBlank()) { "Task ID must not be blank for delete" }
            val uid = requireUserId()
            val docRef = tasksCollection(uid).document(id)
            setPath(docRef.path)
            commitWrite(docRef.delete(), OperationType.DELETE, docRef.path)
        }

    override suspend fun applyRollover(
        targetMonth: YearMonth,
        updatedClosingTasks: List<Task>,
        insertedTargetTasks: List<Task>,
        dailyReflectionDate: LocalDate,
    ) = runFirestoreWrite(
        operationType = OperationType.WRITE,
        initialPath = fallbackMetaPath(),
    ) { setPath ->
        val uid = requireUserId()
        val tasksCol = tasksCollection(uid)
        val metaRef = metaDocRef(uid)
        val path = metaRef.path
        setPath(path)
        val metaExists = checkMetaExists(metaRef)

        val plannedBatches =
            planRolloverBatches(
                updatedClosingTasks = updatedClosingTasks,
                insertedTargetTasks = insertedTargetTasks,
                maxOpsPerBatch = DEFAULT_MAX_ROLLOVER_BATCH_OPS,
            )

        plannedBatches.forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { op ->
                when (op) {
                    is RolloverWriteOp.CloseTask -> {
                        val ref = tasksCol.document(op.task.id)
                        batch.update(ref, buildRolloverCloseUpdateMap(op.task))
                    }

                    is RolloverWriteOp.CreateTargetTask -> {
                        val ref = tasksCol.document(op.task.id)
                        batch.set(ref, op.task.toFirestoreCreateMap())
                    }

                    RolloverWriteOp.AdvanceMeta -> {
                        if (metaExists) {
                            batch.update(
                                metaRef,
                                mapOf(
                                    FIELD_ACTIVE_YEAR_MONTH to targetMonth.toString(),
                                    FIELD_LAST_DAILY_REFLECTION_DATE to dailyReflectionDate.toString(),
                                    FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
                                ),
                            )
                        } else {
                            batch.set(
                                metaRef,
                                mapOf(
                                    FIELD_ACTIVE_YEAR_MONTH to targetMonth.toString(),
                                    FIELD_LAST_DAILY_REFLECTION_DATE to dailyReflectionDate.toString(),
                                    FIELD_CREATED_AT to FieldValue.serverTimestamp(),
                                    FIELD_UPDATED_AT to FieldValue.serverTimestamp(),
                                ),
                            )
                        }
                    }
                }
            }
            commitWrite(batch.commit(), OperationType.WRITE, path)
        }
        metaDocKnownToExist = true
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
                    .map { snapshot ->
                        snapshot
                            .toObjects(
                                FirestoreTaskDto::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                            ).mapNotNull { it.toDomainOrNull() }
                    }.catch { error ->
                        handleFlowError(error, OperationType.LIST, path, uid)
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
                    .map { snapshot ->
                        snapshot
                            .toObjects(
                                FirestoreTaskDto::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                            ).mapNotNull { it.toDomainOrNull() }
                    }.catch { error ->
                        handleFlowError(error, OperationType.LIST, path, uid)
                        throw error
                    },
            )
        }

    private suspend fun <T> runFirestoreRead(
        operationType: OperationType,
        path: String,
        block: suspend () -> T,
    ): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseException) {
            handleFirestoreError(e, operationType, path)
            throw e
        } catch (e: IllegalStateException) {
            handleFirestoreError(e, operationType, path)
            throw e
        }

    private suspend fun runFirestoreWrite(
        operationType: OperationType,
        initialPath: String,
        block: suspend (updatePath: (String) -> Unit) -> Unit,
    ) {
        var docPath = initialPath
        try {
            block { docPath = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseException) {
            rethrowFirestoreError(e, operationType, docPath)
        } catch (e: IllegalArgumentException) {
            rethrowFirestoreError(e, operationType, docPath)
        } catch (e: IllegalStateException) {
            rethrowFirestoreError(e, operationType, docPath)
        }
    }

    private fun rethrowFirestoreError(
        error: Exception,
        operationType: OperationType,
        path: String,
    ): Nothing {
        handleFirestoreError(error, operationType, path)
        throw error
    }

    private fun validateTaskForWrite(task: Task) {
        require(task.id.isNotBlank()) { "Task ID must not be blank" }
        val safeTitle = task.title.trim()
        require(safeTitle.isNotEmpty() && safeTitle.length <= Task.MAX_TITLE_LENGTH) {
            "Task title must be between 1 and ${Task.MAX_TITLE_LENGTH} characters"
        }
    }

    private suspend fun checkMetaExists(metaRef: DocumentReference): Boolean {
        if (metaDocKnownToExist) return true
        val exists =
            try {
                getDocumentSnapshotOrNull(metaRef)?.exists() == true
            } catch (e: CancellationException) {
                throw e
            } catch (_: FirebaseException) {
                false
            }
        if (exists) {
            metaDocKnownToExist = true
        }
        return exists
    }

    private suspend fun getDocumentSnapshotOrNull(docRef: DocumentReference): DocumentSnapshot? {
        if (connectivityRepository.isCurrentlyOffline()) {
            return try {
                docRef.get(Source.CACHE).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                    null
                } else {
                    throw e
                }
            }
        }
        return docRef.get(Source.DEFAULT).await()
    }

    private suspend fun getQuerySnapshot(query: Query) =
        if (connectivityRepository.isCurrentlyOffline()) {
            query.get(Source.CACHE).await()
        } else {
            query.get(Source.DEFAULT).await()
        }

    private suspend fun commitWrite(
        task: com.google.android.gms.tasks.Task<*>,
        operationType: OperationType,
        path: String,
    ) {
        if (connectivityRepository.isCurrentlyOffline()) {
            // Firestore persists the mutation locally immediately and syncs automatically on reconnect.
            task.addOnFailureListener { error ->
                handleFirestoreError(error, operationType, path)
            }
        } else {
            task.await()
        }
    }

    private fun handleFlowError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        uid: String,
    ) {
        val firestoreError = findFirestoreException(error)
        if (firestoreError == null && error is CancellationException) {
            throw error
        }
        val exceptionToLog = firestoreError ?: error
        if (auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }

    private companion object {
        const val COLLECTION_USERS = "users"
        const val COLLECTION_JOURNAL_META = "journal_meta"
        const val COLLECTION_TASKS = "tasks"
        const val DOC_META_STATE = "state"

        const val FIELD_ACTIVE_MONTH = "activeMonth"
        const val FIELD_STATUS = "status"
        const val FIELD_ACTIVE_YEAR_MONTH = "activeYearMonth"
        const val FIELD_LAST_DAILY_REFLECTION_DATE = "lastDailyReflectionDate"
        const val FIELD_CREATED_AT = "createdAt"
        const val FIELD_UPDATED_AT = "updatedAt"
    }
}

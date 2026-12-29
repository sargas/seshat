package net.neoturbine.seshat.data.remote

import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.testutil.testTask
import org.mockito.Mockito
import java.time.YearMonth
import com.google.android.gms.tasks.Task as GmsTask

internal const val TEST_UID = "alice_uid_123"

internal class StubFirestoreUserScope(
    val uid: String = TEST_UID,
) {
    val db: FirebaseFirestore = Mockito.mock(FirebaseFirestore::class.java)
    val usersCollection: CollectionReference = Mockito.mock(CollectionReference::class.java)
    val userDocument: DocumentReference = Mockito.mock(DocumentReference::class.java)
    val tasksCollection: CollectionReference = Mockito.mock(CollectionReference::class.java)
    val metaCollection: CollectionReference = Mockito.mock(CollectionReference::class.java)
    val archivedMonthsCollection: CollectionReference = Mockito.mock(CollectionReference::class.java)
    val metaDocument: DocumentReference = Mockito.mock(DocumentReference::class.java)

    init {
        Mockito.`when`(db.collection("users")).thenReturn(usersCollection)
        Mockito.`when`(usersCollection.document(uid)).thenReturn(userDocument)
        Mockito.`when`(userDocument.collection("tasks")).thenReturn(tasksCollection)
        Mockito.`when`(userDocument.collection("journal_meta")).thenReturn(metaCollection)
        Mockito.`when`(userDocument.collection("archived_months")).thenReturn(archivedMonthsCollection)
        Mockito.`when`(metaCollection.document("state")).thenReturn(metaDocument)
        Mockito.`when`(metaDocument.path).thenReturn("users/$uid/journal_meta/state")
    }

    val scope: FirestoreUserScope = FirestoreUserScope(db, uid)

    fun stubTaskDoc(id: String): DocumentReference =
        Mockito.mock(DocumentReference::class.java).also { doc ->
            Mockito.`when`(tasksCollection.document(id)).thenReturn(doc)
            Mockito.`when`(doc.path).thenReturn("users/$uid/tasks/$id")
        }

    fun stubArchivedMonthDoc(month: YearMonth): DocumentReference =
        Mockito.mock(DocumentReference::class.java).also { doc ->
            Mockito.`when`(archivedMonthsCollection.document(month.toString())).thenReturn(doc)
            Mockito.`when`(doc.path).thenReturn("users/$uid/archived_months/$month")
        }
}

internal fun stubUserScope(uid: String = TEST_UID): StubFirestoreUserScope = StubFirestoreUserScope(uid)

internal fun stubSelfReturningQuery(
    source: Source,
    vararg results: GmsTask<QuerySnapshot>,
): Query {
    val query = Mockito.mock(Query::class.java, Mockito.RETURNS_SELF)
    if (results.isNotEmpty()) {
        var stubbing = Mockito.`when`(query.get(source)).thenReturn(results.first())
        results.drop(1).forEach { next ->
            stubbing = stubbing.thenReturn(next)
        }
    }
    return query
}

internal fun stubQueryPage(vararg docs: DocumentSnapshot): QuerySnapshot =
    Mockito.mock(QuerySnapshot::class.java).also { snap ->
        Mockito.`when`(snap.documents).thenReturn(docs.toList())
        Mockito.`when`(snap.isEmpty).thenReturn(docs.isEmpty())
    }

internal fun stubTaskPage(
    vararg dtos: FirestoreTaskDto,
    docs: List<DocumentSnapshot>? = null,
): QuerySnapshot {
    val resolvedDocs = docs ?: dtos.map { Mockito.mock(DocumentSnapshot::class.java) }
    return Mockito.mock(QuerySnapshot::class.java).also { snap ->
        Mockito
            .`when`(snap.toObjects(FirestoreTaskDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
            .thenReturn(dtos.toList())
        Mockito.`when`(snap.documents).thenReturn(resolvedDocs)
        Mockito.`when`(snap.isEmpty).thenReturn(resolvedDocs.isEmpty())
    }
}

internal fun stubEmptyPage(): QuerySnapshot =
    stubQueryPage().also { snap ->
        Mockito
            .`when`(snap.toObjects(FirestoreTaskDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
            .thenReturn(emptyList())
    }

internal fun stubMetaSnapshot(
    exists: Boolean = true,
    activeYearMonth: String? = null,
    lastDailyReflectionDate: String? = null,
): DocumentSnapshot =
    Mockito.mock(DocumentSnapshot::class.java).also { snap ->
        Mockito.`when`(snap.exists()).thenReturn(exists)
        Mockito.`when`(snap.getString("activeYearMonth")).thenReturn(if (exists) activeYearMonth else null)
        Mockito
            .`when`(snap.getString("lastDailyReflectionDate"))
            .thenReturn(if (exists) lastDailyReflectionDate else null)
    }

internal fun stubArchivedMonthSnapshot(
    monthId: String,
    yearMonthField: String? = monthId,
): DocumentSnapshot =
    Mockito.mock(DocumentSnapshot::class.java).also { snap ->
        Mockito.`when`(snap.exists()).thenReturn(true)
        Mockito.`when`(snap.id).thenReturn(monthId)
        Mockito.`when`(snap.getString("yearMonth")).thenReturn(yearMonthField)
    }

internal fun stubTaskDto(
    task: Task = testTask(),
    id: String = task.id,
    title: String = task.title,
    status: String = task.status.name,
    loggedDate: String = task.loggedDate.toString(),
    activeMonth: String = task.activeMonth.toString(),
    targetDate: String? = task.targetDate?.toString(),
    carryoverCount: Long = task.carryoverCount.toLong(),
    originTaskId: String? = task.originTaskId,
    resolvedAtEpochMillis: Long? = task.resolvedAt?.toEpochMilli(),
    sortOrder: Long = task.sortOrder.toLong(),
    clientCreatedAtEpochMillis: Long = task.createdAt.toEpochMilli(),
    createdAt: Timestamp? = Timestamp(1_700_000_000L, 0),
    updatedAt: Timestamp? = Timestamp(1_700_000_100L, 0),
): FirestoreTaskDto =
    FirestoreTaskDto(
        id = id,
        title = title,
        status = status,
        loggedDate = loggedDate,
        activeMonth = activeMonth,
        targetDate = targetDate,
        carryoverCount = carryoverCount,
        originTaskId = originTaskId,
        resolvedAtEpochMillis = resolvedAtEpochMillis,
        sortOrder = sortOrder,
        clientCreatedAtEpochMillis = clientCreatedAtEpochMillis,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

internal fun stubWriteBatch(commitTask: GmsTask<Void> = Tasks.forResult(null)): WriteBatch =
    Mockito.mock(WriteBatch::class.java, Mockito.RETURNS_SELF).also { batch ->
        Mockito.`when`(batch.commit()).thenReturn(commitTask)
    }

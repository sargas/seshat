package net.neoturbine.seshat.data.remote

import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito

class FirestoreAccountDataOperationsTest {
    @Test
    fun `fetchPaginatedServerDocuments paginates via startAfter from SERVER and times out cleanly`() =
        runBlocking {
            val col = Mockito.mock(CollectionReference::class.java)
            val doc1 = Mockito.mock(DocumentSnapshot::class.java).also { Mockito.`when`(it.id).thenReturn("doc-1") }
            val doc2 = Mockito.mock(DocumentSnapshot::class.java).also { Mockito.`when`(it.id).thenReturn("doc-2") }
            val orderedQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(stubQueryPage(doc1)),
                    Tasks.forResult(stubQueryPage(doc2)),
                    Tasks.forResult(stubEmptyPage()),
                )
            Mockito.`when`(col.orderBy(FieldPath.documentId())).thenReturn(orderedQuery)

            val results =
                fetchPaginatedServerDocuments(
                    collectionRef = col,
                    pageSize = 1L,
                    stepTimeoutMillis = 1_000L,
                ) { page -> page.documents.map { it.id } }

            assertEquals(listOf("doc-1", "doc-2"), results)
            Mockito.verify(col).orderBy(FieldPath.documentId())
            Mockito.verify(orderedQuery).startAfter(doc1)
            Mockito.verify(orderedQuery).startAfter(doc2)
            Mockito.verify(orderedQuery, Mockito.times(3)).limit(1L)
            Mockito.verify(orderedQuery, Mockito.times(3)).get(Source.SERVER)

            val hangingQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    TaskCompletionSource<QuerySnapshot>().task,
                )
            Mockito.`when`(col.orderBy(FieldPath.documentId())).thenReturn(hangingQuery)

            val timeoutError =
                runCatching {
                    fetchPaginatedServerDocuments(
                        collectionRef = col,
                        pageSize = 1L,
                        stepTimeoutMillis = 50L,
                    ) { page -> page.documents.map { it.id } }
                }.exceptionOrNull()

            assertTrue(
                "Expected TimeoutCancellationException, got: $timeoutError",
                timeoutError is TimeoutCancellationException,
            )
        }

    @Test
    fun `deleteCollectionInServerBatches wipes pages skips empty collection and times out cleanly`() =
        runBlocking {
            val db = Mockito.mock(FirebaseFirestore::class.java)
            val col = Mockito.mock(CollectionReference::class.java)
            val ref1 = Mockito.mock(DocumentReference::class.java)
            val ref2 = Mockito.mock(DocumentReference::class.java)
            val doc1 = Mockito.mock(DocumentSnapshot::class.java).also { Mockito.`when`(it.reference).thenReturn(ref1) }
            val doc2 = Mockito.mock(DocumentSnapshot::class.java).also { Mockito.`when`(it.reference).thenReturn(ref2) }
            val batch = stubWriteBatch()
            Mockito.`when`(db.batch()).thenReturn(batch)

            val pageQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(stubQueryPage(doc1, doc2)),
                    Tasks.forResult(stubEmptyPage()),
                )
            Mockito.`when`(col.limit(10L)).thenReturn(pageQuery)

            deleteCollectionInServerBatches(
                db = db,
                collectionRef = col,
                batchSize = 10L,
                stepTimeoutMillis = 1_000L,
            )

            Mockito.verify(pageQuery, Mockito.times(2)).get(Source.SERVER)
            Mockito.verify(db, Mockito.times(1)).batch()
            Mockito.verify(batch).delete(ref1)
            Mockito.verify(batch).delete(ref2)
            Mockito.verify(batch).commit()

            val emptyDb = Mockito.mock(FirebaseFirestore::class.java)
            val emptyCol = Mockito.mock(CollectionReference::class.java)
            val emptyQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(stubEmptyPage()),
                )
            Mockito.`when`(emptyCol.limit(10L)).thenReturn(emptyQuery)

            deleteCollectionInServerBatches(
                db = emptyDb,
                collectionRef = emptyCol,
                batchSize = 10L,
                stepTimeoutMillis = 1_000L,
            )

            Mockito.verify(emptyDb, Mockito.never()).batch()

            val hangingQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    TaskCompletionSource<QuerySnapshot>().task,
                )
            Mockito.`when`(col.limit(10L)).thenReturn(hangingQuery)

            val queryTimeout =
                runCatching {
                    deleteCollectionInServerBatches(
                        db = db,
                        collectionRef = col,
                        batchSize = 10L,
                        stepTimeoutMillis = 50L,
                    )
                }.exceptionOrNull()
            assertTrue(
                "Expected TimeoutCancellationException on hanging query, got: $queryTimeout",
                queryTimeout is TimeoutCancellationException,
            )

            val commitHangingDb = Mockito.mock(FirebaseFirestore::class.java)
            val commitHangingBatch = stubWriteBatch(commitTask = TaskCompletionSource<Void>().task)
            Mockito.`when`(commitHangingDb.batch()).thenReturn(commitHangingBatch)
            val singlePageQuery =
                stubSelfReturningQuery(
                    source = Source.SERVER,
                    Tasks.forResult(stubQueryPage(doc1)),
                )
            Mockito.`when`(col.limit(10L)).thenReturn(singlePageQuery)

            val commitTimeout =
                runCatching {
                    deleteCollectionInServerBatches(
                        db = commitHangingDb,
                        collectionRef = col,
                        batchSize = 10L,
                        stepTimeoutMillis = 50L,
                    )
                }.exceptionOrNull()
            assertTrue(
                "Expected TimeoutCancellationException on hanging commit, got: $commitTimeout",
                commitTimeout is TimeoutCancellationException,
            )
        }
}

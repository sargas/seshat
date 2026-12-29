package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

internal suspend fun <T> fetchPaginatedServerDocuments(
    collectionRef: CollectionReference,
    pageSize: Long,
    stepTimeoutMillis: Long,
    mapPage: (QuerySnapshot) -> List<T>,
): List<T> {
    val ordered = collectionRef.orderBy(FieldPath.documentId())
    val collected = mutableListOf<T>()
    var lastDoc: DocumentSnapshot? = null
    var hasMore = true
    while (hasMore) {
        val pageQuery =
            if (lastDoc == null) {
                ordered.limit(pageSize)
            } else {
                ordered.startAfter(lastDoc).limit(pageSize)
            }
        val page =
            withTimeout(stepTimeoutMillis) {
                pageQuery.get(Source.SERVER).await()
            }
        val docs = page.documents
        if (page.isEmpty) {
            hasMore = false
        } else {
            collected += mapPage(page)
            hasMore = docs.size >= pageSize
            lastDoc = docs.lastOrNull()
        }
    }
    return collected
}

internal suspend fun deleteCollectionInServerBatches(
    db: FirebaseFirestore,
    collectionRef: CollectionReference,
    batchSize: Long,
    stepTimeoutMillis: Long,
) {
    var hasMore = true
    while (hasMore) {
        val page =
            withTimeout(stepTimeoutMillis) {
                collectionRef.limit(batchSize).get(Source.SERVER).await()
            }
        if (page.isEmpty) {
            hasMore = false
        } else {
            val batch = db.batch()
            page.documents.forEach { doc ->
                batch.delete(doc.reference)
            }
            withTimeout(stepTimeoutMillis) {
                batch.commit().await()
            }
        }
    }
}

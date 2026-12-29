package net.neoturbine.seshat.data.remote

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import net.neoturbine.seshat.domain.model.TaskStatus
import java.time.YearMonth

/**
 * Firestore collection, document, and field identifiers mirroring `firestore.rules` 1:1.
 */
internal object FirestoreSchema {
    object Collections {
        const val USERS = "users"
        const val JOURNAL_META = "journal_meta"
        const val TASKS = "tasks"
        const val ARCHIVED_MONTHS = "archived_months"
    }

    object Documents {
        const val META_STATE = "state"
    }

    object MetaFields {
        const val ACTIVE_YEAR_MONTH = "activeYearMonth"
        const val LAST_DAILY_REFLECTION_DATE = "lastDailyReflectionDate"
        const val CREATED_AT = "createdAt"
        const val UPDATED_AT = "updatedAt"
    }

    object TaskFields {
        const val TITLE = "title"
        const val STATUS = "status"
        const val LOGGED_DATE = "loggedDate"
        const val ACTIVE_MONTH = "activeMonth"
        const val TARGET_DATE = "targetDate"
        const val CARRYOVER_COUNT = "carryoverCount"
        const val ORIGIN_TASK_ID = "originTaskId"
        const val RESOLVED_AT_EPOCH_MILLIS = "resolvedAtEpochMillis"
        const val SORT_ORDER = "sortOrder"
        const val CLIENT_CREATED_AT_EPOCH_MILLIS = "clientCreatedAtEpochMillis"
        const val CREATED_AT = "createdAt"
        const val UPDATED_AT = "updatedAt"
    }

    object ArchivedMonthFields {
        const val YEAR_MONTH = "yearMonth"
        const val ARCHIVED_AT = "archivedAt"
    }
}

/**
 * User-scoped Firestore document references, canonical paths, and task queries for a single [uid].
 */
internal class FirestoreUserScope(
    val db: FirebaseFirestore,
    val uid: String,
) {
    val userDoc: DocumentReference by lazy {
        db.collection(FirestoreSchema.Collections.USERS).document(uid)
    }

    val metaDoc: DocumentReference by lazy {
        userDoc
            .collection(FirestoreSchema.Collections.JOURNAL_META)
            .document(FirestoreSchema.Documents.META_STATE)
    }

    val tasksCollection: CollectionReference by lazy {
        userDoc.collection(FirestoreSchema.Collections.TASKS)
    }

    val archivedMonthsCollection: CollectionReference by lazy {
        userDoc.collection(FirestoreSchema.Collections.ARCHIVED_MONTHS)
    }

    val metaPath: String =
        "${FirestoreSchema.Collections.USERS}/$uid/" +
            "${FirestoreSchema.Collections.JOURNAL_META}/${FirestoreSchema.Documents.META_STATE}"

    val tasksPath: String =
        "${FirestoreSchema.Collections.USERS}/$uid/${FirestoreSchema.Collections.TASKS}"

    val archivedMonthsPath: String =
        "${FirestoreSchema.Collections.USERS}/$uid/${FirestoreSchema.Collections.ARCHIVED_MONTHS}"

    fun taskDoc(taskId: String): DocumentReference = tasksCollection.document(taskId)

    fun taskPath(taskId: String): String = "$tasksPath/$taskId"

    fun archivedMonthDoc(yearMonth: YearMonth): DocumentReference =
        archivedMonthsCollection.document(yearMonth.toString())

    fun activeMonthTasksQuery(activeMonth: YearMonth): Query =
        tasksCollection.whereGreaterThanOrEqualTo(
            FirestoreSchema.TaskFields.ACTIVE_MONTH,
            activeMonth.toString(),
        )

    fun priorOpenTasksQuery(beforeMonth: YearMonth): Query =
        tasksCollection
            .whereEqualTo(FirestoreSchema.TaskFields.STATUS, TaskStatus.OPEN.name)
            .whereLessThan(FirestoreSchema.TaskFields.ACTIVE_MONTH, beforeMonth.toString())

    fun monthTasksQuery(yearMonth: YearMonth): Query =
        tasksCollection.whereEqualTo(
            FirestoreSchema.TaskFields.ACTIVE_MONTH,
            yearMonth.toString(),
        )
}

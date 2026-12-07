package net.neoturbine.seshat.app

import android.app.Activity
import android.content.Context
import net.neoturbine.seshat.data.repository.SilentSignInSuppressionStore
import net.neoturbine.seshat.domain.port.TaskRepository

internal interface SeshatAuthActions {
    suspend fun attemptAutoSignIn(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ): Boolean

    suspend fun signInInteractively(
        activity: Activity,
        suppressionStore: SilentSignInSuppressionStore,
        onSuccess: () -> Unit,
        onCancelled: () -> Unit,
        onError: (String) -> Unit,
    )

    suspend fun signOut(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    )

    suspend fun deleteAccount(
        activity: Activity,
        taskRepository: TaskRepository,
        isOffline: () -> Boolean,
        suppressionStore: SilentSignInSuppressionStore,
        onAccountDeleted: () -> Unit,
    ): AccountDeletionOutcome
}

internal object DefaultSeshatAuthActions : SeshatAuthActions {
    override suspend fun attemptAutoSignIn(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ): Boolean =
        GoogleCredentialAuthController.attemptAutoSignIn(
            context = context,
            suppressionStore = suppressionStore,
        )

    override suspend fun signInInteractively(
        activity: Activity,
        suppressionStore: SilentSignInSuppressionStore,
        onSuccess: () -> Unit,
        onCancelled: () -> Unit,
        onError: (String) -> Unit,
    ) {
        GoogleCredentialAuthController.signInInteractively(
            activity = activity,
            suppressionStore = suppressionStore,
            onSuccess = onSuccess,
            onCancelled = onCancelled,
            onError = onError,
        )
    }

    override suspend fun signOut(
        context: Context,
        suppressionStore: SilentSignInSuppressionStore,
    ) {
        GoogleCredentialAuthController.signOut(
            context = context,
            suppressionStore = suppressionStore,
        )
    }

    override suspend fun deleteAccount(
        activity: Activity,
        taskRepository: TaskRepository,
        isOffline: () -> Boolean,
        suppressionStore: SilentSignInSuppressionStore,
        onAccountDeleted: () -> Unit,
    ): AccountDeletionOutcome =
        GoogleCredentialAuthController.deleteAccount(
            activity = activity,
            taskRepository = taskRepository,
            isOffline = isOffline,
            suppressionStore = suppressionStore,
            onAccountDeleted = onAccountDeleted,
        )
}

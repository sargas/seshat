package net.neoturbine.seshat.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ReflectionWidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val provider = applicationContext as? ReflectionWidgetCoordinatorProvider ?: return Result.failure()
        return when (provider.reflectionWidgetCoordinator.refreshNow()) {
            WidgetRefreshOutcome.SUCCESS -> {
                Result.success()
            }

            WidgetRefreshOutcome.RETRY -> {
                if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
        }
    }

    companion object {
        const val MAX_RETRY_ATTEMPTS = 3
    }
}

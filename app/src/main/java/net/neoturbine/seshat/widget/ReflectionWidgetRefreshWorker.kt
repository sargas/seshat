package net.neoturbine.seshat.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ReflectionWidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
    private val coordinator: ReflectionWidgetCoordinator,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        when (coordinator.refreshNow()) {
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

    companion object {
        const val MAX_RETRY_ATTEMPTS = 3
    }
}

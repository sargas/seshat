package net.neoturbine.seshat.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ReflectionWidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
    private val coordinator: ReflectionWidgetCoordinator,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val isPeriodic = inputData.getBoolean(KEY_IS_PERIODIC, false)
        return when (coordinator.refreshNow(enqueueReconnectOnOffline = isPeriodic)) {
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
        const val KEY_IS_PERIODIC = "is_periodic"
        const val MAX_RETRY_ATTEMPTS = 3
    }
}

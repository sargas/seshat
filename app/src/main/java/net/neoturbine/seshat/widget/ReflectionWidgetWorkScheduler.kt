package net.neoturbine.seshat.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Outbound scheduling contract for best-effort background widget refreshes.
 */
interface ReflectionWidgetWorkScheduler {
    fun schedulePeriodicRefresh()

    fun enqueueImmediateRefresh()

    fun cancelImmediateRefresh()

    fun cancelAllWork()
}

class WorkManagerReflectionWidgetScheduler(
    context: Context,
) : ReflectionWidgetWorkScheduler {
    private val appContext = context.applicationContext

    private fun workManager(): WorkManager = WorkManager.getInstance(appContext)

    private fun connectedConstraints(): Constraints =
        Constraints
            .Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    override fun schedulePeriodicRefresh() {
        val request =
            PeriodicWorkRequestBuilder<ReflectionWidgetRefreshWorker>(
                PERIODIC_INTERVAL_HOURS,
                TimeUnit.HOURS,
                FLEX_INTERVAL_HOURS,
                TimeUnit.HOURS,
            ).setInputData(workDataOf(ReflectionWidgetRefreshWorker.KEY_IS_PERIODIC to true))
                .build()
        workManager().enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    override fun enqueueImmediateRefresh() {
        val request =
            OneTimeWorkRequestBuilder<ReflectionWidgetRefreshWorker>()
                .setConstraints(connectedConstraints())
                .build()
        workManager().enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun cancelImmediateRefresh() {
        workManager().cancelUniqueWork(IMMEDIATE_WORK_NAME)
    }

    override fun cancelAllWork() {
        workManager().cancelUniqueWork(IMMEDIATE_WORK_NAME)
        workManager().cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    companion object {
        const val PERIODIC_WORK_NAME = "seshat_reflection_widget_periodic_refresh"
        const val IMMEDIATE_WORK_NAME = "seshat_reflection_widget_immediate_refresh"
        const val PERIODIC_INTERVAL_HOURS = 6L
        const val FLEX_INTERVAL_HOURS = 1L
    }
}

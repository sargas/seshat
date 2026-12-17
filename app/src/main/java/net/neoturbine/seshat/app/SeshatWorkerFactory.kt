package net.neoturbine.seshat.app

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import net.neoturbine.seshat.widget.ReflectionWidgetRefreshWorker

class SeshatWorkerFactory(
    private val container: SeshatContainer,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? =
        when (workerClassName) {
            ReflectionWidgetRefreshWorker::class.java.name -> {
                ReflectionWidgetRefreshWorker(
                    appContext = appContext,
                    params = workerParameters,
                    coordinator = container.reflectionWidgetCoordinator,
                )
            }

            else -> {
                null
            }
        }
}

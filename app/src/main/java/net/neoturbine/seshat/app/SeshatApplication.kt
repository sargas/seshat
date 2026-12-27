package net.neoturbine.seshat.app

import android.app.Application
import androidx.work.Configuration
import net.neoturbine.seshat.widget.ReflectionWidgetCoordinator
import net.neoturbine.seshat.widget.ReflectionWidgetCoordinatorProvider

class SeshatApplication :
    Application(),
    Configuration.Provider,
    ReflectionWidgetCoordinatorProvider {
    lateinit var container: SeshatContainer
        internal set

    override val reflectionWidgetCoordinator: ReflectionWidgetCoordinator
        get() = container.reflectionWidgetCoordinator

    override val workManagerConfiguration: Configuration
        get() =
            Configuration
                .Builder()
                .setWorkerFactory(SeshatWorkerFactory(container))
                .build()

    override fun onCreate() {
        super.onCreate()
        container = SeshatContainer(this)
        container.syncCrashDiagnosticsConsentOnStartup()
    }
}

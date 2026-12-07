package net.neoturbine.seshat.app

import android.app.Application

class SeshatApplication : Application() {
    lateinit var container: SeshatContainer
        internal set

    internal var authActions: SeshatAuthActions = DefaultSeshatAuthActions

    override fun onCreate() {
        super.onCreate()
        container = SeshatContainer(this)
    }
}

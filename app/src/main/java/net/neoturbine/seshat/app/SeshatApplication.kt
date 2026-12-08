package net.neoturbine.seshat.app

import android.app.Application

class SeshatApplication : Application() {
    lateinit var container: SeshatContainer
        internal set

    override fun onCreate() {
        super.onCreate()
        container = SeshatContainer(this)
    }
}

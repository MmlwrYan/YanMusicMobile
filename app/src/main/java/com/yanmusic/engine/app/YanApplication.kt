package com.yanmusic.engine.app

import android.app.Application

class YanApplication : Application() {
    lateinit var manager: PlaybackManager
        private set
    lateinit var auth: AuthManager
        private set

    override fun onCreate() {
        super.onCreate()
        auth = AuthManager(this)
        manager = PlaybackManager(this, auth)
        auth.onSessionChanged = {
            manager.onAccountChanged()
        }
    }
}

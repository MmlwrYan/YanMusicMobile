package com.yanmusic.engine.app

import android.app.Application

class YanApplication : Application() {
    lateinit var manager: PlaybackManager
        private set
    lateinit var auth: AuthManager
        private set
    lateinit var explore: ExploreManager
        private set

    override fun onCreate() {
        super.onCreate()
        auth = AuthManager(this)
        manager = PlaybackManager(this, auth)
        explore = ExploreManager(this, auth)
        auth.onSessionChanged = {
            manager.onAccountChanged()
        }
    }
}

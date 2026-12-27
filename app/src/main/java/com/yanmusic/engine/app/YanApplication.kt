package com.yanmusic.engine.app

import android.app.Application

class YanApplication : Application() {
    lateinit var manager: PlaybackManager
        private set

    override fun onCreate() {
        super.onCreate()
        manager = PlaybackManager(this)
    }
}

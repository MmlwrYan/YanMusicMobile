package com.yanmusic.engine.app

import android.app.Application

class YanApplication : Application() {
    lateinit var manager: PlaybackManager
        private set
    lateinit var auth: AuthManager
        private set
    lateinit var explore: ExploreManager
        private set
    lateinit var fm: PersonalFmController
        private set
    lateinit var favorites: FavoritesManager
        private set
    lateinit var artist: ArtistManager
        private set
    lateinit var cloud: CloudManager
        private set
    lateinit var listenTogether: ListenTogetherManager
        private set
    lateinit var home: HomeManager
        private set
    lateinit var search: SearchManager
        private set
    lateinit var userPlaylists: UserPlaylistManager
        private set

    override fun onCreate() {
        super.onCreate()
        auth = AuthManager(this)
        manager = PlaybackManager(this, auth)
        explore = ExploreManager(this, auth)
        fm = PersonalFmController(auth, manager)
        favorites = FavoritesManager(auth)
        artist = ArtistManager(auth, favorites = favorites)
        cloud = CloudManager(auth)
        listenTogether = ListenTogetherManager(auth, playback = manager)
        home = HomeManager(auth)
        search = SearchManager(auth, SettingsStore(this))
        userPlaylists = UserPlaylistManager(auth)
        auth.onSessionChanged = {
            manager.onAccountChanged()
            listenTogether.onSession(auth.sessionSnapshot()?.userId)
            if (auth.sessionSnapshot() == null) userPlaylists.clear()
        }
    }
}

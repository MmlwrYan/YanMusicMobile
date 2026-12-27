package com.yanmusic.engine.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.yanmusic.engine.demo.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 前台媒体服务：持有通知、锁屏媒体会话、音频焦点与耳机拔出处理。
 * 真正的播放状态仍只由 [PlaybackManager] 持有。
 */
class PlaybackService : Service() {
    private lateinit var manager: PlaybackManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var resumeOnFocusGain = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                resumeOnFocusGain = false
                manager.pauseForSystem()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    manager.resumeForSystem()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (manager.state.value.isPlaying) {
                    resumeOnFocusGain = true
                    manager.pauseForSystem()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                resumeOnFocusGain = false
                manager.pauseForSystem()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        manager = (application as YanApplication).manager
        createNotificationChannel()
        session = MediaSession(this, "YanMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = manager.resumeForSystem()
                override fun onPause() = manager.pauseForSystem()
                override fun onSkipToNext() = manager.next()
                override fun onSkipToPrevious() = manager.previous()
                override fun onSeekTo(pos: Long) = manager.seekToMs(pos)
                override fun onStop() = manager.stopPlayback()
            })
            isActive = true
        }
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        requestAudioFocus()
        registerNoisyReceiver()
        startForeground(NOTIFICATION_ID, buildNotification(manager.state.value))
        scope.launch {
            manager.state.collectLatest { snapshot ->
                updateMediaSession(snapshot)
                val notification = buildNotification(snapshot)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> manager.togglePlayback()
            ACTION_NEXT -> manager.next()
            ACTION_PREVIOUS -> manager.previous()
            ACTION_STOP -> manager.stopPlayback()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        resumeOnFocusGain = false
        if (hasAudioFocus) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            hasAudioFocus = false
        }
        runCatching { unregisterReceiver(noisyReceiver) }
        session.isActive = false
        session.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "播放控制",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "显示正在播放的歌曲并提供播放控制"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun requestAudioFocus() {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = request
        hasAudioFocus = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun registerNoisyReceiver() {
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(noisyReceiver, filter)
        }
    }

    private fun buildNotification(snapshot: PlayerSnapshot): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) createNotificationChannel()
        val track = snapshot.current
        val contentText = when {
            snapshot.isBuffering -> "正在缓冲…"
            snapshot.isPlaying -> "正在播放${snapshot.streamLabel.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}"
            snapshot.isPaused -> "已暂停"
            else -> "等待播放"
        }
        val playOrPause = if (snapshot.isPlaying) {
            Notification.Action.Builder(
                android.R.drawable.ic_media_pause,
                "暂停",
                servicePendingIntent(ACTION_TOGGLE, REQUEST_TOGGLE),
            ).build()
        } else {
            Notification.Action.Builder(
                android.R.drawable.ic_media_play,
                "播放",
                servicePendingIntent(ACTION_TOGGLE, REQUEST_TOGGLE),
            ).build()
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_music)
            .setContentTitle(track?.title ?: "YanMusic")
            .setContentText(contentText)
            .setSubText(track?.artist ?: "酷狗单音源")
            .setContentIntent(contentPendingIntent())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(snapshot.isPlaying || snapshot.isBuffering)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous,
                    "上一首",
                    servicePendingIntent(ACTION_PREVIOUS, REQUEST_PREVIOUS),
                ).build(),
            )
            .addAction(playOrPause)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next,
                    "下一首",
                    servicePendingIntent(ACTION_NEXT, REQUEST_NEXT),
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "停止",
                    servicePendingIntent(ACTION_STOP, REQUEST_STOP),
                ).build(),
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
        return builder.build()
    }

    private fun updateMediaSession(snapshot: PlayerSnapshot) {
        val track = snapshot.current
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track?.title ?: "")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track?.artist ?: "")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track?.album ?: "")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, snapshot.durationMs)
                .build(),
        )
        val state = when {
            snapshot.isBuffering -> PlaybackState.STATE_BUFFERING
            snapshot.isPlaying -> PlaybackState.STATE_PLAYING
            snapshot.isPaused -> PlaybackState.STATE_PAUSED
            else -> PlaybackState.STATE_STOPPED
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO,
                )
                .setState(
                    state,
                    snapshot.positionMs.coerceAtLeast(0L),
                    if (snapshot.isPlaying) 1f else 0f,
                )
                .build(),
        )
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getForegroundService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun contentPendingIntent(): PendingIntent {
        val intent = Intent(this, MusicActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            this,
            REQUEST_CONTENT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_START = "com.yanmusic.engine.app.action.START"
        const val ACTION_TOGGLE = "com.yanmusic.engine.app.action.TOGGLE"
        const val ACTION_NEXT = "com.yanmusic.engine.app.action.NEXT"
        const val ACTION_PREVIOUS = "com.yanmusic.engine.app.action.PREVIOUS"
        const val ACTION_STOP = "com.yanmusic.engine.app.action.STOP"
        private const val CHANNEL_ID = "yanmusic_playback"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_TOGGLE = 11
        private const val REQUEST_NEXT = 12
        private const val REQUEST_PREVIOUS = 13
        private const val REQUEST_STOP = 14
        private const val REQUEST_CONTENT = 15

        fun start(context: Context) {
            val intent = Intent(context, PlaybackService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }
}

package com.yanmusic.engine.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.yanmusic.engine.demo.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 前台媒体服务：持有通知、锁屏媒体会话和播放期间的 CPU 锁。
 *
 * 播放、队列、引擎、音频焦点与耳机拔出处理都在进程级的 [PlaybackManager] 中，
 * 界面、通知和 MediaSession 只发同一套播放意图，不创建第二套播放逻辑。
 * 暂停时保留低优先级媒体通知和会话（保证锁屏/蓝牙可恢复），但释放音频焦点与 CPU 锁；
 * 只有用户停止、清空队列或最终播放失败才销毁服务与通知。
 */
class PlaybackService : Service() {
    private lateinit var manager: PlaybackManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private var wakeLock: PowerManager.WakeLock? = null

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
        startForegroundCompat(buildNotification(manager.state.value))
        scope.launch {
            manager.state.collectLatest { snapshot ->
                updateMediaSession(snapshot)
                val notification = buildNotification(snapshot)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, notification)
                updateWakeLock(snapshot.isPlaying || snapshot.isBuffering)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> manager.userPlay()
            ACTION_PAUSE -> manager.userPause()
            ACTION_TOGGLE -> manager.userTogglePlayback()
            ACTION_NEXT -> manager.userNext()
            ACTION_PREVIOUS -> manager.userPrevious()
            ACTION_STOP -> manager.stopPlayback()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        manager.flushPlaybackState()
        updateWakeLock(false)
        wakeLock = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
        session.isActive = false
        session.release()
        scope.cancel()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        manager.flushPlaybackState()
        super.onTaskRemoved(rootIntent)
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

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * CPU 锁只在真正播放或缓冲时持有。暂停、停止、失败、服务销毁都会释放，
     * 避免息屏后无法继续流媒体，也避免暂停后长期耗电。
     */
    private fun updateWakeLock(active: Boolean) {
        if (active) {
            if (wakeLock == null) {
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                    setReferenceCounted(false)
                }
            }
            val lock = wakeLock
            if (lock != null && !lock.isHeld) lock.acquire()
        } else {
            val lock = wakeLock
            if (lock != null && lock.isHeld) lock.release()
        }
    }

    private fun buildNotification(snapshot: PlayerSnapshot): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) createNotificationChannel()
        val track = snapshot.current
        val contentText = when {
            snapshot.waitingForNetwork -> "等待网络恢复…"
            snapshot.isBuffering -> "正在缓冲…"
            snapshot.isPlaying -> "正在播放${snapshot.streamLabel.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}"
            snapshot.isPaused -> "已暂停"
            else -> "等待播放"
        }
        val active = snapshot.isPlaying || snapshot.isBuffering
        val playOrPause = if (active) {
            Notification.Action.Builder(
                android.R.drawable.ic_media_pause,
                "暂停",
                servicePendingIntent(ACTION_PAUSE, REQUEST_PAUSE),
            ).build()
        } else {
            Notification.Action.Builder(
                android.R.drawable.ic_media_play,
                "播放",
                servicePendingIntent(ACTION_PLAY, REQUEST_PLAY),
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
            // 暂停后仍保留会话，只有“停止”或队列清空才移除通知。
            .setOngoing(snapshot.current != null)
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
        const val ACTION_PLAY = "com.yanmusic.engine.app.action.PLAY"
        const val ACTION_PAUSE = "com.yanmusic.engine.app.action.PAUSE"
        const val ACTION_NEXT = "com.yanmusic.engine.app.action.NEXT"
        const val ACTION_PREVIOUS = "com.yanmusic.engine.app.action.PREVIOUS"
        const val ACTION_STOP = "com.yanmusic.engine.app.action.STOP"
        private const val CHANNEL_ID = "yanmusic_playback"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TAG = "YanMusic:playback"
        private const val REQUEST_PLAY = 16
        private const val REQUEST_PAUSE = 17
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

package com.yanmusic.engine.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.yanmusic.engine.AudioParams
import com.yanmusic.engine.MpvEngine
import com.yanmusic.engine.MpvEventCallback
import com.yanmusic.engine.MpvEventType
import com.yanmusic.engine.demo.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.random.Random

/**
 * 进程内唯一的播放权威。
 *
 * UI 和通知只发意图、收状态；队列、取链、引擎和重试都在这里。播放地址只在一次加载期间有效。
 */
class PlaybackManager(
    context: Context,
    private val auth: AuthManager? = null,
) {
    private val appContext = context.applicationContext
    private val store = LibraryStore(appContext)
    private val journal = JournalStore(appContext)
    val journalEvents: StateFlow<List<JournalPlayEvent>> = journal.events
    private val client = KugouClient()
    private val lyricCache = LyricCache(File(appContext.cacheDir, "lyrics"))
    private val diagnostics = DiagnosticLog()
    val diagnosticEvents: StateFlow<List<DiagnosticEvent>> = diagnostics.events
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val networkMonitor = NetworkMonitor(appContext) { available ->
        mainHandler.post { handleNetworkChanged(available) }
    }

    private val _state = MutableStateFlow(PlayerSnapshot())
    val state: StateFlow<PlayerSnapshot> = _state.asStateFlow()

    private val _library = MutableStateFlow(LibrarySnapshot())
    val library: StateFlow<LibrarySnapshot> = _library.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()

    private val _verificationRequests = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val verificationRequests = _verificationRequests.asSharedFlow()

    private val _darkTheme = MutableStateFlow(false)
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()
    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()
    private val _accentMode = MutableStateFlow(AccentMode.COVER)
    val accentMode: StateFlow<AccentMode> = _accentMode.asStateFlow()
    private val _accentPresetId = MutableStateFlow("default")
    val accentPresetId: StateFlow<String> = _accentPresetId.asStateFlow()
    private val _accentCustomColor = MutableStateFlow(AccentSettings.DEFAULT_COLOR)
    val accentCustomColor: StateFlow<String> = _accentCustomColor.asStateFlow()
    private val _globalAccent = MutableStateFlow(true)
    val globalAccent: StateFlow<Boolean> = _globalAccent.asStateFlow()
    private val _globalFont = MutableStateFlow("system-ui")
    val globalFont: StateFlow<String> = _globalFont.asStateFlow()
    private val _lyricFont = MutableStateFlow(AppFont.FOLLOW)
    val lyricFont: StateFlow<String> = _lyricFont.asStateFlow()
    private val _showLyricTranslation = MutableStateFlow(false)
    val showLyricTranslation: StateFlow<Boolean> = _showLyricTranslation.asStateFlow()
    private val _showLyricRomanization = MutableStateFlow(false)
    val showLyricRomanization: StateFlow<Boolean> = _showLyricRomanization.asStateFlow()
    private val _lyricFontScale = MutableStateFlow(LyricDisplaySettings.DEFAULT_SCALE)
    val lyricFontScale: StateFlow<Float> = _lyricFontScale.asStateFlow()
    private val _lyricFontWeightIndex = MutableStateFlow(LyricDisplaySettings.DEFAULT_WEIGHT_INDEX)
    val lyricFontWeightIndex: StateFlow<Int> = _lyricFontWeightIndex.asStateFlow()
    private val _lyricPageBackgroundBlur = MutableStateFlow(false)
    val lyricPageBackgroundBlur: StateFlow<Boolean> = _lyricPageBackgroundBlur.asStateFlow()
    private val _lyricPageBackgroundRhythm = MutableStateFlow(false)
    val lyricPageBackgroundRhythm: StateFlow<Boolean> = _lyricPageBackgroundRhythm.asStateFlow()
    private val _lyricPlayedColor = MutableStateFlow("")
    val lyricPlayedColor: StateFlow<String> = _lyricPlayedColor.asStateFlow()
    private val _lyricUnplayedColor = MutableStateFlow("")
    val lyricUnplayedColor: StateFlow<String> = _lyricUnplayedColor.asStateFlow()
    private val _lyricFilterEnabled = MutableStateFlow(false)
    val lyricFilterEnabled: StateFlow<Boolean> = _lyricFilterEnabled.asStateFlow()
    private val _lyricFilterPattern = MutableStateFlow("")
    val lyricFilterPattern: StateFlow<String> = _lyricFilterPattern.asStateFlow()
    private val _playlistSortOrder = MutableStateFlow(PlaylistSortOrder.DEFAULT)
    val playlistSortOrder: StateFlow<PlaylistSortOrder> = _playlistSortOrder.asStateFlow()
    private val _showAudioQualityBadge = MutableStateFlow(true)
    val showAudioQualityBadge: StateFlow<Boolean> = _showAudioQualityBadge.asStateFlow()
    private val _showPlaylistCount = MutableStateFlow(true)
    val showPlaylistCount: StateFlow<Boolean> = _showPlaylistCount.asStateFlow()
    private val _reducedMotion = MutableStateFlow(false)
    val reducedMotion: StateFlow<Boolean> = _reducedMotion.asStateFlow()

    private var playJob: kotlinx.coroutines.Job? = null
    private var generation = 0L
    private var loadedCurrent = false
    private var currentStream: StreamLease? = null
    private var retryPending = false
    private var verificationRetriedEventId: String? = null
    private var consecutiveFailures = 0
    private var currentSkipOnFailure = false
    private var pendingStartMs = 0L
    private var tickCount = 0L
    private var loadedAtMs = 0L
    private val engine = PlatformAudioEngine(appContext)
    private var forcedNextIndex: Int? = null
    private val shuffleHistory = ArrayDeque<Int>()
    private var endedGeneration = -1L
    private var prefetchJob: kotlinx.coroutines.Job? = null
    private var prefetchingTrackId: String? = null
    private var prefetchFailureCount = 0
    private var prefetchFailedTrackId: String? = null
    private var prefetchNextAttemptAtMs = 0L
    private var prefetchedTrackId: String? = null
    private var prefetchedQuality: AudioQuality? = null
    private var prefetchedEffect: AudioEffect? = null
    private var prefetchedLease: StreamLease? = null
    private var prefetchedAtMs = 0L
    private var autoPlayOnNextLoad = true
    private var preparedAutoPlay = true
    private var eqUnsupportedNotified = false
    private val eqApplyHandler = Handler(Looper.getMainLooper())
    private val eqApplyRunnable = Runnable {
        if (!engine.isReady) return@Runnable
        val applied = engine.setEqualizer(_state.value.equalizerGains)
        if (!applied && !engine.equalizerSupported && !eqUnsupportedNotified) {
            eqUnsupportedNotified = true
            emit("当前设备不支持系统均衡器，调节已保存但不会改变声音")
        }
    }
    private var queueVersion = 0L
    private var fmActive = false
    private var fmFetching = false
    private var fmSession = 0L
    private var fmLoader: (suspend (Track?) -> List<Track>)? = null
    private var networkAvailable = true
    private var waitingForNetwork = false
    private var offlineSinceMs = 0L
    private var offlinePositionMs = 0L
    private var streamNeedsRefresh = false
    private var retryJob: kotlinx.coroutines.Job? = null
    private var prepareTimeoutJob: kotlinx.coroutines.Job? = null
    private var retryCountForCurrent = 0
    private var lastProgressAtMs = 0L
    private var lastProgressPositionMs = 0L
    private var lyricJob: kotlinx.coroutines.Job? = null
    private var lyricRequestToken = 0L
    private var lyricTrackKey: String? = null
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var ducked = false
    private var resumeOnFocusGain = false
    private var startupNotice: String? = null
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        handleAudioFocusChange(change)
    }
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            emit("音频输出设备已断开，已暂停播放")
            pauseForSystem()
        }
    }

    init {
        val stored = store.load()
        startupNotice = stored.warnings.joinToString("；").takeIf { it.isNotBlank() }
        forcedNextIndex = stored.forcedNextIndex
        val current = stored.queue.getOrNull(stored.currentIndex)
        _state.value = PlayerSnapshot(
            queue = stored.queue,
            currentIndex = stored.currentIndex,
            positionMs = stored.positionMs,
            durationMs = current?.durationMs ?: 0L,
            mode = stored.mode,
            quality = stored.quality,
            playbackRate = stored.playbackRate,
            audioEffect = stored.audioEffect,
            equalizerGains = stored.equalizerGains,
        )
        val storedHistory = stored.history.ifEmpty { stored.recent.map { HistoryEntry(it) } }
        _library.value = LibrarySnapshot(stored.favorites, stored.recent, storedHistory)
        journal.ensureBaseline(storedHistory)
        _themeMode.value = stored.themeMode
        _darkTheme.value = stored.themeMode.resolve(isSystemDarkTheme())
        _reducedMotion.value = MotionSettings.systemReduceMotion(appContext)
        _accentMode.value = stored.accentMode
        _accentPresetId.value = stored.accentPresetId
        _accentCustomColor.value = stored.accentCustomColor
        _globalAccent.value = stored.globalAccent
        _globalFont.value = stored.globalFont
        _lyricFont.value = stored.lyricFont
        _showLyricTranslation.value = stored.showLyricTranslation
        _showLyricRomanization.value = stored.showLyricRomanization
        _lyricFontScale.value = stored.lyricFontScale
        _lyricFontWeightIndex.value = stored.lyricFontWeightIndex
        _lyricPageBackgroundBlur.value = stored.lyricPageBackgroundBlur
        _lyricPageBackgroundRhythm.value = stored.lyricPageBackgroundRhythm
        _lyricPlayedColor.value = stored.lyricPlayedColor
        _lyricUnplayedColor.value = stored.lyricUnplayedColor
        _lyricFilterEnabled.value = stored.lyricFilterEnabled
        _lyricFilterPattern.value = stored.lyricFilterPattern
        _playlistSortOrder.value = stored.playlistSortOrder
        _showAudioQualityBadge.value = stored.showAudioQualityBadge
        _showPlaylistCount.value = stored.showPlaylistCount
        networkAvailable = networkMonitor.isOnline()
        _state.value = _state.value.copy(networkAvailable = networkAvailable)
        diagnostics.record(
            "lifecycle",
            "startup",
            "queue=${stored.queue.size} currentIndex=${stored.currentIndex} online=$networkAvailable paused=true",
        )
        engine.onPrepared = {
            if (currentStream != null && !loadedCurrent) handlePlatformPrepared()
        }
        engine.onCompletion = {
            if (loadedCurrent) {
                onTrackEnded()
            } else if (_state.value.isBuffering) {
                handleFailure(
                    PlaybackFailure(
                        kind = PlaybackErrorKind.URL_EXPIRED,
                        userMessage = "播放器未能打开这个音频地址",
                        diagnosticCode = "URL_EXPIRED completion_before_prepared",
                    ),
                    generation,
                )
            }
        }
        engine.onError = { message, what, extra ->
            val current = _state.value.current
            val failure = if (what != 0 || extra != 0) {
                PlaybackErrorPolicy.fromMediaError(
                    what = what,
                    extra = extra,
                    local = current?.isLocal == true,
                    networkAvailable = networkAvailable,
                )
            } else {
                PlaybackErrorPolicy.engineError(
                    message = message,
                    local = current?.isLocal == true,
                    networkAvailable = networkAvailable,
                )
            }
            handleFailure(failure, generation)
        }
        engine.onBuffering = { buffering ->
            if (loadedCurrent) _state.update { it.copy(isBuffering = buffering) }
        }
        registerNoisyReceiver()
        networkMonitor.start()
        scope.launch {
            store.messages.collect { message ->
                emit(message)
                if (message.contains("存储")) {
                    diagnostics.record("storage", "write_failed", message)
                }
            }
        }
        scope.launch {
            while (isActive) {
                tick()
                tickCount++
                if (tickCount % 20L == 0L && loadedCurrent) {
                    store.savePosition(_state.value.positionMs)
                }
                delay(250L)
            }
        }
        scope.launch { validateLocalTracks() }
    }

    /** UI 每次进入前台只消费一次启动恢复提示。 */
    fun consumeStartupNotice(): String? {
        val notice = startupNotice
        startupNotice = null
        return notice
    }

    /**
     * 用户本机控制监听（一起听回传房间用）。内部同步、自动续播、失败重试与恢复直接调用
     * [togglePlayback]、[pauseForSystem]、[resumeForSystem]、[seekToMs]、[playQueue] 等，
     * 不触发该监听，因此不会形成“远端同步 → 回传房间 → 再同步”的回路。
     */
    var onLocalUserAction: ((LocalPlaybackAction) -> Unit)? = null

    private fun notifyLocalAction(action: LocalPlaybackAction) {
        onLocalUserAction?.invoke(action)
    }

    /** 用户按下播放/暂停（播放页、迷你播放条、通知与耳机媒体键统一走这里）。 */
    fun userTogglePlayback() {
        val snapshot = _state.value
        if (snapshot.current == null) return
        val active = snapshot.waitingForNetwork || snapshot.isPlaying || snapshot.isBuffering
        if (active) userPause() else userPlay()
    }

    fun userPlay() {
        val snapshot = _state.value
        if (snapshot.current == null || snapshot.isPlaying || snapshot.isBuffering) return
        resumeForSystem()
        val after = _state.value
        if (!snapshot.isPlaying && !snapshot.isBuffering && (after.isPlaying || after.isBuffering)) {
            notifyLocalAction(
                LocalPlaybackAction(LocalPlaybackActionKind.PLAY, after.current?.id, after.positionMs),
            )
        }
    }

    fun userPause() {
        val snapshot = _state.value
        if (snapshot.current == null) return
        val active = snapshot.isPlaying || snapshot.isBuffering || snapshot.waitingForNetwork
        pauseForSystem()
        if (active) {
            val after = _state.value
            notifyLocalAction(
                LocalPlaybackAction(LocalPlaybackActionKind.PAUSE, after.current?.id, after.positionMs),
            )
        }
    }

    /** 用户拖动进度条后提交（按比例）。 */
    fun userSeekToFraction(fraction: Float) {
        val snapshot = _state.value
        if (snapshot.current == null) return
        val target = if (snapshot.durationMs > 0L) {
            (snapshot.durationMs * fraction.coerceIn(0f, 1f)).toLong()
        } else {
            snapshot.positionMs
        }
        seekToMs(target)
        val after = _state.value
        notifyLocalAction(
            LocalPlaybackAction(LocalPlaybackActionKind.SEEK, after.current?.id, after.positionMs),
        )
    }

    fun userNext() {
        val before = _state.value
        if (before.current == null) return
        next()
        notifySwitchOrSeek(before)
    }

    fun userPrevious() {
        val before = _state.value
        if (before.current == null) return
        previous()
        notifySwitchOrSeek(before)
    }

    /** 从播放队列点击某首歌曲（保留队列顺序），成功后通知目标曲目切换。 */
    fun userPlayAt(index: Int) {
        val before = _state.value
        if (index !in before.queue.indices) return
        val target = before.queue[index]
        playAt(index)
        val after = _state.value
        if (after.current?.id == target.id) {
            val kind = if (before.current?.id == target.id) {
                LocalPlaybackActionKind.SEEK
            } else {
                LocalPlaybackActionKind.SWITCH
            }
            notifyLocalAction(LocalPlaybackAction(kind, target.id, after.positionMs))
        }
    }

    /** 上一首/下一首若回到同一首（单曲队列、列表仅一首或从头重播）按 seek 处理，否则按切歌。 */
    private fun notifySwitchOrSeek(before: PlayerSnapshot) {
        val after = _state.value
        val current = after.current ?: return
        val kind = if (before.current?.id == current.id) {
            LocalPlaybackActionKind.SEEK
        } else {
            LocalPlaybackActionKind.SWITCH
        }
        notifyLocalAction(LocalPlaybackAction(kind, current.id, after.positionMs))
    }

    /** 退到后台、切歌、暂停或服务移除时补一次完整状态，避免只依赖 5 秒节流。 */
    fun flushPlaybackState() {
        store.savePlayer(_state.value, forcedNextIndex)
    }

    /** `startPositionMs` 仅用于一起听等需要从远端进度起播的场景，普通调用保持从 0 开始。 */
    fun playQueue(tracks: List<Track>, startIndex: Int = 0, startPositionMs: Long = 0L) {
        if (tracks.isEmpty()) return
        fmSession++
        fmActive = false
        fmFetching = false
        fmLoader = null
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        val track = tracks[index]
        forcedNextIndex = null
        shuffleHistory.clear()
        queueVersion++
        invalidatePrefetch()
        cancelLyricRequest()
        cancelRetryJobs()
        waitingForNetwork = false
        streamNeedsRefresh = false
        retryCountForCurrent = 0
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = index,
                durationMs = track.durationMs,
                positionMs = startPositionMs.coerceAtLeast(0L),
                lyrics = emptyList(),
                lyricIndex = -1,
                lyricState = LyricLoadState.IDLE,
                streamLabel = "",
                audioParamsLabel = "",
                resolvedQuality = null,
                resolvedEffect = AudioEffect.NONE,
                qualityOverride = null,
                availableQualities = emptyList(),
                lastError = null,
                errorKind = null,
                errorHint = null,
                retryCount = 0,
                waitingForNetwork = false,
                networkAvailable = networkAvailable,
            )
        }
        persist()
        loadCurrent(
            startPositionMs.coerceAtLeast(0L),
            skipOnFailure = false,
            resetRetryBudget = true,
            resetFailureBudget = true,
        )
    }

    /**
     * 开始私人 FM 会话：以当前推荐作为队列，队列末尾自动/手动下一首时调用 loader 续接。
     * 普通 playQueue 会立即结束 FM 会话，其他播放行为保持原样。
     */
    fun startFm(
        tracks: List<Track>,
        loader: (suspend (Track?) -> List<Track>)? = null,
    ) {
        if (tracks.isEmpty()) return
        playQueue(tracks, 0)
        fmSession++
        fmActive = true
        fmFetching = false
        fmLoader = loader
    }

    fun isFmActive(): Boolean = fmActive

    /**
     * 从队列面板跳到指定曲目，保留队列顺序、随机历史与仍然有效的最多一个“下一首播放”标记。
     * 不再走 playQueue，否则点击队列会把面板里看到的整条队列重建并清掉用户排好的下一首。
     */
    fun playAt(index: Int) {
        val snapshot = _state.value
        if (index !in snapshot.queue.indices) return
        if (index != snapshot.currentIndex && snapshot.mode == PlayMode.SHUFFLE) {
            recordShuffleCurrent()
        }
        if (forcedNextIndex != null && forcedNextIndex != index + 1) {
            forcedNextIndex = null
        }
        switchTo(index, skipOnFailure = false, resetFailureBudget = true)
    }

    fun togglePlayback() {
        val snapshot = _state.value
        if (snapshot.current == null) return
        if (snapshot.waitingForNetwork) {
            pauseForSystem()
        } else if (snapshot.isPlaying || snapshot.isBuffering) {
            pauseForSystem()
        } else {
            resumeForSystem()
        }
    }

    fun pauseForSystem() {
        resumeOnFocusGain = false
        val snapshot = _state.value
        if (snapshot.current == null) {
            abandonAudioFocus()
            return
        }
        if (snapshot.waitingForNetwork) {
            waitingForNetwork = false
            pendingStartMs = snapshot.positionMs
            _state.update {
                it.copy(
                    isPlaying = false,
                    isPaused = true,
                    isBuffering = false,
                    waitingForNetwork = false,
                    lastError = "已取消等待网络",
                    errorKind = null,
                    errorHint = "点击播放会重新取链",
                )
            }
            store.savePosition(snapshot.positionMs)
        } else if (snapshot.isBuffering && !loadedCurrent) {
            cancelLoadingAsPaused()
        } else if (loadedCurrent && (snapshot.isPlaying || snapshot.isBuffering)) {
            pauseEngineInternal(releaseFocus = false)
        } else if (!snapshot.isPaused && snapshot.isPlaying) {
            _state.update { it.copy(isPlaying = false, isPaused = true) }
        }
        resetDucking()
        abandonAudioFocus()
    }

    fun resumeForSystem() {
        val snapshot = _state.value
        if (snapshot.current == null || snapshot.isBuffering || snapshot.isPlaying) return
        if (snapshot.current?.isLocal != true && !networkAvailable) {
            emit("当前没有网络，请恢复网络后再播放")
            return
        }
        if (!acquireAudioFocus()) {
            emit(
                if (focusRequest != null && resumeOnFocusGain) {
                    "音频暂时被其他应用占用，恢复后会自动继续"
                } else {
                    AUDIO_FOCUS_UNAVAILABLE
                },
            )
            return
        }
        resumeOnFocusGain = false
        resetDucking()
        if (waitingForNetwork) {
            if (!networkAvailable) return
            waitingForNetwork = false
        }
        if (loadedCurrent && snapshot.isPaused && !streamNeedsRefresh) {
            engine.play()
            lastProgressAtMs = SystemClock.elapsedRealtime()
            lastProgressPositionMs = snapshot.positionMs
            _state.update { it.copy(isPaused = false, isPlaying = true) }
        } else if (!loadedCurrent) {
            loadCurrent(
                resumePosition(snapshot),
                skipOnFailure = false,
                resetRetryBudget = true,
                resetFailureBudget = true,
                forceFreshLease = streamNeedsRefresh,
            )
        } else if (streamNeedsRefresh) {
            loadCurrent(
                resumePosition(snapshot),
                skipOnFailure = false,
                resetRetryBudget = true,
                resetFailureBudget = true,
                forceFreshLease = true,
            )
        } else {
            abandonAudioFocus()
        }
    }

    fun next() = advance(forward = true, auto = false)

    fun previous() {
        val snapshot = _state.value
        if (snapshot.queue.isEmpty()) return
        if (snapshot.positionMs > 3000L && loadedCurrent) {
            seekToMs(0L)
            return
        }
        if (snapshot.mode == PlayMode.SHUFFLE) {
            var target: Int? = null
            while (shuffleHistory.isNotEmpty()) {
                val candidate = shuffleHistory.removeLast()
                if (candidate in snapshot.queue.indices && candidate != snapshot.currentIndex) {
                    target = candidate
                    break
                }
            }
            val resolved = target ?: if (snapshot.queue.size == 1) {
                0
            } else {
                randomIndexExcluding(snapshot.queue.size, snapshot.currentIndex)
            }
            switchTo(resolved, skipOnFailure = false, resetFailureBudget = true)
        } else {
            advance(forward = false, auto = false)
        }
    }

    fun seekToMs(ms: Long) {
        val snapshot = _state.value
        if (snapshot.current == null) return
        val upper = if (snapshot.durationMs > 0L) snapshot.durationMs else ms.coerceAtLeast(0L)
        val target = ms.coerceIn(0L, upper)
        if (loadedCurrent) {
            engine.seekTo(target)
        }
        lastProgressAtMs = SystemClock.elapsedRealtime()
        lastProgressPositionMs = target
        _state.update {
            it.copy(
                positionMs = target,
                lyricIndex = KugouClient.activeLyricIndex(it.lyrics, target),
            )
        }
        store.savePosition(target)
        val after = _state.value
        if (after.lyricState == LyricLoadState.LOADING || after.lyricState == LyricLoadState.IDLE) {
            after.current?.let { startLyricLoad(it, forceRefresh = false) }
        }
    }

    fun seekToFraction(fraction: Float) {
        val snapshot = _state.value
        if (snapshot.durationMs > 0L) {
            seekToMs((snapshot.durationMs * fraction.coerceIn(0f, 1f)).toLong())
        }
    }

    fun cycleMode() {
        val previousMode = _state.value.mode
        val mode = _state.value.mode.next()
        _state.update { it.copy(mode = mode) }
        if (previousMode != mode) {
            if (previousMode == PlayMode.SHUFFLE || mode == PlayMode.SHUFFLE) shuffleHistory.clear()
            queueVersion++
            invalidatePrefetch()
        }
        persist()
        emit("播放模式：${mode.label}")
    }

    /**
     * 只对当前曲生效的音质覆盖：立即重新解析当前曲（保留播放位置与暂停状态），
     * 同时写入全局音质偏好，避免下一首回到旧档位。
     */
    fun setAudioQuality(quality: AudioQuality) {
        val snapshot = _state.value
        val track = snapshot.current ?: return
        if (track.isLocal || track.id.startsWith("cloud:")) return
        val effective = snapshot.resolvedQuality ?: snapshot.qualityOverride ?: snapshot.quality
        if (snapshot.qualityOverride == null && effective == quality) return
        if (snapshot.qualityOverride == quality) return
        val preferenceChanged = snapshot.quality != quality
        _state.update {
            it.copy(
                qualityOverride = quality,
                quality = if (preferenceChanged) quality else it.quality,
            )
        }
        if (preferenceChanged) store.saveQuality(quality)
        queueVersion++
        invalidatePrefetch()
        if (!networkAvailable) {
            emit("当前没有网络，恢复后再切换音质")
            return
        }
        reloadCurrentForAudioChange()
    }

    /** 选择音效（酷狗魔法音效）；实际是否生效以解析结果 [PlayerSnapshot.resolvedEffect] 为准。 */
    fun setAudioEffect(effect: AudioEffect) {
        val snapshot = _state.value
        if (snapshot.audioEffect == effect) return
        _state.update { it.copy(audioEffect = effect) }
        store.saveAudioEffect(effect)
        val track = snapshot.current ?: return
        if (track.isLocal || track.id.startsWith("cloud:")) {
            if (effect != AudioEffect.NONE) emit("当前歌曲不支持音效")
            return
        }
        queueVersion++
        invalidatePrefetch()
        if (!networkAvailable) {
            emit("当前没有网络，恢复后再切换音效")
            return
        }
        reloadCurrentForAudioChange()
    }

    fun setPlaybackRate(rate: Float) {
        val normalized = PlaybackRateSettings.normalize(rate)
        if (normalized == _state.value.playbackRate) return
        if (!engine.setSpeed(normalized)) {
            emit("当前设备不支持 ${PlaybackRateSettings.display(normalized)} 倍速")
            return
        }
        _state.update { it.copy(playbackRate = normalized) }
        store.savePlaybackRate(normalized)
    }

    fun resetPlaybackRate() = setPlaybackRate(PlaybackRateSettings.DEFAULT)

    /** 拖动均衡器滑杆时立即更新界面状态，系统音效参数按 60ms 合并下发。 */
    fun setEqualizer(gains: List<Float>) {
        val normalized = EqualizerSettings.normalizeGains(gains)
        if (normalized == _state.value.equalizerGains) return
        _state.update { it.copy(equalizerGains = normalized) }
        store.saveEqualizerGains(normalized)
        eqApplyHandler.removeCallbacks(eqApplyRunnable)
        eqApplyHandler.postDelayed(eqApplyRunnable, EQ_APPLY_DEBOUNCE_MS)
    }

    fun resetEqualizer() = setEqualizer(EqualizerSettings.FLAT)

    /**
     * 切换音质/音效后重新解析当前曲：保持播放位置；原本暂停时加载完成后仍保持暂停。
     * 与桌面端 `refreshCurrentTrack` 的 wasPlaying 语义一致。
     */
    private fun reloadCurrentForAudioChange() {
        val snapshot = _state.value
        if (snapshot.current == null) return
        cancelRetryJobs()
        waitingForNetwork = false
        streamNeedsRefresh = true
        autoPlayOnNextLoad = snapshot.isPlaying || snapshot.isBuffering
        loadCurrent(
            startAtMs = snapshot.positionMs.coerceAtLeast(0L),
            skipOnFailure = false,
            resetRetryBudget = true,
            resetFailureBudget = true,
            forceFreshLease = true,
        )
    }

    fun playNext(track: Track) {
        val snapshot = _state.value
        if (snapshot.current == null || snapshot.queue.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        val queue = snapshot.queue.toMutableList()
        val insertAt = (snapshot.currentIndex + 1).coerceIn(0, queue.size)
        queue.add(insertAt, track)
        forcedNextIndex?.let { old ->
            if (old >= insertAt) forcedNextIndex = old + 1
        }
        forcedNextIndex = insertAt
        remapHistoryForInsert(insertAt)
        _state.update { it.copy(queue = queue) }
        queueVersion++
        invalidatePrefetch()
        persist()
        emit("下一首播放：${track.title}")
    }

    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val snapshot = _state.value
        if (snapshot.current == null || snapshot.queue.isEmpty()) {
            playQueue(tracks, 0)
            return
        }
        val queue = snapshot.queue + tracks
        _state.update { it.copy(queue = queue) }
        queueVersion++
        invalidatePrefetch()
        persist()
        emit("已加入播放队列：${tracks.size} 首")
    }

    fun toggleFavorite(track: Track? = _state.value.current) {
        track ?: return
        val favorites = _library.value.favorites.toMutableList()
        val existing = favorites.indexOfFirst { it.id == track.id }
        if (existing >= 0) {
            favorites.removeAt(existing)
            emit("已取消收藏")
        } else {
            favorites.add(0, track)
            emit("已收藏")
        }
        _library.value = _library.value.copy(favorites = favorites)
        store.saveLibrary(_library.value.favorites, _library.value.recent)
        store.saveHistory(_library.value.history)
    }

    fun isFavorite(trackId: String): Boolean = _library.value.favorites.any { it.id == trackId }

    /** 系统主题变化（配置重建/onResume）时重新解析只有 SYSTEM 模式会受影响。 */
    fun refreshSystemTheme() {
        if (_themeMode.value == ThemeMode.SYSTEM) {
            _darkTheme.value = isSystemDarkTheme()
        }
        _reducedMotion.value = MotionSettings.systemReduceMotion(appContext)
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        _darkTheme.value = mode.resolve(isSystemDarkTheme())
        store.saveThemeMode(mode)
    }

    fun cycleThemeMode() {
        setThemeMode(_themeMode.value.next())
    }

    /** 保留给旧调用点：把当前解析后的主题切到相反显式模式。 */
    fun toggleTheme() {
        setThemeMode(if (_darkTheme.value) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    fun setAccentMode(mode: AccentMode) {
        _accentMode.value = mode
        persistAccent()
    }

    fun selectAccentPreset(presetId: String) {
        _accentPresetId.value = AccentSettings.preset(presetId).id
        _accentMode.value = AccentMode.PRESET
        persistAccent()
    }

    /** 校验并应用自定义颜色；非法输入返回 false，不修改当前设置。 */
    fun setAccentCustomColor(hex: String): Boolean {
        val normalized = AccentSettings.normalizeHex(hex) ?: return false
        _accentCustomColor.value = normalized
        _accentMode.value = AccentMode.CUSTOM
        persistAccent()
        return true
    }

    fun setGlobalAccent(enabled: Boolean) {
        _globalAccent.value = enabled
        persistAccent()
    }

    private fun persistAccent() {
        store.saveAccent(
            mode = _accentMode.value,
            presetId = _accentPresetId.value,
            customColor = _accentCustomColor.value,
            globalAccent = _globalAccent.value,
        )
    }

    fun setGlobalFont(key: String) {
        val normalized = AppFont.normalizeGlobal(key)
        if (_globalFont.value == normalized) return
        _globalFont.value = normalized
        persistFonts()
    }

    fun setLyricFont(key: String) {
        val normalized = AppFont.normalizeLyric(key)
        if (_lyricFont.value == normalized) return
        _lyricFont.value = normalized
        persistFonts()
    }

    private fun persistFonts() {
        store.saveFonts(_globalFont.value, _lyricFont.value)
    }

    fun setShowLyricTranslation(enabled: Boolean) {
        if (_showLyricTranslation.value == enabled) return
        _showLyricTranslation.value = enabled
        persistLyricDisplay()
    }

    fun setLyricFontScale(scale: Float) {
        val normalized = LyricDisplaySettings.normalizeScale(scale)
        if (_lyricFontScale.value == normalized) return
        _lyricFontScale.value = normalized
        persistLyricDisplay()
    }

    fun setShowLyricRomanization(enabled: Boolean) {
        if (_showLyricRomanization.value == enabled) return
        _showLyricRomanization.value = enabled
        store.saveLyricRomanization(enabled)
    }

    fun setLyricFontWeightIndex(index: Int) {
        val normalized = LyricDisplaySettings.normalizeWeightIndex(index)
        if (_lyricFontWeightIndex.value == normalized) return
        _lyricFontWeightIndex.value = normalized
        persistLyricDisplay()
    }

    fun setLyricPageBackgroundBlur(enabled: Boolean) {
        if (_lyricPageBackgroundBlur.value == enabled) return
        _lyricPageBackgroundBlur.value = enabled
        persistLyricDisplay()
    }

    fun setLyricPageBackgroundRhythm(enabled: Boolean) {
        if (_lyricPageBackgroundRhythm.value == enabled) return
        _lyricPageBackgroundRhythm.value = enabled
        store.saveLyricBackgroundRhythm(enabled)
    }

    fun setPlaylistSortOrder(order: PlaylistSortOrder) {
        if (_playlistSortOrder.value == order) return
        _playlistSortOrder.value = order
        store.savePlaylistSortOrder(order)
    }

    fun setShowAudioQualityBadge(enabled: Boolean) {
        if (_showAudioQualityBadge.value == enabled) return
        _showAudioQualityBadge.value = enabled
        store.saveInterfaceDisplay(_showAudioQualityBadge.value, _showPlaylistCount.value)
    }

    fun setShowPlaylistCount(enabled: Boolean) {
        if (_showPlaylistCount.value == enabled) return
        _showPlaylistCount.value = enabled
        store.saveInterfaceDisplay(_showAudioQualityBadge.value, _showPlaylistCount.value)
    }

    private fun persistLyricDisplay() {
        store.saveLyricDisplay(
            showTranslation = _showLyricTranslation.value,
            fontScale = _lyricFontScale.value,
            fontWeightIndex = _lyricFontWeightIndex.value,
            backgroundBlur = _lyricPageBackgroundBlur.value,
        )
    }

    fun setLyricPlayedColor(value: String) {
        val normalized = LyricDisplaySettings.normalizeColor(value)
        if (_lyricPlayedColor.value == normalized) return
        _lyricPlayedColor.value = normalized
        persistLyricColors()
    }

    fun setLyricUnplayedColor(value: String) {
        val normalized = LyricDisplaySettings.normalizeColor(value)
        if (_lyricUnplayedColor.value == normalized) return
        _lyricUnplayedColor.value = normalized
        persistLyricColors()
    }

    private fun persistLyricColors() {
        store.saveLyricColors(_lyricPlayedColor.value, _lyricUnplayedColor.value)
    }

    fun setLyricFilterEnabled(enabled: Boolean) {
        if (_lyricFilterEnabled.value == enabled) return
        _lyricFilterEnabled.value = enabled
        persistLyricFilter()
    }

    fun setLyricFilterPattern(pattern: String) {
        val sanitized = LyricFilter.sanitizePattern(pattern)
        if (_lyricFilterPattern.value == sanitized) return
        _lyricFilterPattern.value = sanitized
        persistLyricFilter()
    }

    private fun persistLyricFilter() {
        store.saveLyricFilter(_lyricFilterEnabled.value, _lyricFilterPattern.value)
    }

    private fun isSystemDarkTheme(): Boolean =
        (appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    fun removeFromQueue(index: Int) {
        val snapshot = _state.value
        if (index !in snapshot.queue.indices) return
        queueVersion++
        invalidatePrefetch()
        val queue = snapshot.queue.toMutableList()
        val removedCurrent = index == snapshot.currentIndex
        queue.removeAt(index)
        if (queue.isEmpty()) {
            forcedNextIndex = null
            shuffleHistory.clear()
            cancelLyricRequest()
            cancelRetryJobs()
            waitingForNetwork = false
            streamNeedsRefresh = false
            _state.update {
                it.copy(
                    queue = emptyList(),
                    currentIndex = -1,
                    positionMs = 0L,
                    durationMs = 0L,
                    lyrics = emptyList(),
                    lyricIndex = -1,
                    lyricState = LyricLoadState.IDLE,
                    isPlaying = false,
                    isPaused = false,
                    isBuffering = false,
                    streamLabel = "",
                    audioParamsLabel = "",
                    audioEffect = AudioEffect.NONE,
                    resolvedEffect = AudioEffect.NONE,
                    resolvedQuality = null,
                    qualityOverride = null,
                    availableQualities = emptyList(),
                    lastError = null,
                    errorKind = null,
                    errorHint = null,
                    retryCount = 0,
                    waitingForNetwork = false,
                )
            }
            persist()
            store.saveAudioEffect(AudioEffect.NONE)
            stopPlayback()
            return
        }
        forcedNextIndex = when (val forced = forcedNextIndex) {
            null -> null
            index -> null
            else -> if (forced > index) forced - 1 else forced
        }
        val remappedHistory = ArrayDeque<Int>()
        for (entry in shuffleHistory) {
            if (entry == index) continue
            val next = if (entry > index) entry - 1 else entry
            if (next in queue.indices) remappedHistory.addLast(next)
        }
        shuffleHistory.clear()
        shuffleHistory.addAll(remappedHistory)
        var newIndex = snapshot.currentIndex
        if (removedCurrent) {
            newIndex = index.coerceAtMost(queue.lastIndex)
            cancelLyricRequest()
            cancelRetryJobs()
            waitingForNetwork = false
            streamNeedsRefresh = false
        } else if (index < snapshot.currentIndex) {
            newIndex--
        }
        _state.update { current ->
            val updated = current.copy(queue = queue, currentIndex = newIndex)
            if (removedCurrent) {
                updated.copy(
                    durationMs = queue[newIndex].durationMs,
                    positionMs = 0L,
                    lyrics = emptyList(),
                    lyricIndex = -1,
                    lyricState = LyricLoadState.IDLE,
                    lastError = null,
                    errorKind = null,
                    errorHint = null,
                    retryCount = 0,
                    waitingForNetwork = false,
                )
            } else {
                updated
            }
        }
        persist()
        if (removedCurrent) {
            loadCurrent(0L, skipOnFailure = false, resetRetryBudget = true, resetFailureBudget = true)
        }
    }

    fun clearQueue() {
        forcedNextIndex = null
        shuffleHistory.clear()
        queueVersion++
        invalidatePrefetch()
        cancelLyricRequest()
        cancelRetryJobs()
        waitingForNetwork = false
        streamNeedsRefresh = false
        _state.update {
            it.copy(
                queue = emptyList(),
                currentIndex = -1,
                positionMs = 0L,
                durationMs = 0L,
                lyrics = emptyList(),
                lyricIndex = -1,
                lyricState = LyricLoadState.IDLE,
                isPlaying = false,
                isPaused = false,
                isBuffering = false,
                streamLabel = "",
                audioParamsLabel = "",
                audioEffect = AudioEffect.NONE,
                resolvedEffect = AudioEffect.NONE,
                resolvedQuality = null,
                qualityOverride = null,
                availableQualities = emptyList(),
                lastError = null,
                errorKind = null,
                errorHint = null,
                retryCount = 0,
                waitingForNetwork = false,
            )
        }
        persist()
        store.saveAudioEffect(AudioEffect.NONE)
        stopPlayback()
    }

    fun stopPlayback() {
        fmSession++
        fmActive = false
        fmFetching = false
        fmLoader = null
        abandonAudioFocus()
        playJob?.cancel()
        cancelRetryJobs()
        invalidatePrefetch()
        generation++
        loadedCurrent = false
        currentStream = null
        retryPending = false
        pendingStartMs = 0L
        waitingForNetwork = false
        streamNeedsRefresh = false
        retryCountForCurrent = 0
        engine.stop()
        engine.release()
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = false,
                isBuffering = false,
                waitingForNetwork = false,
                lastError = null,
                errorKind = null,
                errorHint = null,
                retryCount = 0,
            )
        }
        store.savePosition(_state.value.positionMs)
        PlaybackService.stop(appContext)
    }

    /**
     * 登录、退出或切换账号后调用：保留收藏/队列/当前曲目，但丢弃旧会话下取得的流与
     * 预解析结果，重新播放时必须按新会话重新判断权益。
     */
    fun onAccountChanged() {
        invalidatePrefetch()
        if (_state.value.current != null) {
            stopPlayback()
        }
    }

    private fun advance(forward: Boolean, auto: Boolean) {
        val snapshot = _state.value
        if (snapshot.queue.isEmpty()) return
        if (fmActive && forward) {
            if (snapshot.currentIndex >= snapshot.queue.lastIndex) {
                fetchMoreFm(auto)
            } else {
                switchTo(snapshot.currentIndex + 1, skipOnFailure = auto, resetFailureBudget = !auto)
            }
            return
        }
        if (auto && snapshot.mode == PlayMode.SINGLE_LOOP) {
            loadCurrent(0L, skipOnFailure = true, resetRetryBudget = true, resetFailureBudget = false)
            return
        }
        if (forward) {
            val forced = forcedNextIndex?.takeIf {
                it in snapshot.queue.indices && it == snapshot.currentIndex + 1
            }
            if (forced != null) {
                if (snapshot.mode == PlayMode.SHUFFLE) recordShuffleCurrent()
                forcedNextIndex = null
                switchTo(forced, skipOnFailure = auto, resetFailureBudget = !auto)
                return
            }
            if (snapshot.mode == PlayMode.SHUFFLE) recordShuffleCurrent()
            val index = if (snapshot.mode == PlayMode.SHUFFLE) {
                if (snapshot.queue.size == 1) 0 else randomIndexExcluding(snapshot.queue.size, snapshot.currentIndex)
            } else {
                (snapshot.currentIndex + 1) % snapshot.queue.size
            }
            switchTo(index, skipOnFailure = auto, resetFailureBudget = !auto)
        } else {
            val index = (snapshot.currentIndex - 1 + snapshot.queue.size) % snapshot.queue.size
            switchTo(index, skipOnFailure = false, resetFailureBudget = true)
        }
    }

    private fun advanceAfterFailure() {
        val snapshot = _state.value
        if (fmActive) {
            val next = snapshot.currentIndex + 1
            if (next in snapshot.queue.indices) {
                switchTo(next, skipOnFailure = true, resetFailureBudget = false)
            } else {
                fetchMoreFm(auto = true)
            }
            return
        }
        if (snapshot.queue.size <= 1 || snapshot.mode == PlayMode.SINGLE_LOOP) {
            stopAfterFailure()
            return
        }
        val forced = forcedNextIndex?.takeIf {
            it in snapshot.queue.indices && it == snapshot.currentIndex + 1
        }
        val index = if (forced != null) {
            forcedNextIndex = null
            forced
        } else if (snapshot.mode == PlayMode.SHUFFLE) {
            randomIndexExcluding(snapshot.queue.size, snapshot.currentIndex)
        } else {
            val next = snapshot.currentIndex + 1
            if (next !in snapshot.queue.indices) {
                // 自动续播在队列末尾可以绕回列表开头；失败跳过不能绕回，否则持续失败会无限循环。
                stopAfterFailure()
                return
            }
            next
        }
        switchTo(index, skipOnFailure = true, resetFailureBudget = false)
    }

    /** 只在 FM 会话处于队列末尾时调用；返回的新曲目去重追加后继续播放。 */
    private fun fetchMoreFm(auto: Boolean) {
        if (fmFetching) return
        val loader = fmLoader
        if (loader == null) {
            if (auto) settleFmEnd()
            emit("私人 FM 暂时没有更多推荐")
            return
        }
        val session = fmSession
        val anchor = _state.value.current
        val anchorIndex = _state.value.currentIndex
        fmFetching = true
        scope.launch {
            try {
                val more = loader(anchor)
                if (session != fmSession || !fmActive) return@launch
                val snapshot = _state.value
                val fresh = PersonalFmQueue.fresh(more, snapshot.queue)
                if (fresh.isEmpty()) {
                    if (auto) settleFmEnd()
                    emit("私人 FM 暂时没有更多推荐")
                    return@launch
                }
                val appendIndex = snapshot.queue.size
                _state.update { it.copy(queue = it.queue + fresh) }
                queueVersion++
                persist()
                if (session == fmSession && fmActive && _state.value.currentIndex == anchorIndex) {
                    switchTo(appendIndex, skipOnFailure = auto, resetFailureBudget = !auto)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (session == fmSession && fmActive) {
                    if (auto) settleFmEnd()
                    emit("私人 FM 获取下一批推荐失败，请稍后重试")
                }
            } finally {
                if (session == fmSession) fmFetching = false
            }
        }
    }

    private fun settleFmEnd() {
        _state.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                isPaused = it.current != null,
            )
        }
    }

    private fun switchTo(index: Int, skipOnFailure: Boolean, resetFailureBudget: Boolean) {
        val track = _state.value.queue.getOrNull(index) ?: return
        cancelLyricRequest()
        cancelRetryJobs()
        waitingForNetwork = false
        streamNeedsRefresh = false
        retryCountForCurrent = 0
        _state.update {
            it.copy(
                currentIndex = index,
                positionMs = 0L,
                durationMs = track.durationMs,
                lyrics = emptyList(),
                lyricIndex = -1,
                lyricState = LyricLoadState.IDLE,
                streamLabel = "",
                audioParamsLabel = "",
                resolvedQuality = null,
                resolvedEffect = AudioEffect.NONE,
                qualityOverride = null,
                availableQualities = emptyList(),
                lastError = null,
                errorKind = null,
                errorHint = null,
                retryCount = 0,
                waitingForNetwork = false,
            )
        }
        persist()
        loadCurrent(0L, skipOnFailure, resetRetryBudget = true, resetFailureBudget = resetFailureBudget)
    }

    private fun loadCurrent(
        startAtMs: Long,
        skipOnFailure: Boolean,
        resetRetryBudget: Boolean,
        resetFailureBudget: Boolean,
        forceFreshLease: Boolean = false,
    ) {
        val snapshot = _state.value
        val track = snapshot.current ?: return
        val wantedQuality = snapshot.qualityOverride ?: snapshot.quality
        val wantedEffect = snapshot.audioEffect
        val autoPlayForLoad = autoPlayOnNextLoad
        autoPlayOnNextLoad = true
        // 歌词与取链/播放器准备相互独立：网络慢或失败只影响歌词区域。
        ensureLyricsForCurrent()
        cancelRetryJobs()
        if (!acquireAudioFocus()) {
            // 不能把上一首仍加载着的引擎留给新曲目：切歌发生在焦点暂失期间时，
            // 先清掉旧流，等焦点恢复后从新曲目的暂停位置重新取链。
            cancelLoadingAsPaused()
            val message = AUDIO_FOCUS_UNAVAILABLE
            _state.update {
                it.copy(
                    isPlaying = false,
                    isPaused = true,
                    isBuffering = false,
                    lastError = message,
                    errorKind = PlaybackErrorKind.ENGINE,
                    errorHint = PlaybackErrorKind.ENGINE.actionHint,
                )
            }
            store.savePosition(_state.value.positionMs)
            emit(message)
            return
        }
        val prefetched = if (forceFreshLease) {
            invalidatePrefetch()
            null
        } else {
            takeValidPrefetch(track, wantedQuality, wantedEffect)
        }
        if (prefetched == null) invalidatePrefetch()
        if (resetRetryBudget) retryCountForCurrent = 0
        if (resetFailureBudget) consecutiveFailures = 0
        currentSkipOnFailure = skipOnFailure
        retryPending = false
        waitingForNetwork = false
        if (forceFreshLease) streamNeedsRefresh = true
        playJob?.cancel()
        val myGeneration = ++generation
        loadedCurrent = false
        currentStream = null
        pendingStartMs = startAtMs.coerceAtLeast(0L)
        engine.stop()
        lastProgressAtMs = SystemClock.elapsedRealtime()
        lastProgressPositionMs = pendingStartMs
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = false,
                isBuffering = true,
                positionMs = pendingStartMs,
                durationMs = if (track.durationMs > 0L) track.durationMs else it.durationMs,
                streamLabel = "",
                audioParamsLabel = "",
                resolvedQuality = null,
                resolvedEffect = AudioEffect.NONE,
                availableQualities = emptyList(),
                lastError = null,
                errorKind = null,
                errorHint = null,
                retryCount = retryCountForCurrent,
                waitingForNetwork = false,
                networkAvailable = networkAvailable,
            )
        }
        Log.i(
            TAG,
            "load start title=${track.title} quality=${wantedQuality.name} " +
                "effect=${wantedEffect.apiValue} local=${track.isLocal}",
        )
        PlaybackService.start(appContext)
        playJob = scope.launch {
            try {
                val lease = withContext(Dispatchers.IO) {
                    if (track.isLocal) {
                        resolveLocalLease(track)
                    } else {
                        prefetched ?: resolveTrack(track, wantedQuality, wantedEffect)
                    }
                }
                if (myGeneration != generation) return@launch
                if (prefetched != null) Log.i(TAG, "using prefetched stream title=${track.title}")
                Log.i(TAG, "resolved title=${track.title} label=${leaseLabel(lease, track)}")
                if (!ensureEngine()) {
                    handleFailure(
                        PlaybackFailure(
                            kind = PlaybackErrorKind.ENGINE,
                            userMessage = "播放引擎初始化失败",
                            diagnosticCode = "ENGINE create_failed",
                        ),
                        myGeneration,
                    )
                    return@launch
                }
                currentStream = lease
                val available = when {
                    track.isLocal || track.id.startsWith("cloud:") -> emptyList()
                    lease.availableQualities.isNotEmpty() -> lease.availableQualities
                    else -> AudioResolution.fallbackQualities(track)
                }
                _state.update {
                    it.copy(
                        streamLabel = leaseLabel(lease, track),
                        isBuffering = true,
                        resolvedQuality = lease.quality,
                        resolvedEffect = lease.audioEffect,
                        qualityOverride = null,
                        availableQualities = available,
                    )
                }
                if (wantedEffect != AudioEffect.NONE && lease.audioEffect != wantedEffect &&
                    !track.isLocal && !track.id.startsWith("cloud:")
                ) {
                    emit("当前歌曲暂无「${wantedEffect.label}」音效，已回退原声")
                }
                Log.i(TAG, "engine load accepted")
                preparedAutoPlay = autoPlayForLoad
                if (!engine.load(lease.url, pendingStartMs, autoPlayForLoad)) {
                    handleFailure(
                        PlaybackFailure(
                            kind = if (track.isLocal) PlaybackErrorKind.DECODE else PlaybackErrorKind.URL_EXPIRED,
                            userMessage = "播放器没有接受这个音频地址",
                            diagnosticCode = "URL_EXPIRED engine_load_rejected",
                        ),
                        myGeneration,
                    )
                    return@launch
                }
                schedulePrepareTimeout(myGeneration, track, pendingStartMs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                if (myGeneration == generation) {
                    auth?.onAuthExpired()
                    handleFailure(
                        PlaybackErrorPolicy.classify(expired, networkAvailable, track.isLocal),
                        myGeneration,
                    )
                }
            } catch (verification: KugouSongUrlException) {
                if (myGeneration == generation && verification.failure == SongUrlFailure.VERIFICATION) {
                    val eventId = verification.verificationEventId
                    if (!eventId.isNullOrBlank() && eventId != verificationRetriedEventId) {
                        showVerification(eventId, verification, myGeneration)
                    } else {
                        // 验证后只允许重放一次；仍要求验证时不再自动弹页或循环重试。
                        retryCountForCurrent = PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK
                        handleFailure(
                            PlaybackErrorPolicy.classify(verification, networkAvailable, track.isLocal),
                            myGeneration,
                        )
                    }
                } else if (myGeneration == generation) {
                    handleFailure(
                        PlaybackErrorPolicy.classify(verification, networkAvailable, track.isLocal),
                        myGeneration,
                    )
                }
            } catch (error: Throwable) {
                if (myGeneration == generation) {
                    handleFailure(
                        PlaybackErrorPolicy.classify(error, networkAvailable, track.isLocal),
                        myGeneration,
                    )
                }
            }
        }
    }

    /** 进入播放页或开始播放时按需加载；已有结果/正在加载/失败均不会自动重发网络请求。 */
    fun ensureLyricsForCurrent() {
        val track = _state.value.current ?: return
        val identity = lyricIdentity(track)
        if (lyricTrackKey == identity && _state.value.lyricState != LyricLoadState.IDLE) return
        startLyricLoad(track, forceRefresh = false)
    }

    /** 用户显式重试：取消旧请求；已有歌词时刷新失败会保留旧歌词，不把页面清空。 */
    fun retryLyrics() {
        val track = _state.value.current ?: return
        startLyricLoad(track, forceRefresh = true)
    }

    /** 清空全部歌词缓存并重新加载当前曲目；清理后旧请求不能把结果写回缓存。 */
    fun clearLyricCache() {
        lyricJob?.cancel()
        lyricJob = null
        lyricRequestToken++
        lyricTrackKey = null
        _state.update {
            it.copy(
                lyrics = emptyList(),
                lyricIndex = -1,
                lyricState = LyricLoadState.IDLE,
            )
        }
        scope.launch {
            withContext(Dispatchers.IO) { lyricCache.clear() }
            if (_state.value.current != null) ensureLyricsForCurrent()
            emit("歌词缓存已清理")
        }
    }

    private fun cancelLyricRequest() {
        lyricJob?.cancel()
        lyricJob = null
        lyricRequestToken++
        lyricTrackKey = null
    }

    private fun lyricIdentity(track: Track): String =
        "${track.id}|${track.hash}|${track.durationMs}|${track.localUri}"

    private fun startLyricLoad(track: Track, forceRefresh: Boolean) {
        if (_state.value.current?.id != track.id) return
        lyricJob?.cancel()
        lyricJob = null
        val myToken = ++lyricRequestToken
        val identity = lyricIdentity(track)
        lyricTrackKey = identity
        val cacheKey = lyricCache.keyFor(track)
        if (track.isLocal || cacheKey == null) {
            _state.update {
                it.copy(lyrics = emptyList(), lyricIndex = -1, lyricState = LyricLoadState.EMPTY)
            }
            return
        }
        if (LyricParser.looksLikeInstrumentalTrack(track)) {
            _state.update {
                it.copy(lyrics = emptyList(), lyricIndex = -1, lyricState = LyricLoadState.INSTRUMENTAL)
            }
            return
        }
        val keepLines = _state.value.lyrics
        _state.update {
            it.copy(
                lyrics = keepLines,
                lyricState = LyricLoadState.LOADING,
                lyricIndex = if (keepLines.isEmpty()) -1 else KugouClient.activeLyricIndex(keepLines, it.positionMs),
            )
        }
        lyricJob = scope.launch {
            val epoch = withContext(Dispatchers.IO) { lyricCache.epoch() }
            if (!forceRefresh) {
                val cached = withContext(Dispatchers.IO) { lyricCache.get(cacheKey) }
                if (myToken != lyricRequestToken) return@launch
                if (cached != null) {
                    _state.update { current ->
                        current.copy(
                            lyrics = cached.lines,
                            lyricState = cached.state,
                            lyricIndex = KugouClient.activeLyricIndex(cached.lines, current.positionMs),
                        )
                    }
                    return@launch
                }
            }
            val result = try {
                withContext(Dispatchers.IO) { client.lyrics(track) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "lyrics failed title=${track.title} type=${error.javaClass.simpleName}")
                diagnostics.record(
                    "lyrics",
                    "failed",
                    PlaybackErrorPolicy.classify(error, networkAvailable, track.isLocal).diagnosticCode,
                    track,
                )
                if (myToken == lyricRequestToken) {
                    onLyricsFailure(identity)
                }
                return@launch
            }
            if (myToken != lyricRequestToken) return@launch
            val currentNow = _state.value.current
            if (currentNow == null || lyricIdentity(currentNow) != identity) return@launch
            if (result.state == LyricLoadState.LOADED || result.state == LyricLoadState.EMPTY ||
                result.state == LyricLoadState.INSTRUMENTAL
            ) {
                withContext(Dispatchers.IO) {
                    lyricCache.put(cacheKey, result.state, result.lines, epoch)
                }
            }
            if (myToken != lyricRequestToken) return@launch
            _state.update { current ->
                if (current.current?.let(::lyricIdentity) != identity) {
                    current
                } else {
                    current.copy(
                        lyrics = result.lines,
                        lyricState = result.state,
                        lyricIndex = KugouClient.activeLyricIndex(result.lines, current.positionMs),
                    )
                }
            }
        }
    }

    private fun onLyricsFailure(identity: String) {
        val current = _state.value.current
        if (current == null || lyricIdentity(current) != identity) return
        if (_state.value.lyrics.isNotEmpty()) {
            _state.update { it.copy(lyricState = LyricLoadState.LOADED) }
            emit("歌词刷新失败，已保留当前歌词")
        } else {
            _state.update {
                it.copy(lyrics = emptyList(), lyricIndex = -1, lyricState = LyricLoadState.FAILED)
            }
        }
    }

    /**
     * 酷狗要求安全验证时停止当前加载并请求界面打开受限官方页面。
     * 这里不自动重试；只有用户在验证页明确选择重试一次后才重新取链。
     */
    private fun showVerification(
        eventId: String,
        verification: KugouSongUrlException,
        myGeneration: Long,
    ) {
        if (myGeneration != generation) return
        retryPending = false
        cancelRetryJobs()
        val current = _state.value.current
        val failure = PlaybackErrorPolicy.classify(verification, networkAvailable, current?.isLocal == true)
        diagnostics.record(
            "failure",
            failure.diagnosticCode,
            "verification requested eventPresent=true",
            current,
        )
        stopAfterFailure()
        _state.update {
            it.copy(
                lastError = failure.userMessage,
                errorKind = failure.kind,
                errorHint = failure.actionHint,
            )
        }
        _messages.tryEmit("需要完成酷狗安全验证")
        _verificationRequests.tryEmit(eventId)
    }

    /** 用户在官方验证页选择“已完成，重试一次”后，对当前曲目重放一次取链。 */
    fun retryAfterVerification(eventId: String) {
        if (_state.value.current == null || eventId.isBlank()) return
        verificationRetriedEventId = eventId
        retryCountForCurrent = 0
        waitingForNetwork = false
        streamNeedsRefresh = true
        loadCurrent(
            startAtMs = 0L,
            skipOnFailure = false,
            resetRetryBudget = true,
            resetFailureBudget = true,
            forceFreshLease = true,
        )
    }

    private fun ensureEngine(): Boolean {
        if (engine.isReady) return true
        if (!engine.create()) {
            Log.e(TAG, "platform engine create failed")
            emit("平台播放引擎初始化失败")
            return false
        }
        engine.setSpeed(_state.value.playbackRate)
        engine.setEqualizer(_state.value.equalizerGains)
        Log.i(TAG, "engine ready platform=MediaPlayer")
        return true
    }

    private suspend fun resolveTrack(
        track: Track,
        quality: AudioQuality,
        effect: AudioEffect = AudioEffect.NONE,
    ): StreamLease {
        val auth = auth ?: return client.resolve(track, quality, effect = effect)
        val session = auth.sessionSnapshot()
        val device = if (session == null) {
            // 匿名播放：设备注册失败时仍走旧的公开取链，登录后的取链不能这样绕回。
            runCatching { auth.ensureDeviceRegistered() }.getOrNull()
        } else {
            try {
                auth.ensureDeviceRegistered()
            } catch (expired: KugouAuthExpiredException) {
                throw expired
            } catch (_: Throwable) {
                null
            }
        }
        if (session != null && device?.readyForSongUrl != true) {
            throw KugouException(
                "设备标识注册失败，暂时无法按账号权益取链",
                PlaybackErrorKind.NETWORK,
            )
        }
        if (BuildConfig.DEBUG) {
            DebugFaults.applyResolveDelay()
            DebugFaults.nextResolveFailure()?.let { throw it }
        }
        return client.resolve(track, quality, device?.takeIf { it.readyForSongUrl }, session, effect)
    }

    private fun pauseEngineInternal(releaseFocus: Boolean) {
        if (loadedCurrent && engine.isReady) {
            engine.pause()
            _state.update { it.copy(isPaused = true, isPlaying = false, isBuffering = false) }
            store.savePosition(_state.value.positionMs)
        }
        resetDucking()
        if (releaseFocus) abandonAudioFocus()
    }

    /**
     * 缓冲阶段被暂停（用户操作或焦点被系统收回）时取消当前加载并把可用位置留在暂停态。
     * 不停止前台服务：暂停后的通知、锁屏和蓝牙媒体键仍要能恢复这一首。
     */
    private fun cancelLoadingAsPaused() {
        playJob?.cancel()
        cancelRetryJobs()
        generation++
        invalidatePrefetch()
        loadedCurrent = false
        currentStream = null
        retryPending = false
        waitingForNetwork = false
        streamNeedsRefresh = false
        retryCountForCurrent = 0
        pendingStartMs = 0L
        engine.stop()
        engine.release()
        resetDucking()
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = true,
                isBuffering = false,
                streamLabel = "",
                audioParamsLabel = "",
                resolvedQuality = null,
                resolvedEffect = AudioEffect.NONE,
                lastError = null,
                errorKind = null,
                errorHint = null,
                retryCount = 0,
                waitingForNetwork = false,
            )
        }
        store.savePosition(_state.value.positionMs)
    }

    private fun registerNoisyReceiver() {
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(noisyReceiver, filter)
        }
    }

    /**
     * 所有继续/开始播放的入口（界面、通知、MediaSession、蓝牙媒体键）都先经过这里。
     * 临时失焦期间保留原 AudioFocusRequest，等系统发回 GAIN 后再恢复，不会重复申请。
     */
    private fun acquireAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        if (focusRequest != null) return false
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        return when (audioManager.requestAudioFocus(request)) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                focusRequest = request
                hasAudioFocus = true
                true
            }
            else -> {
                hasAudioFocus = false
                false
            }
        }
    }

    private fun abandonAudioFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
        hasAudioFocus = false
        resumeOnFocusGain = false
        resetDucking()
    }

    private fun resetDucking() {
        if (!ducked) return
        ducked = false
        engine.setVolume(1f)
    }

    private fun handleAudioFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (focusRequest == null) return
                hasAudioFocus = true
                resetDucking()
                val shouldResume = resumeOnFocusGain
                resumeOnFocusGain = false
                if (shouldResume) resumeForSystem()
                val after = _state.value
                if (!after.isPlaying && !after.isBuffering) abandonAudioFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val snapshot = _state.value
                hasAudioFocus = false
                if (snapshot.isPlaying && loadedCurrent) {
                    // 只记录“失去焦点的确是正在播放的曲目”，恢复时才允许自动继续。
                    resumeOnFocusGain = true
                    pauseEngineInternal(releaseFocus = false)
                } else if (snapshot.isPlaying || snapshot.isBuffering) {
                    // 仅在加载/缓冲时被打断：停下当前加载，不承诺自动续播。
                    pauseForSystem()
                } else if (focusRequest != null) {
                    abandonAudioFocus()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (hasAudioFocus && _state.value.isPlaying && loadedCurrent) {
                    ducked = true
                    engine.setVolume(DUCK_VOLUME)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                resumeOnFocusGain = false
                pauseForSystem()
            }
        }
    }

    @Synchronized
    private fun resolveLocalLease(track: Track): StreamLease {
        val uri = Uri.parse(track.localUri)
        val descriptor = try {
            appContext.contentResolver.openFileDescriptor(uri, "r")
        } catch (_: Throwable) {
            null
        }
        if (descriptor == null) {
            markLocalAvailability(track.id, false)
            throw KugouException(LOCAL_UNAVAILABLE_MESSAGE, PlaybackErrorKind.LOCAL_UNAVAILABLE)
        }
        runCatching { descriptor.close() }
        markLocalAvailability(track.id, true)
        return StreamLease(
            // 交给 MediaPlayer.setDataSource(Context, Uri) 读取；mediaserver 无法访问本进程的
            // /proc/self/fd/N，直接传 content:// 才能把已保存的 SAF 授权交给系统播放器。
            url = track.localUri,
            quality = AudioQuality.STANDARD,
            bitRate = 0,
            contentType = runCatching { appContext.contentResolver.getType(uri) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: "audio/*",
        )
    }

    private suspend fun validateLocalTracks() {
        val candidates = (_state.value.queue + _library.value.favorites + _library.value.recent)
            .filter { it.isLocal }
            .distinctBy { it.id }
        if (candidates.isEmpty()) return
        val availability = withContext(Dispatchers.IO) {
            candidates.associate { track ->
                track.id to runCatching {
                    appContext.contentResolver.openFileDescriptor(Uri.parse(track.localUri), "r")
                        ?.use { true } ?: false
                }.getOrDefault(false)
            }
        }
        availability.forEach { (id, available) ->
            if (!available) markLocalAvailability(id, false)
        }
        val current = _state.value.current
        if (current?.isLocal == true && !current.localAvailable) {
            _state.update {
                it.copy(
                    lastError = LOCAL_UNAVAILABLE_MESSAGE,
                    errorKind = PlaybackErrorKind.LOCAL_UNAVAILABLE,
                    errorHint = PlaybackErrorKind.LOCAL_UNAVAILABLE.actionHint,
                )
            }
        }
    }

    private fun markLocalAvailability(trackId: String, available: Boolean) {
        fun List<Track>.updated(): List<Track> = map { track ->
            if (track.id == trackId && track.isLocal) track.copy(localAvailable = available) else track
        }
        _state.update { snapshot ->
            val queue = snapshot.queue.updated()
            if (!available && snapshot.current?.id == trackId) {
                snapshot.copy(
                    queue = queue,
                    lastError = LOCAL_UNAVAILABLE_MESSAGE,
                    errorKind = PlaybackErrorKind.LOCAL_UNAVAILABLE,
                    errorHint = PlaybackErrorKind.LOCAL_UNAVAILABLE.actionHint,
                )
            } else {
                snapshot.copy(queue = queue)
            }
        }
        _library.update {
            it.copy(
                favorites = it.favorites.updated(),
                recent = it.recent.updated(),
                history = it.history.map { entry ->
                    if (entry.track.id == trackId && entry.track.isLocal) {
                        entry.copy(track = entry.track.copy(localAvailable = available))
                    } else {
                        entry
                    }
                },
            )
        }
    }

    private fun handleFailure(
        failure: PlaybackFailure,
        myGeneration: Long,
        resumeAtMs: Long? = null,
    ) {
        if (myGeneration != generation || retryPending) return
        loadedCurrent = false
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = null
        val current = _state.value.current
        val resumeAt = (resumeAtMs ?: pendingStartMs.takeIf { it > 0L } ?: _state.value.positionMs)
            .coerceAtLeast(0L)
        pendingStartMs = resumeAt
        engine.stop()
        Log.w(TAG, "playback failure kind=${failure.kind.name} code=${failure.diagnosticCode}")
        diagnostics.record(
            "failure",
            failure.diagnosticCode,
            "attempt=${retryCountForCurrent}/${PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK} " +
                "retryable=${failure.retryable} online=$networkAvailable",
            current,
        )
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = false,
                isBuffering = false,
                positionMs = resumeAt,
                streamLabel = "",
                resolvedQuality = null,
                resolvedEffect = AudioEffect.NONE,
                waitingForNetwork = false,
                lastError = failure.userMessage,
                errorKind = failure.kind,
                errorHint = failure.actionHint,
                retryCount = retryCountForCurrent,
            )
        }
        if (
            current?.isLocal != true &&
            PlaybackErrorPolicy.isOfflineOrNetworkFailure(failure, networkAvailable)
        ) {
            enterOfflineWait(failure, resumeAt, current, notify = failure.kind == PlaybackErrorKind.OFFLINE)
            return
        }
        if (failure.retryable && retryCountForCurrent < PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK) {
            retryCountForCurrent++
            retryPending = true
            val attempt = retryCountForCurrent
            val delayMs = PlaybackErrorPolicy.retryDelayMs(attempt)
            diagnostics.record(
                "retry",
                "scheduled attempt=$attempt delayMs=$delayMs",
                failure.diagnosticCode,
                current,
            )
            _state.update {
                it.copy(
                    isBuffering = true,
                    isPaused = false,
                    isPlaying = false,
                    retryCount = retryCountForCurrent,
                    lastError = failure.userMessage,
                    errorKind = failure.kind,
                    errorHint = "正在进行第 $attempt/${PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK} 次重试",
                )
            }
            emit("${failure.userMessage}，正在重试（$attempt/${PlaybackErrorPolicy.MAX_RETRIES_PER_TRACK}）")
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(delayMs)
                if (myGeneration == generation) {
                    retryPending = false
                    retryJob = null
                    loadCurrent(
                        startAtMs = resumeAt,
                        skipOnFailure = currentSkipOnFailure,
                        resetRetryBudget = false,
                        resetFailureBudget = false,
                        forceFreshLease = failure.forceFreshLease,
                    )
                }
            }
            return
        }
        if (
            currentSkipOnFailure &&
            failure.kind.autoSkipAllowed &&
            consecutiveFailures < MAX_AUTO_FAILURES
        ) {
            consecutiveFailures++
            diagnostics.record(
                "queue",
                "skip_after_failure",
                "consecutiveFailures=$consecutiveFailures kind=${failure.kind.name}",
                current,
            )
            emit("${failure.userMessage}，已跳到下一首")
            advanceAfterFailure()
        } else {
            diagnostics.record(
                "failure",
                "terminal kind=${failure.kind.name}",
                "retries=$retryCountForCurrent skipAllowed=${failure.kind.autoSkipAllowed}",
                current,
            )
            emit("${failure.userMessage}。${failure.actionHint}")
            stopAfterFailure()
        }
    }

    private fun enterOfflineWait(
        failure: PlaybackFailure,
        resumeAt: Long,
        current: Track?,
        notify: Boolean,
    ) {
        val wasWaiting = waitingForNetwork
        retryJob?.cancel()
        retryJob = null
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = null
        retryPending = false
        loadedCurrent = false
        waitingForNetwork = true
        offlineSinceMs = SystemClock.elapsedRealtime()
        offlinePositionMs = resumeAt
        pendingStartMs = resumeAt
        engine.stop()
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = false,
                isBuffering = false,
                positionMs = resumeAt,
                streamLabel = "",
                resolvedQuality = null,
                resolvedEffect = AudioEffect.NONE,
                waitingForNetwork = true,
                lastError = if (failure.kind == PlaybackErrorKind.OFFLINE) {
                    "网络已断开，正在等待恢复"
                } else {
                    failure.userMessage
                },
                errorKind = PlaybackErrorKind.OFFLINE,
                errorHint = PlaybackErrorKind.OFFLINE.actionHint,
                retryCount = retryCountForCurrent,
            )
        }
        store.savePosition(resumeAt)
        diagnostics.record(
            "network",
            "waiting_for_network",
            "resumeAt=$resumeAt failure=${failure.diagnosticCode}",
            current,
        )
        if (notify && !wasWaiting) emit("网络已断开，等待网络恢复后从此处继续")
    }

    private fun handleNetworkChanged(available: Boolean) {
        if (available == networkAvailable) return
        val previous = networkAvailable
        networkAvailable = available
        diagnostics.record("network", if (available) "available" else "lost", "previous=$previous")
        invalidatePrefetch()
        streamNeedsRefresh = true
        _state.update { it.copy(networkAvailable = available) }
        if (!available) {
            if (previous) onNetworkLost()
        } else {
            onNetworkRestored()
        }
    }

    private fun onNetworkLost() {
        val snapshot = _state.value
        val track = snapshot.current ?: return
        if (track.isLocal || waitingForNetwork) return
        val active = snapshot.isPlaying || snapshot.isBuffering || playJob?.isActive == true
        if (!active) return
        val resumeAt = if (loadedCurrent && engine.isReady) {
            engine.positionMs().coerceAtLeast(snapshot.positionMs)
                .let { if (snapshot.durationMs > 0L) it.coerceAtMost(snapshot.durationMs) else it }
        } else {
            snapshot.positionMs.coerceAtLeast(0L)
        }
        playJob?.cancel()
        generation++
        enterOfflineWait(
            PlaybackFailure(
                kind = PlaybackErrorKind.OFFLINE,
                userMessage = "网络已断开",
                diagnosticCode = "OFFLINE network_callback_lost",
            ),
            resumeAt,
            track,
            notify = true,
        )
    }

    private fun onNetworkRestored() {
        if (!waitingForNetwork) return
        waitingForNetwork = false
        val current = _state.value.current
        val offlineForMs = (SystemClock.elapsedRealtime() - offlineSinceMs).coerceAtLeast(0L)
        val resumeAt = offlinePositionMs
        diagnostics.record(
            "network",
            "available",
            "offlineMs=$offlineForMs resumeAt=$resumeAt autoResume=${PlaybackErrorPolicy.shouldAutoResumeAfterOffline(offlineForMs)}",
            current,
        )
        if (PlaybackErrorPolicy.shouldAutoResumeAfterOffline(offlineForMs)) {
            emit("网络已恢复，继续播放")
            loadCurrent(
                startAtMs = resumeAt,
                skipOnFailure = currentSkipOnFailure,
                resetRetryBudget = true,
                resetFailureBudget = false,
                forceFreshLease = true,
            )
        } else {
            pendingStartMs = resumeAt
            _state.update {
                it.copy(
                    isPlaying = false,
                    isPaused = true,
                    isBuffering = false,
                    positionMs = resumeAt,
                    waitingForNetwork = false,
                    lastError = "网络已恢复，离线时间较长，已保持暂停",
                    errorKind = null,
                    errorHint = "点击播放将从上次位置继续",
                    retryCount = 0,
                )
            }
            store.savePosition(resumeAt)
            emit("网络已恢复，已保持暂停；点击播放继续")
        }
    }

    private fun stopAfterFailure() {
        abandonAudioFocus()
        loadedCurrent = false
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = null
        retryJob?.cancel()
        retryJob = null
        waitingForNetwork = false
        engine.stop()
        _state.update {
            it.copy(
                isPlaying = false,
                isPaused = false,
                isBuffering = false,
                streamLabel = "",
                resolvedQuality = null,
                resolvedEffect = AudioEffect.NONE,
                waitingForNetwork = false,
            )
        }
        store.savePosition(_state.value.positionMs)
        PlaybackService.stop(appContext)
    }

    /** 手动重试当前曲目：重置本曲重试预算并按用户意图使用新地址，不改队列。 */
    fun retryCurrent() {
        val snapshot = _state.value
        val track = snapshot.current ?: return
        if (!track.isLocal && !networkAvailable) {
            emit("当前没有网络，请恢复网络后再重试")
            return
        }
        cancelRetryJobs()
        waitingForNetwork = false
        streamNeedsRefresh = true
        loadCurrent(
            startAtMs = snapshot.positionMs.coerceAtLeast(0L),
            skipOnFailure = false,
            resetRetryBudget = true,
            resetFailureBudget = true,
            forceFreshLease = true,
        )
    }

    fun diagnosticsSnapshot(): DiagnosticsSnapshot = buildDiagnosticsSnapshot(
        state = _state.value,
        events = diagnostics.snapshot(),
        audioManager = audioManager,
    )

    fun diagnosticsText(): String = diagnosticsSnapshot().toJson()

    fun clearDiagnosticEvents() {
        diagnostics.clear()
        diagnostics.record("diagnostics", "events_cleared", "user cleared diagnostics events")
    }

    /** 仅 Debug 验收用：模拟系统网络回调，不改变真实网络。 */
    fun debugSetNetworkAvailable(available: Boolean) {
        if (BuildConfig.DEBUG) handleNetworkChanged(available)
    }

    private fun cancelRetryJobs() {
        retryJob?.cancel()
        retryJob = null
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = null
        retryPending = false
    }

    private fun schedulePrepareTimeout(myGeneration: Long, track: Track, startAt: Long) {
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = scope.launch {
            delay(PlaybackErrorPolicy.PREPARE_TIMEOUT_MS)
            if (myGeneration == generation && !loadedCurrent && _state.value.isBuffering) {
                handleFailure(
                    PlaybackFailure(
                        kind = PlaybackErrorKind.TIMEOUT,
                        userMessage = "连接超时",
                        actionHint = "播放器长时间没有完成准备，正在交给重试策略处理",
                        diagnosticCode = "TIMEOUT prepare_timeout track=${track.hash.take(12)}",
                    ),
                    myGeneration,
                    resumeAtMs = startAt,
                )
            }
        }
    }

    private fun handleMpvEvent(type: Int, argF64: Double, argI64: Long, text: String?) {
        if (BuildConfig.DEBUG) {
            when (type) {
                MpvEventType.LOG_MESSAGE -> {
                    Log.d(TAG, "mpv ${redactMpvLog(text)}")
                    return
                }
                MpvEventType.DURATION_CHANGE,
                MpvEventType.STATE_CHANGE,
                MpvEventType.PLAYBACK_END,
                MpvEventType.ERROR,
                MpvEventType.IDLE -> Log.d(TAG, "mpv event type=$type arg64=$argI64 text=${redactMpvLog(text)}")
            }
        }
        when (type) {
            MpvEventType.FILE_LOADED -> {
                val expected = currentStream?.url
                val currentTrack = _state.value.current
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "mpv FILE_LOADED pathMatch=${text == expected} local=${currentTrack?.isLocal}")
                }
                if (expected == null || (currentTrack?.isLocal == false && text != expected)) return
                loadedCurrent = true
                retryPending = false
                loadedAtMs = SystemClock.elapsedRealtime()
                val startAt = pendingStartMs
                pendingStartMs = 0L
                if (startAt > 0L) MpvEngine.seekTo(startAt / 1000.0)
                val duration = max(_state.value.durationMs, _state.value.current?.durationMs ?: 0L)
                _state.update {
                    it.copy(
                        isPlaying = true,
                        isPaused = false,
                        isBuffering = false,
                        positionMs = startAt,
                        durationMs = if (it.durationMs > 0L) it.durationMs else duration,
                        lyricIndex = KugouClient.activeLyricIndex(it.lyrics, startAt),
                        lastError = null,
                    )
                }
                Log.i(TAG, "playing title=${_state.value.current?.title} durationMs=$duration")
                _state.value.current?.let(::markPlayed)
                persist()
                mainHandler.postDelayed({ refreshAudioParams() }, 500L)
            }

            MpvEventType.DURATION_CHANGE -> {
                if (loadedCurrent && argF64 > 0.0) {
                    _state.update { it.copy(durationMs = (argF64 * 1000.0).toLong()) }
                }
            }

            MpvEventType.STATE_CHANGE -> {
                if (!loadedCurrent) return
                val paused = argI64 == 1L
                _state.update { it.copy(isPaused = paused, isPlaying = !paused) }
            }

            MpvEventType.PLAYBACK_END -> {
                when (text) {
                    "eof" -> if (loadedCurrent) {
                        onTrackEnded()
                    } else if (_state.value.isBuffering) {
                        handleFailure(
                            PlaybackFailure(
                                PlaybackErrorKind.URL_EXPIRED,
                                "播放器未能打开这个音频地址",
                                diagnosticCode = "URL_EXPIRED mpv_unopened",
                            ),
                            generation,
                        )
                    }
                    "error" -> if (loadedCurrent) {
                        loadedCurrent = false
                        handleFailure(
                            PlaybackFailure(
                                PlaybackErrorKind.URL_EXPIRED,
                                "播放器无法播放这首歌",
                                diagnosticCode = "URL_EXPIRED mpv_playback_error",
                            ),
                            generation,
                        )
                    }
                }
            }

            MpvEventType.ERROR -> {
                if (loadedCurrent || _state.value.isBuffering) {
                    handleFailure(
                        PlaybackFailure(
                            PlaybackErrorKind.ENGINE,
                            text?.takeIf { it.isNotBlank() } ?: "播放器出错",
                            diagnosticCode = "ENGINE mpv_error",
                        ),
                        generation,
                    )
                }
            }
        }
    }

    private fun handlePlatformPrepared() {
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = null
        loadedCurrent = true
        retryPending = false
        val recoveredRetries = retryCountForCurrent
        streamNeedsRefresh = false
        waitingForNetwork = false
        loadedAtMs = SystemClock.elapsedRealtime()
        lastProgressAtMs = loadedAtMs
        val startAt = pendingStartMs
        pendingStartMs = 0L
        lastProgressPositionMs = startAt
        val engineDuration = engine.durationMs()
        val duration = if (engineDuration > 0L) {
            engineDuration
        } else {
            max(_state.value.durationMs, _state.value.current?.durationMs ?: 0L)
        }
        val autoPlay = preparedAutoPlay
        preparedAutoPlay = true
        _state.update {
            it.copy(
                isPlaying = autoPlay,
                isPaused = !autoPlay,
                isBuffering = false,
                positionMs = startAt,
                durationMs = duration,
                audioParamsLabel = "平台解码 · MediaPlayer",
                lyricIndex = KugouClient.activeLyricIndex(it.lyrics, startAt),
                lastError = null,
                errorKind = null,
                errorHint = null,
                retryCount = recoveredRetries,
                waitingForNetwork = false,
            )
        }
        Log.i(TAG, "playing title=${_state.value.current?.title} durationMs=$duration autoPlay=$autoPlay")
        diagnostics.record(
            "playback",
            "prepared",
            "afterRetries=$recoveredRetries label=${_state.value.streamLabel} " +
                "quality=${_state.value.quality.name} effect=${_state.value.audioEffect.apiValue} " +
                "rate=${_state.value.playbackRate} autoPlay=$autoPlay",
            _state.value.current,
        )
        _state.value.current?.let(::markPlayed)
        persist()
        if (BuildConfig.DEBUG) {
            DebugFaults.nextCdnFailureDelayMs()?.let { delayMs ->
                val debugGeneration = generation
                scope.launch {
                    delay(delayMs)
                    if (debugGeneration == generation && loadedCurrent) {
                        handleFailure(
                            PlaybackFailure(
                                kind = PlaybackErrorKind.URL_EXPIRED,
                                userMessage = "播放地址已过期",
                                diagnosticCode = "URL_EXPIRED debug_cdn_interrupt",
                            ),
                            debugGeneration,
                        )
                    }
                }
            }
        }
    }

    private fun onTrackEnded() {
        if (endedGeneration == generation) return
        endedGeneration = generation
        loadedCurrent = false
        val snapshot = _state.value
        if (snapshot.current == null) return
        val playedForMs = SystemClock.elapsedRealtime() - loadedAtMs
        val endedAtMs = engine.positionMs()
        if (snapshot.durationMs > 5000L && playedForMs < 1500L && endedAtMs < 1000L) {
            handleFailure(
                PlaybackFailure(
                    kind = if (snapshot.current?.isLocal == true) {
                        PlaybackErrorKind.DECODE
                    } else {
                        PlaybackErrorKind.URL_EXPIRED
                    },
                    userMessage = "播放器刚开始就结束了，可能是音频输出或资源不可用",
                    diagnosticCode = "early_eof playedMs=$playedForMs endedAt=$endedAtMs",
                ),
                generation,
            )
            return
        }
        consecutiveFailures = 0
        retryCountForCurrent = 0
        _state.update { it.copy(isPlaying = false, isPaused = false, isBuffering = true) }
        if (snapshot.mode == PlayMode.SINGLE_LOOP && !fmActive) {
            loadCurrent(0L, skipOnFailure = true, resetRetryBudget = true, resetFailureBudget = false)
        } else {
            advance(forward = true, auto = true)
        }
    }

    private fun tick() {
        if (!engine.isReady || !loadedCurrent) return
        // 暂停时位置不变，不重复写同一份播放状态；恢复播放后下一拍立即追上。
        if (!_state.value.isPlaying) return
        val duration = engine.durationMs()
        val rawPosition = engine.positionMs().coerceAtLeast(0L)
        val position = if (duration > 0L) rawPosition.coerceAtMost(duration) else rawPosition
        if (position > STABLE_POSITION_MS && (consecutiveFailures > 0 || retryCountForCurrent > 0)) {
            // 只有真正稳定播放过一段时间才清空本曲重试和连续失败预算；准备成功但立刻失败的流
            // 仍沿用当前预算，避免“准备→立即失败→重试”无限循环。
            consecutiveFailures = 0
            retryCountForCurrent = 0
            _state.update { it.copy(retryCount = 0) }
        }
        val now = SystemClock.elapsedRealtime()
        if (position != lastProgressPositionMs) {
            lastProgressPositionMs = position
            lastProgressAtMs = now
        } else if (!retryPending && now - lastProgressAtMs > PlaybackErrorPolicy.STALL_TIMEOUT_MS) {
            handleFailure(
                PlaybackFailure(
                    kind = PlaybackErrorKind.TIMEOUT,
                    userMessage = "播放进度停滞",
                    diagnosticCode = "TIMEOUT stall position=$position",
                ),
                generation,
                resumeAtMs = position,
            )
            return
        }
        _state.update { current ->
            val lyricIndex = KugouClient.activeLyricIndex(current.lyrics, position)
            current.copy(
                positionMs = position,
                durationMs = if (duration > 0L) duration else current.durationMs,
                lyricIndex = lyricIndex,
            )
        }
        if (position > PREFETCH_AFTER_MS) maybePrefetchNext(position)
    }

    private fun refreshAudioParams() {
        if (!loadedCurrent) return
        val params = MpvEngine.getAudioParams() ?: return
        _state.update { it.copy(audioParamsLabel = audioParamsLabel(params)) }
    }

    private fun markPlayed(track: Track) {
        val playedAtMs = System.currentTimeMillis()
        val history = _library.value.history.toMutableList()
        val previousCount = history.firstOrNull { it.track.id == track.id }?.playCount ?: 0
        history.removeAll { it.track.id == track.id }
        history.add(
            0,
            HistoryEntry(
                track = track,
                playedAtMs = playedAtMs,
                playCount = (previousCount + 1).coerceAtLeast(1),
            ),
        )
        while (history.size > MAX_RECENT) history.removeAt(history.lastIndex)
        val recent = history.map { it.track }
        _library.value = _library.value.copy(recent = recent, history = history)
        store.saveLibrary(_library.value.favorites, recent)
        store.saveHistory(history)
        journal.recordPlay(track, playedAtMs)
    }

    fun setJournalMood(eventId: String, mood: String) = journal.setMood(eventId, mood)

    fun clearJournal() = journal.clear()

    /** 从播放历史中移除一首；队列与收藏不受影响。 */
    fun removeFromHistory(trackId: String) {
        val history = _library.value.history.filterNot { it.track.id == trackId }
        if (history.size == _library.value.history.size) return
        val recent = history.map { it.track }
        _library.update { it.copy(recent = recent, history = history) }
        store.saveLibrary(_library.value.favorites, recent)
        store.saveHistory(history)
    }

    /** 清空本机播放历史；队列、收藏与当前播放不受影响。 */
    fun clearHistory() {
        if (_library.value.history.isEmpty() && _library.value.recent.isEmpty()) return
        _library.update { it.copy(recent = emptyList(), history = emptyList()) }
        store.saveLibrary(_library.value.favorites, emptyList())
        store.saveHistory(emptyList())
    }

    private fun persist() {
        store.savePlayer(_state.value, forcedNextIndex)
    }

    private fun emit(message: String) {
        _messages.tryEmit(message)
    }

    private fun resumePosition(snapshot: PlayerSnapshot): Long {
        val position = snapshot.positionMs
        val duration = snapshot.durationMs
        return if (duration > 0L && position >= duration - 3000L) 0L else position.coerceAtLeast(0L)
    }

    private fun randomIndexExcluding(size: Int, current: Int): Int {
        if (size <= 1) return 0
        var index = current
        while (index == current) index = Random.nextInt(size)
        return index
    }

    private fun recordShuffleCurrent() {
        val current = _state.value.currentIndex
        if (current !in _state.value.queue.indices) return
        shuffleHistory.addLast(current)
        while (shuffleHistory.size > MAX_SHUFFLE_HISTORY) shuffleHistory.removeFirst()
    }

    private fun remapHistoryForInsert(insertAt: Int) {
        if (shuffleHistory.isEmpty()) return
        val remapped = ArrayDeque<Int>()
        for (entry in shuffleHistory) {
            remapped.addLast(if (entry >= insertAt) entry + 1 else entry)
        }
        shuffleHistory.clear()
        shuffleHistory.addAll(remapped)
    }

    private fun takeValidPrefetch(
        track: Track,
        quality: AudioQuality,
        effect: AudioEffect,
    ): StreamLease? {
        val lease = prefetchedLease ?: return null
        val fresh = prefetchedTrackId == track.id &&
            prefetchedQuality == quality &&
            prefetchedEffect == effect &&
            SystemClock.elapsedRealtime() - prefetchedAtMs <= PREFETCH_TTL_MS
        if (!fresh) return null
        prefetchedLease = null
        prefetchedTrackId = null
        prefetchedQuality = null
        prefetchedEffect = null
        prefetchedAtMs = 0L
        prefetchJob = null
        prefetchingTrackId = null
        return lease
    }

    private fun invalidatePrefetch() {
        prefetchJob?.cancel()
        prefetchJob = null
        prefetchingTrackId = null
        prefetchFailureCount = 0
        prefetchFailedTrackId = null
        prefetchNextAttemptAtMs = 0L
        prefetchedTrackId = null
        prefetchedQuality = null
        prefetchedEffect = null
        prefetchedLease = null
        prefetchedAtMs = 0L
    }

    private fun maybePrefetchNext(positionMs: Long) {
        if (positionMs < PREFETCH_AFTER_MS || !loadedCurrent) return
        if (!networkAvailable) return
        if (prefetchedLease != null || prefetchingTrackId != null) return
        if (SystemClock.elapsedRealtime() < prefetchNextAttemptAtMs) return
        val snapshot = _state.value
        val queue = snapshot.queue
        if (queue.size <= 1) return
        val current = snapshot.currentIndex
        val forced = forcedNextIndex?.takeIf { it in queue.indices && it == current + 1 }
        val targetIndex = when {
            forced != null -> forced
            snapshot.mode == PlayMode.LIST_LOOP -> (current + 1) % queue.size
            else -> return
        }
        if (targetIndex == current) return
        val track = queue.getOrNull(targetIndex) ?: return
        if (track.isLocal || track.hash.isBlank()) return
        if (
            prefetchFailedTrackId == track.id &&
            prefetchFailureCount >= PlaybackErrorPolicy.MAX_PREFETCH_FAILURES
        ) {
            return
        }
        val quality = snapshot.qualityOverride ?: snapshot.quality
        val effect = snapshot.audioEffect
        val version = queueVersion
        val currentId = snapshot.current?.id
        val myGeneration = generation
        prefetchingTrackId = track.id
        prefetchJob = scope.launch {
            try {
                val lease = withContext(Dispatchers.IO) { resolveTrack(track, quality, effect) }
                if (
                    myGeneration == generation &&
                    version == queueVersion &&
                    _state.value.current?.id == currentId &&
                    _state.value.quality == quality &&
                    _state.value.audioEffect == effect
                ) {
                    prefetchedTrackId = track.id
                    prefetchedQuality = quality
                    prefetchedEffect = effect
                    prefetchedLease = lease
                    prefetchedAtMs = SystemClock.elapsedRealtime()
                    prefetchFailureCount = 0
                    prefetchFailedTrackId = null
                    prefetchNextAttemptAtMs = 0L
                    Log.i(TAG, "prefetched next title=${track.title}")
                }
            } catch (expired: KugouAuthExpiredException) {
                auth?.onAuthExpired()
                diagnostics.record(
                    "prefetch",
                    "AUTH_EXPIRED",
                    "prefetch session expired",
                    _state.value.current,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                // 预解析失败不打扰当前播放；真正切歌时会再解析并走正常失败路径。
                val failure = PlaybackErrorPolicy.classify(error, networkAvailable, track.isLocal)
                prefetchFailureCount++
                prefetchFailedTrackId = track.id
                prefetchNextAttemptAtMs = SystemClock.elapsedRealtime() +
                    PlaybackErrorPolicy.prefetchRetryDelayMs(prefetchFailureCount)
                diagnostics.record(
                    "prefetch",
                    failure.diagnosticCode,
                    "prefetch failed attempt=$prefetchFailureCount/" +
                        "${PlaybackErrorPolicy.MAX_PREFETCH_FAILURES}; " +
                        "current playback continues",
                    track,
                )
            } finally {
                if (prefetchingTrackId == track.id) prefetchingTrackId = null
            }
        }
    }

    companion object {
        private const val MAX_RECENT = 100
        private const val MAX_AUTO_FAILURES = 3
        private const val MAX_SHUFFLE_HISTORY = 100
        private const val PREFETCH_AFTER_MS = 8_000L
        private const val STABLE_POSITION_MS = 3_000L
        private const val PREFETCH_TTL_MS = 10 * 60 * 1000L
        private const val EQ_APPLY_DEBOUNCE_MS = 60L
        private const val DUCK_VOLUME = 0.25f
        private const val AUDIO_FOCUS_UNAVAILABLE = "其他应用正在使用音频，暂时无法播放"
        private const val LOCAL_UNAVAILABLE_MESSAGE =
            "本地文件不可用：文件可能已删除，或 SAF 授权已失效，请重新导入"
        private const val TAG = "YanPlayback"

        private fun redactMpvLog(text: String?): String {
            val raw = text ?: return ""
            return Regex("https?://\\S+").replace(raw, "<url>").take(500)
        }

    private fun leaseLabel(lease: StreamLease, track: Track): String {
        if (track.isLocal) return "本地文件"
        val base = lease.quality.label
        val label = if (lease.bitRate > 0) "$base · ${lease.bitRate / 1000} kbps" else base
        val withEffect = if (lease.audioEffect != AudioEffect.NONE) {
            "$label · 音效:${lease.audioEffect.label}"
        } else {
            label
        }
        return if (lease.isTrialHint) "$withEffect · 试听片段" else withEffect
    }

        private fun audioParamsLabel(params: AudioParams): String {
            val kind = if (params.isLossless) "无损" else "有损"
            return "$kind · ${params.codec.uppercase()} · ${params.samplerate} Hz"
        }
    }
}

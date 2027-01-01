package com.yanmusic.engine.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FmUiState(
    val mode: String = "normal",
    val songPoolId: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val preview: List<Track> = emptyList(),
)

/**
 * 私人 FM 的状态与动作：
 * - 未播放时加载预览，点击播放后把预览交给 PlaybackManager.startFm，由播放层在队列末尾
 *   通过同一控制器的 loader 继续取下一批真实推荐；
 * - 模式（红心/小众/速览）与歌池（口味/风格/探索）改变会重新请求预览，播放中则重新开始；
 * - 不喜欢会向上游发 action=garbage 反馈并跳到下一首；失败不伪造成功。
 */
class PersonalFmController(
    private val auth: AuthManager,
    private val player: PlaybackManager,
) {
    private val client = KugouClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(FmUiState())
    val state: StateFlow<FmUiState> = _state.asStateFlow()

    private var previewJob: Job? = null
    private var previewGeneration = 0L

    /** 账号切换/退出时由界面调用：丢弃旧账号预览并取消在途请求。 */
    fun onSessionChanged() {
        previewGeneration++
        previewJob?.cancel()
        previewJob = null
        _state.update { it.copy(preview = emptyList(), loading = false, error = null) }
    }

    fun loadPreview(force: Boolean = false, restartIfActive: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.loading || (current.preview.isNotEmpty() && !force)) return
        val generation = ++previewGeneration
        previewJob?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        previewJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val tracks = client.personalFm(
                    device = device,
                    session = session,
                    mode = _state.value.mode,
                    songPoolId = _state.value.songPoolId,
                    action = "play",
                )
                if (generation != previewGeneration) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        preview = tracks,
                        error = if (tracks.isEmpty()) "暂时没有可播放的推荐内容" else null,
                    )
                }
                if (tracks.isNotEmpty() && restartIfActive && player.isFmActive()) {
                    player.startFm(tracks) { anchor -> fetchBatch(anchor) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == previewGeneration) {
                    _state.update {
                        it.copy(loading = false, error = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != previewGeneration) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        error = error.message ?: "私人 FM 加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun setMode(mode: String) {
        if (mode != "normal" && mode != "small" && mode != "peak") return
        val current = _state.value
        if (current.mode == mode || current.loading) return
        _state.update { it.copy(mode = mode, preview = emptyList(), error = null) }
        loadPreview(force = true, restartIfActive = player.isFmActive())
    }

    fun setSongPool(poolId: Int) {
        if (poolId !in 0..2) return
        val current = _state.value
        if (current.songPoolId == poolId || current.loading) return
        _state.update { it.copy(songPoolId = poolId, preview = emptyList(), error = null) }
        loadPreview(force = true, restartIfActive = player.isFmActive())
    }

    /** 播放/暂停：未进入 FM 会话时用当前预览开始；已进入时切换播放状态。 */
    fun playOrPause() {
        if (player.isFmActive()) {
            player.userTogglePlayback()
            return
        }
        val tracks = _state.value.preview
        if (tracks.isEmpty()) return
        player.startFm(tracks) { anchor -> fetchBatch(anchor) }
    }

    /** 从预览中的某一首开始 FM：该曲排在最前，其余预览保持原顺序。 */
    fun playFrom(track: Track) {
        val preview = _state.value.preview
        if (preview.isEmpty()) return
        val ordered = listOf(track) + preview.filter { it.id != track.id }
        player.startFm(ordered) { anchor -> fetchBatch(anchor) }
    }

    /** 不喜欢：向上游发垃圾反馈后跳到下一首；未播放时仅从预览中移除该项。 */
    fun dislike() {
        if (!player.isFmActive()) {
            _state.update { state ->
                if (state.preview.size > 1) state.copy(preview = state.preview.drop(1)) else state
            }
            return
        }
        val snapshot = player.state.value
        val current = snapshot.current ?: return
        val index = snapshot.currentIndex
        val session = auth.sessionSnapshot()
        if (session != null) {
            val mode = _state.value.mode
            val pool = _state.value.songPoolId
            val playtime = (snapshot.positionMs / 1000L).coerceAtLeast(0L)
            scope.launch {
                runCatching {
                    val device = auth.ensureDeviceRegistered()
                    client.personalFm(
                        device = device,
                        session = session,
                        mode = mode,
                        songPoolId = pool,
                        action = "garbage",
                        hash = current.hash,
                        songId = current.albumAudioId.takeIf { it.isNotBlank() },
                        playtime = playtime,
                    )
                }
            }
        }
        if (index >= snapshot.queue.lastIndex) {
            player.userNext()
        } else {
            player.removeFromQueue(index)
        }
    }

    private suspend fun fetchBatch(anchor: Track?): List<Track> {
        val session = auth.sessionSnapshot() ?: throw KugouException("登录已失效，请重新登录")
        return try {
            val device = auth.ensureDeviceRegistered()
            client.personalFm(
                device = device,
                session = session,
                mode = _state.value.mode,
                songPoolId = _state.value.songPoolId,
                action = "play",
                hash = anchor?.hash,
                songId = anchor?.albumAudioId?.takeIf { it.isNotBlank() },
                playtime = 0L,
                isOverplay = false,
                remainSongCount = 0,
            )
        } catch (expired: KugouAuthExpiredException) {
            auth.onAuthExpired()
            throw KugouException("登录已失效，请重新登录")
        }
    }

    companion object {
        fun modeTitle(mode: String): String = when (mode) {
            "small" -> "小众 Radio"
            "peak" -> "速览 Radio"
            else -> "红心 Radio"
        }

        fun modeShortLabel(mode: String): String = when (mode) {
            "small" -> "小众"
            "peak" -> "速览"
            else -> "红心"
        }

        fun poolLabel(poolId: Int): String = when (poolId) {
            1 -> "根据风格"
            2 -> "探索"
            else -> "根据口味"
        }
    }
}

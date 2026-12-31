package com.yanmusic.engine.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ListenTogetherUiState(
    val roomsLoading: Boolean = false,
    val roomsLoaded: Boolean = false,
    val roomsError: String? = null,
    val rooms: List<ListenTogetherRoom> = emptyList(),
    val roomsTotal: Int = 0,
    val roomsEnded: Boolean = false,
    val roomsNotice: String = "",
    val roomsPage: Int = 0,
    val loadingMore: Boolean = false,
    val joiningRoomId: String? = null,
    val creating: Boolean = false,
    val activeRoom: ListenTogetherRoom? = null,
    val roomLoading: Boolean = false,
    val members: List<ListenTogetherMember> = emptyList(),
    val membersLoading: Boolean = false,
    val remotePlayback: ListenTogetherRemotePlayback? = null,
    val listVersion: String = "",
    val roomSongs: List<ListenTogetherSong> = emptyList(),
    val playlistLoading: Boolean = false,
    val playlistError: String? = null,
    val syncing: Boolean = false,
    val leaving: Boolean = false,
    val sessionError: String? = null,
    val message: String? = null,
) {
    val roomsHasMore: Boolean
        get() = roomsLoaded && !roomsEnded && !roomsLoading && !loadingMore &&
            (roomsTotal <= 0 || rooms.size < roomsTotal)
}

/**
 * 一起听（众乐房 roomType=0）状态机：房间列表/分页、创建（用当前播放队列初始化）、
 * 按 ID 加入、会话恢复、详情/成员/远端播放刷新、5s 同步轮询、55s 心跳、离开与房主结束。
 * 只驱动协议和 UI 状态；本轮不接管本地播放器（房间歌曲的播放与同步尚未接入）。
 */
class ListenTogetherManager(
    private val auth: AuthManager,
    private val client: KugouClient = KugouClient(),
    private val playback: PlaybackManager? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(ListenTogetherUiState())
    val state: StateFlow<ListenTogetherUiState> = _state.asStateFlow()

    private var lastUserId: Long? = null
    private var roomsJob: Job? = null
    private var actionJob: Job? = null
    private var pollJob: Job? = null
    private var heartbeatJob: Job? = null
    private var resumeJob: Job? = null
    private var roomsGeneration = 0L
    private var sessionGeneration = 0L
    private var screenActive = false

    fun onSession(userId: Long?) {
        if (lastUserId == userId) return
        lastUserId = userId
        roomsGeneration++
        sessionGeneration++
        roomsJob?.cancel()
        actionJob?.cancel()
        stopTimers()
        roomsJob = null
        actionJob = null
        _state.value = ListenTogetherUiState()
    }

    /** 页面进入/离开组合时调用；离开只停止定时刷新，不自动离开服务端房间。 */
    fun setScreenActive(active: Boolean) {
        if (screenActive == active) return
        screenActive = active
        if (!active) {
            stopTimers()
            return
        }
        val room = _state.value.activeRoom ?: return
        val session = auth.sessionSnapshot() ?: return
        val generation = ++sessionGeneration
        stopTimers()
        resumeJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                startTimers(device, session, room.id, generation)
                refreshSessionInternal(device, session, generation, includeSummary = true, showSyncing = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (generation == sessionGeneration) {
                    _state.update {
                        it.copy(
                            syncing = false,
                            sessionError = error.message ?: "一起听房间状态刷新失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    fun loadRooms(force: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.roomsLoading || current.loadingMore || (current.roomsLoaded && !force)) return
        val generation = ++roomsGeneration
        roomsJob?.cancel()
        _state.update { it.copy(roomsLoading = true, roomsError = null, message = null) }
        roomsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.listenTogetherRooms(device, session, 1, ROOM_PAGE_SIZE)
                if (generation != roomsGeneration) return@launch
                _state.update {
                    it.copy(
                        roomsLoading = false,
                        roomsLoaded = true,
                        rooms = page.rooms,
                        roomsTotal = page.total,
                        roomsEnded = page.ended || page.rooms.size < ROOM_PAGE_SIZE,
                        roomsNotice = page.notice,
                        roomsPage = 1,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == roomsGeneration) {
                    _state.update {
                        it.copy(roomsLoading = false, roomsError = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != roomsGeneration) return@launch
                _state.update {
                    it.copy(
                        roomsLoading = false,
                        roomsError = error.message ?: "一起听房间加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun loadMoreRooms() {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.roomsLoading || current.loadingMore || current.roomsEnded || current.activeRoom != null) return
        val nextPage = current.roomsPage + 1
        val generation = roomsGeneration
        _state.update { it.copy(loadingMore = true, roomsError = null) }
        roomsJob?.cancel()
        roomsJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val page = client.listenTogetherRooms(device, session, nextPage, ROOM_PAGE_SIZE)
                if (generation != roomsGeneration) return@launch
                _state.update { state ->
                    val seen = state.rooms.map { it.id }.toMutableSet()
                    val merged = state.rooms + page.rooms.filter { seen.add(it.id) }
                    state.copy(
                        rooms = merged,
                        roomsTotal = page.total,
                        roomsEnded = page.ended || page.rooms.size < ROOM_PAGE_SIZE,
                        roomsNotice = page.notice,
                        roomsPage = nextPage,
                        loadingMore = false,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == roomsGeneration) {
                    _state.update { it.copy(loadingMore = false, roomsError = "登录已失效，请重新登录") }
                }
            } catch (error: Throwable) {
                if (generation != roomsGeneration) return@launch
                _state.update {
                    it.copy(
                        loadingMore = false,
                        roomsError = error.message ?: "加载更多一起听房间失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun createRoom(
        name: String,
        privacy: Int = 1,
        capacity: Int = 5,
        audios: List<ListenTogetherAudioRef>,
    ) {
        val session = auth.sessionSnapshot()
        if (session == null) {
            _state.update { it.copy(roomsError = "请先登录后再创建一起听房间") }
            return
        }
        val current = _state.value
        if (current.creating || current.joiningRoomId != null || current.leaving) return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(roomsError = "请填写房间名称") }
            return
        }
        if (audios.isEmpty()) {
            _state.update { it.copy(roomsError = "当前没有可用的歌曲，请先播放歌曲再创建房间") }
            return
        }
        val generation = sessionGeneration
        _state.update {
            it.copy(creating = true, roomsError = null, sessionError = null, message = null)
        }
        actionJob?.cancel()
        actionJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val existing = runCatching { client.listenTogetherStatus(device, session) }
                    .getOrElse {
                        if (it is CancellationException) throw it
                        ""
                    }
                if (existing.isNotBlank()) {
                    val detail = client.listenTogetherRoomDetail(device, session, existing)
                    _state.update { it.copy(creating = false) }
                    enterRoom(detail, device, session, "已恢复到当前未结束的一起听房间")
                    return@launch
                }
                val roomId = client.listenTogetherCreateRoom(device, session, trimmed, privacy, capacity)
                client.listenTogetherInitializeRoom(device, session, roomId, audios)
                val detail = runCatching { client.listenTogetherRoomDetail(device, session, roomId) }
                    .getOrNull()
                    ?: ListenTogetherRoom(
                        id = roomId,
                        name = trimmed,
                        ownerId = session.userId.toString(),
                        ownerName = "我",
                        roomType = 0,
                    )
                _state.update { it.copy(creating = false) }
                enterRoom(detail, device, session, "已创建并加入「$trimmed」")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) {
                    _state.update {
                        it.copy(creating = false, roomsError = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != sessionGeneration) return@launch
                _state.update {
                    it.copy(
                        creating = false,
                        roomsError = error.message ?: "创建一起听房间失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun joinRoom(room: ListenTogetherRoom) {
        startJoin(room.id, room)
    }

    fun joinRoomById(roomId: String) {
        val id = roomId.trim()
        if (id.isEmpty()) {
            _state.update { it.copy(roomsError = "请输入房间号") }
            return
        }
        startJoin(id, null)
    }

    private fun startJoin(roomId: String, initialRoom: ListenTogetherRoom?) {
        val session = auth.sessionSnapshot()
        if (session == null) {
            _state.update { it.copy(roomsError = "请先登录后再加入一起听房间") }
            return
        }
        val current = _state.value
        if (current.joiningRoomId != null || current.creating || current.leaving || current.activeRoom != null) return
        val generation = sessionGeneration
        _state.update {
            it.copy(joiningRoomId = roomId, roomsError = null, sessionError = null, message = null)
        }
        actionJob?.cancel()
        actionJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val existing = runCatching { client.listenTogetherStatus(device, session) }
                    .getOrElse {
                        if (it is CancellationException) throw it
                        ""
                    }
                if (existing.isNotBlank() && existing != roomId) {
                    val detail = client.listenTogetherRoomDetail(device, session, existing)
                    _state.update { it.copy(joiningRoomId = null) }
                    enterRoom(detail, device, session, "已恢复到当前未结束的一起听房间")
                    return@launch
                }
                val target = if (existing == roomId) {
                    initialRoom ?: client.listenTogetherRoomDetail(device, session, roomId)
                } else {
                    val detail = initialRoom ?: client.listenTogetherRoomDetail(device, session, roomId)
                    try {
                        client.listenTogetherJoinRoom(device, session, roomId)
                    } catch (error: Throwable) {
                        if (error is KugouException && error.upstreamCode == 20006) {
                            val recovered = runCatching {
                                client.listenTogetherStatus(device, session)
                            }.getOrNull().orEmpty()
                            if (recovered.isNotBlank()) {
                                val recoveredDetail =
                                    client.listenTogetherRoomDetail(device, session, recovered)
                                _state.update { it.copy(joiningRoomId = null) }
                                enterRoom(
                                    recoveredDetail,
                                    device,
                                    session,
                                    "已恢复到当前未结束的一起听房间",
                                )
                                return@launch
                            }
                        }
                        throw error
                    }
                    detail
                }
                _state.update { it.copy(joiningRoomId = null) }
                enterRoom(
                    target,
                    device,
                    session,
                    if (existing == roomId) "已回到「${target.name}」" else "已加入「${target.name}」",
                )
                return@launch
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) {
                    _state.update {
                        it.copy(joiningRoomId = null, roomsError = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != sessionGeneration) return@launch
                _state.update {
                    it.copy(
                        joiningRoomId = null,
                        roomsError = error.message ?: "加入一起听房间失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun refreshSession() {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        val room = current.activeRoom ?: return
        if (current.syncing || current.leaving) return
        val generation = sessionGeneration
        _state.update { it.copy(syncing = true, sessionError = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                refreshSessionInternal(device, session, generation, includeSummary = true, showSyncing = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (generation == sessionGeneration) {
                    _state.update {
                        it.copy(
                            syncing = false,
                            sessionError = error.message ?: "一起听房间状态刷新失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    fun leaveRoom() {
        val room = _state.value.activeRoom ?: return
        if (_state.value.leaving) return
        val session = auth.sessionSnapshot()
        if (session == null) {
            clearLocalSession("已离开一起听房间")
            return
        }
        val generation = sessionGeneration
        _state.update { it.copy(leaving = true, sessionError = null, message = null) }
        actionJob?.cancel()
        actionJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherLeaveRoom(device, session, room.id)
                if (generation == sessionGeneration) clearLocalSession("已离开一起听房间")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (generation != sessionGeneration) return@launch
                if (isRoomGone(error)) {
                    clearLocalSession("房间已解散或不存在")
                } else {
                    _state.update {
                        it.copy(
                            leaving = false,
                            sessionError = error.message ?: "离开一起听房间失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    fun dismissRoom() {
        val room = _state.value.activeRoom ?: return
        if (_state.value.leaving) return
        val session = auth.sessionSnapshot()
        if (session == null) {
            clearLocalSession("已结束一起听房间")
            return
        }
        val generation = sessionGeneration
        _state.update { it.copy(leaving = true, sessionError = null, message = null) }
        actionJob?.cancel()
        actionJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherDismissRoom(device, session, room.id)
                if (generation == sessionGeneration) clearLocalSession("已结束一起听房间")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (generation != sessionGeneration) return@launch
                if (isRoomGone(error)) {
                    clearLocalSession("房间已解散或不存在")
                } else {
                    _state.update {
                        it.copy(
                            leaving = false,
                            sessionError = error.message ?: "结束一起听房间失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearErrors() {
        _state.update { it.copy(roomsError = null, sessionError = null) }
    }

    /**
     * 本机播放房间歌单中的一首歌（只走房间授权取链，从 0 开始播放整份已加载歌单）。
     * 这是显式的手动试听：不会把播放/暂停/进度/切歌回传房间，也不会自动跟随远端播放；
     * 房间同步控制仍需后续实现，界面文案明确标注。
     */
    fun playRoomSong(song: ListenTogetherSong) {
        val target = playback
        if (target == null) {
            _state.update { it.copy(playlistError = "播放器暂不可用，无法播放房间歌曲") }
            return
        }
        val songs = _state.value.roomSongs
        val index = songs.indexOfFirst { it.track.id == song.track.id }
        if (index < 0) return
        target.playQueue(songs.map { it.track }, index)
        _state.update { it.copy(message = "已在本机播放房间歌曲（不参与房间同步）") }
    }

    private suspend fun enterRoom(
        room: ListenTogetherRoom,
        device: KugouDevice,
        session: KugouSession,
        message: String,
    ) {
        stopTimers()
        val generation = ++sessionGeneration
        _state.update {
            it.copy(
                activeRoom = room,
                roomLoading = true,
                members = emptyList(),
                membersLoading = true,
                remotePlayback = null,
                listVersion = "",
                roomSongs = emptyList(),
                playlistLoading = true,
                playlistError = null,
                syncing = false,
                leaving = false,
                creating = false,
                joiningRoomId = null,
                sessionError = null,
                message = message,
            )
        }
        startTimers(device, session, room.id, generation)
        refreshSessionInternal(
            device = device,
            session = session,
            generation = generation,
            includeSummary = true,
            showSyncing = false,
        )
    }

    private fun startTimers(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        generation: Long,
    ) {
        pollJob?.cancel()
        heartbeatJob?.cancel()
        pollJob = null
        heartbeatJob = null
        if (!screenActive) return
        pollJob = scope.launch {
            var tick = 2
            while (isActive && generation == sessionGeneration) {
                delay(POLL_INTERVAL_MS)
                if (!isActive || generation != sessionGeneration) break
                tick++
                refreshSessionInternal(
                    device = device,
                    session = session,
                    generation = generation,
                    includeSummary = tick % SUMMARY_EVERY == 0,
                    showSyncing = false,
                )
            }
        }
        heartbeatJob = scope.launch {
            while (isActive && generation == sessionGeneration) {
                delay(HEARTBEAT_INTERVAL_MS)
                if (!isActive || generation != sessionGeneration) break
                try {
                    client.listenTogetherHeartbeat(device, session, roomId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (expired: KugouAuthExpiredException) {
                    auth.onAuthExpired()
                    if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
                    return@launch
                } catch (error: Throwable) {
                    if (generation != sessionGeneration) return@launch
                    if (isRoomGone(error)) {
                        clearLocalSession("房间已解散或不存在")
                        return@launch
                    }
                    _state.update {
                        it.copy(sessionError = error.message ?: "一起听房间心跳失败，请稍后重试")
                    }
                }
            }
        }
    }

    private fun stopTimers() {
        pollJob?.cancel()
        heartbeatJob?.cancel()
        resumeJob?.cancel()
        pollJob = null
        heartbeatJob = null
        resumeJob = null
    }

    private suspend fun refreshSessionInternal(
        device: KugouDevice,
        session: KugouSession,
        generation: Long,
        includeSummary: Boolean,
        showSyncing: Boolean,
    ) {
        val room = _state.value.activeRoom ?: return
        if (generation != sessionGeneration) return
        if (showSyncing) _state.update { it.copy(syncing = true) }
        try {
            val previousListVersion = _state.value.listVersion
            val hadSongs = _state.value.roomSongs.isNotEmpty()
            if (includeSummary) {
                val detail = client.listenTogetherRoomDetail(device, session, room.id)
                if (generation != sessionGeneration) return
                val members = client.listenTogetherMembers(device, session, room.id)
                if (generation != sessionGeneration) return
                _state.update {
                    it.copy(activeRoom = detail, members = members, membersLoading = false)
                }
            }
            val sync = client.listenTogetherSyncPlayer(device, session, room.id)
            if (generation != sessionGeneration) return
            _state.update {
                it.copy(
                    remotePlayback = sync.playback,
                    listVersion = sync.listVersion,
                    roomSongs = if (it.roomSongs.isEmpty() && sync.songs.isNotEmpty()) {
                        sync.songs
                    } else {
                        it.roomSongs
                    },
                    roomLoading = false,
                    membersLoading = false,
                    syncing = false,
                    sessionError = null,
                )
            }
            if (previousListVersion != sync.listVersion || (includeSummary && !hadSongs)) {
                loadRoomPlaylistInternal(device, session, generation, room.id)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (expired: KugouAuthExpiredException) {
            auth.onAuthExpired()
            if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
        } catch (error: Throwable) {
            if (generation != sessionGeneration) return
            if (isRoomGone(error)) {
                clearLocalSession("房间已解散或不存在")
            } else {
                _state.update {
                    it.copy(
                        roomLoading = false,
                        membersLoading = false,
                        playlistLoading = false,
                        syncing = false,
                        sessionError = error.message ?: "一起听房间状态刷新失败，请稍后重试",
                    )
                }
            }
        }
    }

    private fun clearLocalSession(message: String?) {
        sessionGeneration++
        stopTimers()
        _state.update {
            it.copy(
                activeRoom = null,
                roomLoading = false,
                members = emptyList(),
                membersLoading = false,
                remotePlayback = null,
                listVersion = "",
                roomSongs = emptyList(),
                playlistLoading = false,
                playlistError = null,
                syncing = false,
                leaving = false,
                joiningRoomId = null,
                creating = false,
                sessionError = null,
                message = message,
            )
        }
    }

    private fun isRoomGone(error: Throwable): Boolean {
        val code = (error as? KugouException)?.upstreamCode
        if (code == 20005 || code == 55006) return true
        val message = error.message.orEmpty()
        return message == "房间不存在或已解散" ||
            message.contains("房间不存在") ||
            message.contains("群组已解散") ||
            message.contains("房间已解散")
    }

    private suspend fun loadRoomPlaylistInternal(
        device: KugouDevice,
        session: KugouSession,
        generation: Long,
        roomId: String,
    ) {
        if (generation != sessionGeneration) return
        _state.update { it.copy(playlistLoading = true, playlistError = null) }
        try {
            val songs = client.listenTogetherPlaylist(device, session, roomId, 50)
            if (generation != sessionGeneration) return
            _state.update {
                it.copy(
                    roomSongs = songs,
                    playlistLoading = false,
                    playlistError = null,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (expired: KugouAuthExpiredException) {
            auth.onAuthExpired()
            if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
        } catch (error: Throwable) {
            if (generation != sessionGeneration) return
            if (isRoomGone(error)) {
                clearLocalSession("房间已解散或不存在")
            } else {
                _state.update {
                    it.copy(
                        playlistLoading = false,
                        playlistError = error.message ?: "房间歌单加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    private companion object {
        const val ROOM_PAGE_SIZE = 20
        const val POLL_INTERVAL_MS = 5_000L
        const val SUMMARY_EVERY = 3
        const val HEARTBEAT_INTERVAL_MS = 55_000L
    }
}

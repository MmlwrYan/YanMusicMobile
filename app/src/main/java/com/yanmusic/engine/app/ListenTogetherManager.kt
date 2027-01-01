package com.yanmusic.engine.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 一起听房间列表范围：发现房间（推荐列表）/ 我的房间（历史 + 当前会话，仅房主本人）。 */
enum class ListenTogetherRoomScope { DISCOVER, MINE }

data class ListenTogetherUiState(
    val roomScope: ListenTogetherRoomScope = ListenTogetherRoomScope.DISCOVER,
    val roomsLoading: Boolean = false,
    val roomsLoaded: Boolean = false,
    val roomsError: String? = null,
    val rooms: List<ListenTogetherRoom> = emptyList(),
    val roomsTotal: Int = 0,
    val roomsEnded: Boolean = false,
    val roomsNotice: String = "",
    val roomsPage: Int = 0,
    val loadingMore: Boolean = false,
    /** 我的房间：来自房间历史并逐个校验仍有效，仅保留当前用户为房主的房间。 */
    val ownedRooms: List<ListenTogetherRoom> = emptyList(),
    val ownedLoading: Boolean = false,
    val ownedLoaded: Boolean = false,
    val ownedError: String? = null,
    /** 正在结束的我的房间 id（列表行）。 */
    val dismissingRoomId: String? = null,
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
    val messages: List<ListenTogetherMessage> = emptyList(),
    val messagesLoading: Boolean = false,
    val messagesError: String? = null,
    val sendingMessage: Boolean = false,
    /** 房主正在切换聊天开关。 */
    val updatingChat: Boolean = false,
    val songOrders: List<ListenTogetherSongOrder> = emptyList(),
    val songOrdersLoading: Boolean = false,
    val songOrdersError: String? = null,
    /** 正在请求点歌的曲目 hash（空表示无请求在途）。 */
    val orderingHash: String? = null,
    /** 房主正在处理的点歌请求 id（加入歌单/忽略）。 */
    val handlingOrderId: String? = null,
    val followRoomPlayback: Boolean = true,
    val controlling: Boolean = false,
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
 * 跟随开启时把远端播放/暂停/切歌/进度应用到本机播放器，并把本机用户对房间歌曲的
 * 播放/暂停/seek/切歌回传房间（回传后的保护窗口内不应用在途旧快照）；关闭跟随或手动
 * 播放房间歌曲后不回传。房间歌曲使用 room: 授权取链。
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
    private var ownedJob: Job? = null
    private var actionJob: Job? = null
    private var pollJob: Job? = null
    private var heartbeatJob: Job? = null
    private var resumeJob: Job? = null
    private var controlJob: Job? = null
    private var roomsGeneration = 0L
    private var ownedGeneration = 0L
    private var sessionGeneration = 0L
    private var screenActive = false
    private var localForwardJob: Job? = null

    /**
     * 本机控制回传房间后的保护窗口：在窗口内忽略远端快照对播放器的自动应用，
     * 避免刚发出的本机操作被尚在途中的旧轮询结果覆盖；窗口过后重新以房间状态为准。
     */
    private var localGraceUntilMs = 0L

    init {
        playback?.onLocalUserAction = { action -> forwardLocalUserAction(action) }
    }

    fun onSession(userId: Long?) {
        if (lastUserId == userId) return
        lastUserId = userId
        roomsGeneration++
        ownedGeneration++
        sessionGeneration++
        roomsJob?.cancel()
        ownedJob?.cancel()
        actionJob?.cancel()
        localForwardJob?.cancel()
        localForwardJob = null
        localGraceUntilMs = 0L
        stopTimers()
        roomsJob = null
        ownedJob = null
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

    /** 切换“发现房间 / 我的房间”；首次进入“我的房间”或强制刷新时重新读取历史。 */
    fun selectRoomScope(scope: ListenTogetherRoomScope) {
        val current = _state.value
        if (current.roomScope == scope) return
        _state.update { it.copy(roomScope = scope, roomsError = null, ownedError = null, message = null) }
        when (scope) {
            ListenTogetherRoomScope.DISCOVER -> if (!_state.value.roomsLoaded) loadRooms()
            ListenTogetherRoomScope.MINE -> loadOwnedRooms(force = !_state.value.ownedLoaded)
        }
    }

    /**
     * “我的房间”：按桌面语义读取 `/youth/v1/genting/history`，逐个校验房间仍有效（详情不关闭、
     * 非已解散错误），仅保留当前用户为房主的房间；最多 20 间，详情并发 5 路。
     */
    fun loadOwnedRooms(force: Boolean = false) {
        val session = auth.sessionSnapshot() ?: return
        val current = _state.value
        if (current.ownedLoading || (current.ownedLoaded && !force)) return
        val generation = ++ownedGeneration
        ownedJob?.cancel()
        _state.update { it.copy(ownedLoading = true, ownedError = null, message = null) }
        ownedJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                val history = client.listenTogetherRoomHistory(device, session, 0L)
                if (generation != ownedGeneration) return@launch
                val candidates = history.filter { it.roomType == 0 && it.id.isNotBlank() }
                    .distinctBy { it.id }
                    .take(OWNED_ROOM_LIMIT)
                val resolved = coroutineScope {
                    candidates.chunked(OWNED_DETAIL_PARALLELISM).flatMap { chunk ->
                        chunk.map { room ->
                            async {
                                try {
                                    val detail = client.listenTogetherRoomDetail(device, session, room.id)
                                    if (detail.closed) null else detail
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (expired: KugouAuthExpiredException) {
                                    throw expired
                                } catch (error: Throwable) {
                                    // 已解散/不存在直接剔除；其他错误保留历史条目，稍后仍可重试。
                                    if (isRoomGone(error)) null else room
                                }
                            }
                        }.awaitAll()
                    }
                }
                if (generation != ownedGeneration) return@launch
                val owned = resolved.filterNotNull()
                    .filter { ListenTogetherProtocol.isOwner(it, session.userId) }
                    .distinctBy { it.id }
                    .take(OWNED_ROOM_LIMIT)
                _state.update { it.copy(ownedLoading = false, ownedLoaded = true, ownedRooms = owned) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == ownedGeneration) {
                    _state.update {
                        it.copy(ownedLoading = false, ownedError = "登录已失效，请重新登录")
                    }
                }
            } catch (error: Throwable) {
                if (generation != ownedGeneration) return@launch
                _state.update {
                    it.copy(
                        ownedLoading = false,
                        ownedError = error.message ?: "我的房间加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    /** 在我的房间列表中结束某个房间（房主操作）：成功后从列表与发现列表中移除。 */
    fun dismissOwnedRoom(roomId: String) {
        if (roomId.isBlank() || _state.value.dismissingRoomId != null) return
        val session = auth.sessionSnapshot() ?: return
        val generation = sessionGeneration
        _state.update { it.copy(dismissingRoomId = roomId, ownedError = null, message = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherDismissRoom(device, session, roomId)
                if (generation != sessionGeneration) return@launch
                if (_state.value.activeRoom?.id == roomId) {
                    clearLocalSession("已结束一起听房间")
                    _state.update { state ->
                        state.copy(
                            dismissingRoomId = null,
                            ownedRooms = state.ownedRooms.filterNot { it.id == roomId },
                            rooms = state.rooms.filterNot { it.id == roomId },
                        )
                    }
                } else {
                    _state.update { state ->
                        state.copy(
                            dismissingRoomId = null,
                            ownedRooms = state.ownedRooms.filterNot { it.id == roomId },
                            rooms = state.rooms.filterNot { it.id == roomId },
                            message = "已结束一起听房间",
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) {
                    _state.update { it.copy(dismissingRoomId = null, ownedError = "登录已失效，请重新登录") }
                }
            } catch (error: Throwable) {
                if (generation != sessionGeneration) return@launch
                if (isRoomGone(error)) {
                    _state.update { state ->
                        state.copy(
                            dismissingRoomId = null,
                            ownedRooms = state.ownedRooms.filterNot { it.id == roomId },
                            rooms = state.rooms.filterNot { it.id == roomId },
                            message = "房间已解散或不存在",
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            dismissingRoomId = null,
                            ownedError = error.message ?: "结束一起听房间失败，请稍后重试",
                        )
                    }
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
     * 发送房间聊天消息（最多 200 字）：成功后立即重拉历史把服务端消息与会话合并展示；
     * 网络/业务失败保留输入由界面提示，不伪造已发送。
     */
    fun sendMessage(text: String) {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        val trimmed = text.trim().take(ListenTogetherProtocol.MAX_CHAT_LENGTH)
        if (trimmed.isEmpty()) return
        if (_state.value.sendingMessage) return
        if (!room.allowChat) {
            _state.update { it.copy(sessionError = "当前房间已关闭聊天") }
            return
        }
        val generation = sessionGeneration
        _state.update { it.copy(sendingMessage = true, sessionError = null, message = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherChatSend(
                    device = device,
                    session = session,
                    roomId = room.id,
                    message = trimmed,
                    nickname = session.nickname,
                    avatarUrl = session.avatarUrl,
                )
                if (generation != sessionGeneration) return@launch
                _state.update { it.copy(sendingMessage = false, message = "消息已发送") }
                loadMessagesInternal(device, session, generation, room.id)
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
                            sendingMessage = false,
                            sessionError = error.message ?: "发送聊天消息失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    /** 重新加载聊天/系统消息历史（需要登录与已进入房间）。 */
    fun refreshMessages() {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        val generation = sessionGeneration
        _state.update { it.copy(messagesLoading = true, messagesError = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                loadMessagesInternal(device, session, generation, room.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (generation == sessionGeneration) {
                    _state.update {
                        it.copy(messagesLoading = false, messagesError = error.message ?: "聊天消息加载失败")
                    }
                }
            }
        }
    }

    /**
     * 房主切换房间聊天开关：仅房主、当前房间已有不同状态时调用；成功后乐观更新
     * `allowChat` 并追加本地系统消息（与桌面一致），失败保留原状态并提示。
     */
    fun setChatEnabled(enabled: Boolean) {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        if (_state.value.updatingChat) return
        if (!ListenTogetherProtocol.isOwner(room, session.userId)) {
            _state.update { it.copy(sessionError = "只有众乐房房主可以修改聊天设置") }
            return
        }
        if (room.allowChat == enabled) return
        val generation = sessionGeneration
        _state.update { it.copy(updatingChat = true, sessionError = null, message = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherUpdateChat(device, session, room.id, enabled)
                if (generation != sessionGeneration) return@launch
                val now = System.currentTimeMillis()
                _state.update { state ->
                    val current = state.activeRoom ?: return@update state
                    state.copy(
                        updatingChat = false,
                        activeRoom = current.copy(allowChat = enabled),
                        messages = (state.messages + ListenTogetherProtocol.chatSwitchMessage(
                            roomId = room.id,
                            userId = session.userId,
                            nickname = session.nickname,
                            allowChat = enabled,
                            nowMs = now,
                        )).distinctBy { it.id }.sortedBy { it.sentAtMs }.takeLast(MAX_ROOM_MESSAGES),
                        message = if (enabled) "已开启聊天" else "已关闭聊天",
                    )
                }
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
                            updatingChat = false,
                            sessionError = error.message ?: "修改聊天设置失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    private suspend fun loadMessagesInternal(
        device: KugouDevice,
        session: KugouSession,
        generation: Long,
        roomId: String,
    ) {
        if (generation != sessionGeneration) return
        try {
            val history = client.listenTogetherChatHistory(device, session, roomId)
            if (generation != sessionGeneration) return
            _state.update { state ->
                val merged = (state.messages + history)
                    .associateBy { it.id }
                    .values
                    .sortedBy { it.sentAtMs }
                    .takeLast(MAX_ROOM_MESSAGES)
                state.copy(messages = merged, messagesLoading = false, messagesError = null)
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
                        messagesLoading = false,
                        messagesError = error.message ?: "聊天消息加载失败",
                    )
                }
            }
        }
    }

    /** 点歌搜索：复用酷狗公开搜索（前 10 条），由界面在协程中调用。 */
    suspend fun searchOrderCandidates(keyword: String): List<Track> =
        client.search(keyword.trim(), 1).take(10)

    /** 向房间点歌（标准 hash + albumAudioId/mixSongId）；同一时间只允许一个请求在途。 */
    fun requestSong(track: Track) {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        val hash = track.hash.trim()
        if (hash.isBlank()) {
            _state.update { it.copy(sessionError = "这首歌缺少可点歌的 hash") }
            return
        }
        if (_state.value.orderingHash != null) return
        val generation = sessionGeneration
        _state.update { it.copy(orderingHash = hash, sessionError = null, message = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherOrderSong(
                    device = device,
                    session = session,
                    roomId = room.id,
                    hash = hash,
                    mixSongId = track.albumAudioId,
                )
                if (generation != sessionGeneration) return@launch
                _state.update {
                    it.copy(orderingHash = null, message = "已点播「${track.title}」，等待房主允许加歌")
                }
                loadMessagesInternal(device, session, generation, room.id)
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
                        it.copy(orderingHash = null, sessionError = error.message ?: "点歌失败，请稍后重试")
                    }
                }
            }
        }
    }

    /** 房主同意点歌：以 order_userid + action=4 把歌曲加入房间歌单，成功后刷新会话与待唱列表。 */
    fun approveSongOrder(order: ListenTogetherSongOrder) {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        if (!ListenTogetherProtocol.isOwner(room, session.userId)) {
            _state.update { it.copy(sessionError = "只有房主可以处理点歌请求") }
            return
        }
        val current = _state.value
        if (current.handlingOrderId != null || current.leaving) return
        val hash = order.song.track.hash.trim()
        if (hash.isBlank()) {
            _state.update { it.copy(songOrdersError = "这条点歌请求缺少可加入歌单的 hash") }
            return
        }
        val generation = sessionGeneration
        _state.update { it.copy(handlingOrderId = order.id, sessionError = null, message = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherMusicAdd(
                    device = device,
                    session = session,
                    roomId = room.id,
                    audios = listOf(ListenTogetherAudioRef(hash, order.song.roomMixSongId)),
                    listVersion = _state.value.listVersion,
                    requesterId = order.requesterId,
                )
                if (generation != sessionGeneration) return@launch
                _state.update { state ->
                    state.copy(
                        handlingOrderId = null,
                        songOrders = state.songOrders.filterNot { it.id == order.id },
                        message = "已将「${order.song.track.title}」加入房间歌单",
                    )
                }
                refreshSession()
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
                            handlingOrderId = null,
                            sessionError = error.message ?: "加入房间歌单失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    /** 房主忽略一条点歌请求：成功后仅从本地待唱列表移除。 */
    fun ignoreSongOrder(order: ListenTogetherSongOrder) {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        if (!ListenTogetherProtocol.isOwner(room, session.userId)) {
            _state.update { it.copy(sessionError = "只有房主可以处理点歌请求") }
            return
        }
        val current = _state.value
        if (current.handlingOrderId != null || current.leaving) return
        val hash = order.song.track.hash.trim()
        val generation = sessionGeneration
        _state.update { it.copy(handlingOrderId = order.id, sessionError = null, message = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                client.listenTogetherRemoveSongOrder(
                    device = device,
                    session = session,
                    roomId = room.id,
                    hash = hash,
                    mixSongId = order.song.roomMixSongId,
                    requesterId = order.requesterId,
                )
                if (generation != sessionGeneration) return@launch
                _state.update { state ->
                    state.copy(
                        handlingOrderId = null,
                        songOrders = state.songOrders.filterNot { it.id == order.id },
                        message = "已忽略这条点歌请求",
                    )
                }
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
                            handlingOrderId = null,
                            sessionError = error.message ?: "忽略点歌请求失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    /** 房主手动刷新待唱点歌列表；非房主不请求上游。 */
    fun loadSongOrders() {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        if (!ListenTogetherProtocol.isOwner(room, session.userId)) return
        if (_state.value.songOrdersLoading) return
        val generation = sessionGeneration
        _state.update { it.copy(songOrdersLoading = true, songOrdersError = null) }
        scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                loadSongOrdersInternal(device, session, generation, room.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (expired: KugouAuthExpiredException) {
                auth.onAuthExpired()
                if (generation == sessionGeneration) clearLocalSession("登录已失效，请重新登录")
            } catch (error: Throwable) {
                if (generation == sessionGeneration) {
                    _state.update {
                        it.copy(
                            songOrdersLoading = false,
                            songOrdersError = error.message ?: "点歌请求加载失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    private suspend fun loadSongOrdersInternal(
        device: KugouDevice,
        session: KugouSession,
        generation: Long,
        roomId: String,
    ) {
        if (generation != sessionGeneration) return
        try {
            val orders = client.listenTogetherSongOrders(device, session, roomId)
            if (generation != sessionGeneration) return
            _state.update {
                it.copy(songOrders = orders, songOrdersLoading = false, songOrdersError = null)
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
                        songOrdersLoading = false,
                        songOrdersError = error.message ?: "点歌请求加载失败，请稍后重试",
                    )
                }
            }
        }
    }

    /** 开启后本机播放器跟随房间远端播放/暂停/进度；关闭后允许手动本机播放且不自动改动。 */
    fun setFollowRoomPlayback(enabled: Boolean) {
        if (_state.value.followRoomPlayback == enabled) return
        _state.update {
            it.copy(
                followRoomPlayback = enabled,
                message = if (enabled) {
                    "已开启跟随房间播放"
                } else {
                    "已关闭跟随房间播放，可在本机手动播放房间歌单"
                },
            )
        }
        if (enabled) applyRemotePlayback(sessionGeneration)
    }

    /**
     * 本机播放房间歌单中的一首歌（只走房间授权取链，从 0 开始播放整份已加载歌单）。
     * 这是显式的手动试听：会关闭“跟随房间播放”，不会把播放/暂停/进度/切歌回传房间。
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
        _state.update {
            it.copy(
                followRoomPlayback = false,
                message = "已在本机播放房间歌曲（已关闭跟随房间播放，不参与房间同步）",
            )
        }
    }

    /**
     * 本机用户控制 → 房间回传（仅在跟随开启、当前曲目属于本房间歌单时）。
     * 远端快照应用走 PlaybackManager 的非 user* 方法，不会触发该入口，因此不存在回传回路。
     */
    private fun forwardLocalUserAction(action: LocalPlaybackAction) {
        val ui = _state.value
        val room = ui.activeRoom ?: return
        if (ui.leaving || !ui.followRoomPlayback) return
        if (ui.remotePlayback == null) return
        val forward = ListenTogetherProtocol.localForwardFor(
            action = action,
            roomId = room.id,
            songs = ui.roomSongs,
            listVersion = ui.listVersion,
        ) ?: return
        forwardLocalAction(forward)
    }

    private fun forwardLocalAction(forward: ListenTogetherLocalForward) {
        val session = auth.sessionSnapshot() ?: return
        val room = _state.value.activeRoom ?: return
        val generation = sessionGeneration
        localGraceUntilMs = System.currentTimeMillis() + LOCAL_GRACE_MS
        localForwardJob?.cancel()
        localForwardJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                when (forward) {
                    is ListenTogetherLocalForward.PlayPause -> client.listenTogetherPlayerOperation(
                        device = device,
                        session = session,
                        roomId = room.id,
                        action = 3,
                        playing = forward.playing,
                    )
                    is ListenTogetherLocalForward.Seek -> client.listenTogetherPlayerOperation(
                        device = device,
                        session = session,
                        roomId = room.id,
                        action = 2,
                        progressSeconds = forward.positionMs / 1000.0,
                    )
                    is ListenTogetherLocalForward.Switch -> client.listenTogetherSwitchSong(
                        device = device,
                        session = session,
                        roomId = room.id,
                        audio = ListenTogetherAudioRef(forward.target.roomHash, forward.target.roomMixSongId),
                        listVersion = forward.listVersion,
                        isAuto = false,
                    )
                }
                if (generation != sessionGeneration) return@launch
                val at = System.currentTimeMillis()
                localGraceUntilMs = at + LOCAL_GRACE_MS
                _state.update { current ->
                    val remote = current.remotePlayback
                    val optimistic = when (forward) {
                        is ListenTogetherLocalForward.PlayPause -> remote?.copy(
                            playing = forward.playing,
                            positionSeconds = forward.positionMs / 1000.0,
                            updatedAtMs = at,
                        )
                        is ListenTogetherLocalForward.Seek -> remote?.copy(
                            positionSeconds = forward.positionMs / 1000.0,
                            updatedAtMs = at,
                        )
                        is ListenTogetherLocalForward.Switch -> ListenTogetherRemotePlayback(
                            hash = forward.target.roomHash,
                            mixSongId = forward.target.roomMixSongId,
                            positionSeconds = 0.0,
                            playing = true,
                            updatedAtMs = at,
                        )
                    }
                    current.copy(
                        remotePlayback = optimistic ?: remote,
                        sessionError = null,
                        message = forward.summary,
                    )
                }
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
                    localGraceUntilMs = 0L
                    _state.update {
                        it.copy(
                            sessionError = error.message ?: "本机控制未能同步到房间，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    /** 房主控制：请求房间播放/暂停；成功后乐观更新远端状态并按跟随设置应用本机。 */
    fun toggleRoomPlayback() {
        val remote = _state.value.remotePlayback
        if (remote == null) {
            _state.update { it.copy(sessionError = "尚未获取到房间播放状态，请稍后重试") }
            return
        }
        val targetPlaying = !remote.playing
        launchRoomControl(
            successMessage = if (targetPlaying) "已请求房间播放" else "已请求房间暂停",
            optimisticUpdate = { current ->
                val now = System.currentTimeMillis()
                val positionSeconds =
                    ListenTogetherProtocol.expectedRemotePositionMs(current, now) / 1000.0
                current.copy(
                    positionSeconds = positionSeconds,
                    playing = targetPlaying,
                    updatedAtMs = now,
                )
            },
        ) { device, session, room ->
            client.listenTogetherPlayerOperation(
                device = device,
                session = session,
                roomId = room.id,
                action = 3,
                playing = targetPlaying,
            )
        }
    }

    fun roomNextSong() = skipRoomSong(forward = true)

    fun roomPreviousSong() = skipRoomSong(forward = false)

    private fun skipRoomSong(forward: Boolean) {
        val ui = _state.value
        val remote = ui.remotePlayback
        if (remote == null) {
            _state.update { it.copy(sessionError = "尚未获取到房间播放状态，请稍后重试") }
            return
        }
        if (ui.roomSongs.isEmpty()) {
            _state.update { it.copy(sessionError = "房间歌单尚未加载，暂时无法切歌") }
            return
        }
        val currentIndex = indexOfRemoteSong(ui.roomSongs, remote)
        val targetIndex = ListenTogetherProtocol.adjacentSongIndex(
            currentIndex,
            ui.roomSongs.size,
            forward,
        )
        if (targetIndex !in ui.roomSongs.indices) return
        val target = ui.roomSongs[targetIndex]
        val now = System.currentTimeMillis()
        launchRoomControl(
            successMessage = "已请求切换房间歌曲：${target.track.title}",
            optimisticUpdate = {
                ListenTogetherRemotePlayback(
                    hash = target.roomHash,
                    mixSongId = target.roomMixSongId,
                    positionSeconds = 0.0,
                    playing = true,
                    updatedAtMs = now,
                )
            },
        ) { device, session, room ->
            client.listenTogetherSwitchSong(
                device = device,
                session = session,
                roomId = room.id,
                audio = ListenTogetherAudioRef(target.roomHash, target.roomMixSongId),
                listVersion = ui.listVersion,
                isAuto = false,
            )
        }
    }

    /** 房主控制：把房间进度相对当前估算位置移动 deltaSeconds（负数为后退）。 */
    fun seekRoomBy(deltaSeconds: Double) {
        val remote = _state.value.remotePlayback
        if (remote == null) {
            _state.update { it.copy(sessionError = "尚未获取到房间播放状态，请稍后重试") }
            return
        }
        val now = System.currentTimeMillis()
        val currentSeconds = ListenTogetherProtocol.expectedRemotePositionMs(remote, now) / 1000.0
        val targetSeconds = (currentSeconds + deltaSeconds).coerceAtLeast(0.0)
        launchRoomControl(
            successMessage = "已请求调整房间进度",
            optimisticUpdate = { current ->
                current.copy(positionSeconds = targetSeconds, updatedAtMs = now)
            },
        ) { device, session, room ->
            client.listenTogetherPlayerOperation(
                device = device,
                session = session,
                roomId = room.id,
                action = 2,
                progressSeconds = targetSeconds,
            )
        }
    }

    private fun launchRoomControl(
        successMessage: String,
        optimisticUpdate: (ListenTogetherRemotePlayback) -> ListenTogetherRemotePlayback,
        operation: suspend (KugouDevice, KugouSession, ListenTogetherRoom) -> Unit,
    ) {
        val session = auth.sessionSnapshot()
        val current = _state.value
        val room = current.activeRoom
        val remote = current.remotePlayback
        if (session == null || room == null || remote == null) {
            _state.update { it.copy(sessionError = "房间会话尚未就绪，请稍后重试") }
            return
        }
        if (current.controlling || current.leaving) return
        val generation = sessionGeneration
        _state.update { it.copy(controlling = true, sessionError = null, message = null) }
        controlJob?.cancel()
        controlJob = scope.launch {
            try {
                val device = auth.ensureDeviceRegistered()
                operation(device, session, room)
                if (generation != sessionGeneration) return@launch
                val updatedRemote = optimisticUpdate(remote)
                _state.update {
                    it.copy(
                        controlling = false,
                        remotePlayback = updatedRemote,
                        message = successMessage,
                    )
                }
                localGraceUntilMs = 0L
                applyRemotePlayback(generation)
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
                            controlling = false,
                            sessionError = error.message ?: "房间控制失败，请稍后重试",
                        )
                    }
                }
            }
        }
    }

    private suspend fun enterRoom(
        room: ListenTogetherRoom,
        device: KugouDevice,
        session: KugouSession,
        message: String,
    ) {
        stopTimers()
        localGraceUntilMs = 0L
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
                messages = emptyList(),
                messagesLoading = true,
                messagesError = null,
                sendingMessage = false,
                updatingChat = false,
                songOrders = emptyList(),
                songOrdersLoading = ListenTogetherProtocol.isOwner(room, session.userId),
                songOrdersError = null,
                orderingHash = null,
                handlingOrderId = null,
                followRoomPlayback = true,
                controlling = false,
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
        controlJob?.cancel()
        pollJob = null
        heartbeatJob = null
        resumeJob = null
        controlJob = null
        if (_state.value.controlling) {
            _state.update { it.copy(controlling = false) }
        }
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
            } else {
                applyRemotePlayback(generation)
            }
            loadMessagesInternal(device, session, generation, room.id)
            if (includeSummary && ListenTogetherProtocol.isOwner(room, session.userId)) {
                loadSongOrdersInternal(device, session, generation, room.id)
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
        localForwardJob?.cancel()
        localForwardJob = null
        localGraceUntilMs = 0L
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
                messages = emptyList(),
                messagesLoading = false,
                messagesError = null,
                sendingMessage = false,
                updatingChat = false,
                songOrders = emptyList(),
                songOrdersLoading = false,
                songOrdersError = null,
                orderingHash = null,
                handlingOrderId = null,
                controlling = false,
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
            // 与桌面一致：众乐房听众端用近期播放队列（music_recent_list）直接替换房间曲目，
            // 房主端仍取房间歌单第一页（music_fetch_list）。
            val room = _state.value.activeRoom
            val listenerMode = room != null && !ListenTogetherProtocol.isOwner(room, session.userId)
            val songs = if (listenerMode) {
                client.listenTogetherRecentPlaylist(device, session, roomId)
            } else {
                client.listenTogetherPlaylist(device, session, roomId, 50)
            }
            if (generation != sessionGeneration) return
            _state.update {
                it.copy(
                    roomSongs = songs,
                    playlistLoading = false,
                    playlistError = null,
                )
            }
            applyRemotePlayback(generation)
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
                applyRemotePlayback(generation)
            }
        }
    }

    /**
     * 将最近一次远端快照应用到本机播放器（仅在跟随开启、房间歌单可用且找到对应歌曲时）。
     * 远端播放时从估算进度起播/恢复/seek；远端暂停时暂停本机；切换曲目仅在远端播放时进行。
     * 本机刚回传过控制后的保护窗口内跳过应用，避免在途旧快照覆盖本机操作；本方法只调用
     * PlaybackManager 的非 user* 入口，不触发本机控制回传，因此不会形成回路。
     */
    private fun applyRemotePlayback(generation: Long) {
        if (generation != sessionGeneration) return
        if (System.currentTimeMillis() < localGraceUntilMs) return
        val ui = _state.value
        if (!ui.followRoomPlayback || ui.leaving) return
        val target = playback ?: return
        val remote = ui.remotePlayback ?: return
        val songs = ui.roomSongs
        if (songs.isEmpty()) return
        val index = indexOfRemoteSong(songs, remote)
        if (index < 0) return
        val song = songs[index]
        val expectedMs = ListenTogetherProtocol.expectedRemotePositionMs(remote, System.currentTimeMillis())
        val local = target.state.value
        val sameTrack = local.current?.id == song.track.id
        if (!sameTrack) {
            if (remote.playing) {
                target.playQueue(
                    songs.map { it.track },
                    startIndex = index,
                    startPositionMs = expectedMs,
                )
            } else if (local.isPlaying || local.isBuffering) {
                target.pauseForSystem()
            }
            return
        }
        if (remote.playing) {
            if (!local.isPlaying && !local.isBuffering) {
                target.togglePlayback()
            } else if (local.isPlaying &&
                abs(local.positionMs - expectedMs) > SYNC_DRIFT_TOLERANCE_MS
            ) {
                target.seekToMs(expectedMs)
            }
        } else {
            if (local.isPlaying || local.isBuffering) target.pauseForSystem()
            if (!local.isBuffering &&
                abs(local.positionMs - expectedMs) > SYNC_DRIFT_TOLERANCE_MS
            ) {
                target.seekToMs(expectedMs)
            }
        }
    }

    private fun indexOfRemoteSong(
        songs: List<ListenTogetherSong>,
        remote: ListenTogetherRemotePlayback,
    ): Int = songs.indexOfFirst {
        it.roomHash.equals(remote.hash, ignoreCase = true) ||
            it.track.hash.equals(remote.hash, ignoreCase = true) ||
            (remote.mixSongId.isNotBlank() && it.roomMixSongId == remote.mixSongId)
    }

    private companion object {
        const val ROOM_PAGE_SIZE = 20
        const val OWNED_ROOM_LIMIT = 20
        const val OWNED_DETAIL_PARALLELISM = 5
        const val POLL_INTERVAL_MS = 5_000L
        const val SUMMARY_EVERY = 3
        const val HEARTBEAT_INTERVAL_MS = 55_000L
        const val SYNC_DRIFT_TOLERANCE_MS = 3_000L

        /** 本机控制回传后的保护窗口：略大于一次 5s 轮询周期，避免在途旧快照覆盖本机刚做的操作。 */
        const val LOCAL_GRACE_MS = 6_000L
        const val MAX_ROOM_MESSAGES = 200
    }
}

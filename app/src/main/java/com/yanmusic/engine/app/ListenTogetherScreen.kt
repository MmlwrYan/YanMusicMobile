package com.yanmusic.engine.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.yanmusic.engine.ui.theme.YanTheme
import kotlin.math.max

/**
 * 一起听（众乐房）：房间发现/我的房间、客户端筛选（搜索 + 标签）、按房间号加入、创建房间、
 * 邀请链接、会话详情/成员/远端播放状态展示、房间歌单本机播放与跟随/回传、房间聊天、
 * 点歌与待唱处理、听众端最近队列、心跳与离开/结束。
 */
@Composable
fun ListenTogetherScreen(
    listen: ListenTogetherManager,
    authState: AuthUiState,
    playerState: PlayerSnapshot,
    horizontalPadding: Dp,
    onLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val state by listen.state.collectAsState()
    val session = authState.session
    var createOpen by rememberSaveable { mutableStateOf(false) }
    var joinInput by rememberSaveable { mutableStateOf("") }
    var roomSearch by rememberSaveable { mutableStateOf("") }
    var selectedTagKey by rememberSaveable { mutableStateOf("") }
    var copiedRoomId by remember { mutableStateOf(false) }
    var copiedShare by remember { mutableStateOf(false) }
    var shareMessage by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val queueAudios = remember(playerState.queue) {
        ListenTogetherProtocol.audioRefsFromTracks(playerState.queue)
    }
    val shareRoom: (ListenTogetherRoom) -> Unit = { room ->
        val text = ListenTogetherProtocol.roomShareText(room, session?.nickname.orEmpty())
        if (text.isNotBlank()) {
            clipboard.setText(AnnotatedString(text))
            copiedShare = true
            shareMessage = "房间链接已复制，可直接邀请好友进入"
        } else {
            shareMessage = "这个房间暂时无法分享"
        }
    }

    LaunchedEffect(session?.userId) {
        listen.onSession(session?.userId)
        if (session != null) listen.loadRooms()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> listen.setScreenActive(true)
                Lifecycle.Event.ON_STOP -> listen.setScreenActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            listen.setScreenActive(true)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            listen.setScreenActive(false)
        }
    }
    val activeRoomId = state.activeRoom?.id
    LaunchedEffect(activeRoomId) {
        copiedRoomId = false
        copiedShare = false
    }

    if (session == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
        ) {
            LibrarySubpageHeader(
                title = "一起听",
                subtitle = "登录后创建、加入众乐房",
                onBack = onBack,
            )
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(46.dp),
                    )
                    Text(
                        text = "登录后一起听",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        text = "一起听房间属于你的酷狗账号，需要登录后创建或加入。",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp, bottom = 16.dp, start = 16.dp, end = 16.dp),
                    )
                    YanPillButton(text = "去登录", onClick = onLogin)
                }
            }
        }
        return
    }

    val activeRoom = state.activeRoom
    if (activeRoom != null) {
        SessionContent(
            state = state,
            room = activeRoom,
            session = session,
            playerState = playerState,
            listen = listen,
            horizontalPadding = horizontalPadding,
            copiedRoomId = copiedRoomId,
            copiedShare = copiedShare,
            onCopyRoomId = {
                clipboard.setText(AnnotatedString(activeRoom.id))
                copiedRoomId = true
            },
            onShareRoom = { shareRoom(activeRoom) },
            onBack = onBack,
        )
    } else {
        RoomsContent(
            state = state,
            listen = listen,
            joinInput = joinInput,
            onJoinInputChange = { joinInput = it },
            roomSearch = roomSearch,
            onRoomSearchChange = { roomSearch = it },
            selectedTagKey = selectedTagKey,
            onTagSelect = { key -> selectedTagKey = if (selectedTagKey == key) "" else key },
            onScopeSelect = { scope ->
                shareMessage = null
                listen.selectRoomScope(scope)
            },
            shareMessage = shareMessage,
            onShareRoom = { room -> shareRoom(room) },
            queueAudiosCount = queueAudios.size,
            horizontalPadding = horizontalPadding,
            onCreate = { createOpen = true },
            onBack = onBack,
        )
    }

    if (createOpen) {
        CreateRoomDialog(
            creating = state.creating,
            queueAudios = queueAudios,
            onDismiss = { if (!state.creating) createOpen = false },
            onCreate = { name, privacy, capacity ->
                listen.createRoom(name, privacy, capacity, queueAudios)
                createOpen = false
            },
        )
    }
}

@Composable
private fun RoomsContent(
    state: ListenTogetherUiState,
    listen: ListenTogetherManager,
    joinInput: String,
    onJoinInputChange: (String) -> Unit,
    roomSearch: String,
    onRoomSearchChange: (String) -> Unit,
    selectedTagKey: String,
    onTagSelect: (String) -> Unit,
    onScopeSelect: (ListenTogetherRoomScope) -> Unit,
    shareMessage: String?,
    onShareRoom: (ListenTogetherRoom) -> Unit,
    queueAudiosCount: Int,
    horizontalPadding: Dp,
    onCreate: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val busy = state.joiningRoomId != null || state.creating || state.leaving || state.dismissingRoomId != null
    val mine = state.roomScope == ListenTogetherRoomScope.MINE
    val sourceRooms = remember(state.rooms, state.ownedRooms, mine) {
        (if (mine) state.ownedRooms else state.rooms).filter { it.roomType == 0 }
    }
    val roomTags = remember(sourceRooms) { ListenTogetherProtocol.roomTagCounts(sourceRooms) }
    val filteredRooms = remember(sourceRooms, roomSearch, selectedTagKey) {
        ListenTogetherProtocol.filterRooms(sourceRooms, roomSearch, selectedTagKey)
    }
    val listLoading = if (mine) state.ownedLoading else state.roomsLoading
    val listLoaded = if (mine) state.ownedLoaded else state.roomsLoaded
    val listError = if (mine) state.ownedError else state.roomsError
    val hasFilter = roomSearch.isNotBlank() || selectedTagKey.isNotBlank()
    val refreshList: () -> Unit = {
        listen.clearErrors()
        if (mine) listen.loadOwnedRooms(force = true) else listen.loadRooms(force = true)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "togetherHeader") {
            LibrarySubpageHeader(
                title = "一起听",
                subtitle = "众乐房房间列表与会话（需登录）",
                onBack = onBack,
            )
        }
        item(key = "togetherNotice") {
            Text(
                text = "支持发现房间/我的房间、筛选已加载房间、加入/创建房间、邀请链接、成员与房间歌单、房间播放控制与跟随回传、聊天、点歌待唱、心跳与离开/结束。",
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accentSoft)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
        item(key = "togetherScopeTabs") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YanChip(
                    text = "发现房间",
                    selected = !mine,
                    onClick = { onScopeSelect(ListenTogetherRoomScope.DISCOVER) },
                )
                Spacer(Modifier.width(8.dp))
                YanChip(
                    text = "我的房间",
                    selected = mine,
                    onClick = { onScopeSelect(ListenTogetherRoomScope.MINE) },
                )
            }
        }
        item(key = "togetherSearch") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border.copy(alpha = 0.8f), shape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (roomSearch.isBlank()) {
                            Text(
                                text = if (mine) "筛选我的众乐房、房主或歌曲" else "筛选已加载的众乐房、房主或歌曲",
                                color = palette.textTertiary,
                                fontSize = 12.5.sp,
                            )
                        }
                        BasicTextField(
                            value = roomSearch,
                            onValueChange = onRoomSearchChange,
                            singleLine = true,
                            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (listLoading) {
                    Text("刷新中…", color = palette.textSecondary, fontSize = 12.sp)
                } else {
                    YanPillButton(text = "刷新", filled = false, onClick = refreshList)
                }
            }
        }
        if (!mine && roomTags.isNotEmpty()) {
            item(key = "togetherTags") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YanChip(
                        text = "全部标签",
                        selected = selectedTagKey.isBlank(),
                        onClick = { onTagSelect("") },
                    )
                    roomTags.forEach { tag ->
                        Spacer(Modifier.width(8.dp))
                        YanChip(
                            text = "${tag.name} ${tag.count}",
                            selected = selectedTagKey == tag.key,
                            onClick = { onTagSelect(tag.key) },
                        )
                    }
                }
            }
        }
        item(key = "togetherJoinById") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(palette.card.copy(alpha = 0.85f))
                        .border(1.dp, palette.border.copy(alpha = 0.8f), shape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (joinInput.isBlank()) {
                            Text("输入房间号加入", color = palette.textTertiary, fontSize = 12.5.sp)
                        }
                        BasicTextField(
                            value = joinInput,
                            onValueChange = onJoinInputChange,
                            singleLine = true,
                            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (busy) {
                    Text("处理中…", color = palette.textSecondary, fontSize = 12.sp)
                } else {
                    YanPillButton(
                        text = "加入",
                        filled = false,
                        onClick = { listen.joinRoomById(joinInput) },
                    )
                }
            }
        }
        item(key = "togetherCreate") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "创建房间",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (queueAudiosCount > 0) {
                            "用当前播放队列中的 $queueAudiosCount 首可播放歌曲初始化房间"
                        } else {
                            "当前播放队列没有可播放歌曲，请先播放歌曲再创建"
                        },
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (busy) {
                    Text("处理中…", color = palette.textSecondary, fontSize = 12.sp)
                } else {
                    YanPillButton(
                        text = "创建",
                        onClick = onCreate,
                    )
                }
            }
        }
        shareMessage?.let { tip ->
            item(key = "togetherShareTip") {
                Text(
                    text = tip,
                    color = palette.success,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        listError?.let { error ->
            item(key = "togetherRoomsError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = if (!busy) "刷新列表" else null,
                    onAction = if (!busy) refreshList else null,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        state.message?.let { message ->
            item(key = "togetherMessage") {
                Text(
                    text = message,
                    color = palette.success,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item(key = "togetherRoomsTitle") {
            YanSectionTitle(
                title = if (mine) "我的众乐房" else "众乐房",
                subtitle = when {
                    mine && listLoaded -> "已加载 ${sourceRooms.size} 间" +
                        if (hasFilter) " · 筛选后 ${filteredRooms.size} 间" else ""
                    !mine && state.roomsLoaded ->
                        "已加载 ${state.rooms.size} 个 / 服务器总数 ${max(state.roomsTotal, state.rooms.size)}" +
                            if (hasFilter) " · 筛选后 ${filteredRooms.size} 个" else ""
                    else -> null
                },
            )
        }
        when {
            listLoading && sourceRooms.isEmpty() -> item(key = "togetherRoomsLoading") {
                YanLoadingRows(rows = 5)
            }
            !listLoading && listError == null && listLoaded && filteredRooms.isEmpty() -> item(key = "togetherRoomsEmpty") {
                Text(
                    text = when {
                        mine -> "还没有可管理的众乐房。近期创建且仍有效的众乐房会显示在这里。"
                        hasFilter -> "没有找到匹配的房间。试试清除房间标签或搜索条件。"
                        else -> "暂时没有可加入的众乐房。点击上方“加入”或稍后刷新。"
                    },
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                )
            }
        }
        items(
            items = filteredRooms,
            key = { room -> "togetherRoom:${room.id}" },
        ) { room ->
            ListenTogetherRoomRow(
                room = room,
                joining = state.joiningRoomId == room.id,
                dismissing = state.dismissingRoomId == room.id,
                mine = mine,
                busy = busy,
                onJoin = { listen.joinRoom(room) },
                onDismiss = { listen.dismissOwnedRoom(room.id) },
                onShare = { onShareRoom(room) },
            )
        }
        if (!mine && state.rooms.isNotEmpty()) {
            item(key = "togetherRoomsFooter") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        state.loadingMore -> Text(
                            text = "正在加载更多…",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                        )
                        state.roomsHasMore -> YanPillButton(
                            text = "加载更多",
                            filled = false,
                            onClick = { listen.loadMoreRooms() },
                        )
                        else -> Text(
                            text = "没有更多房间",
                            color = palette.textTertiary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ListenTogetherRoomRow(
    room: ListenTogetherRoom,
    joining: Boolean,
    dismissing: Boolean,
    mine: Boolean,
    busy: Boolean,
    onJoin: () -> Unit,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(shape)
            .background(palette.card.copy(alpha = 0.9f))
            .border(1.dp, palette.border.copy(alpha = 0.7f), shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = room.name,
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "房主 ${room.ownerName} · ${room.memberCount} 人",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                joining -> Text("加入中…", color = palette.accent, fontSize = 12.sp)
                dismissing -> Text("结束中…", color = palette.textSecondary, fontSize = 12.sp)
                busy -> Text("处理中…", color = palette.textSecondary, fontSize = 12.sp)
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mine) {
                        YanPillButton(text = "结束", filled = false, onClick = onDismiss)
                        Spacer(Modifier.width(8.dp))
                        YanPillButton(text = "进入", onClick = onJoin)
                    } else {
                        YanPillButton(text = "分享", filled = false, onClick = onShare)
                        Spacer(Modifier.width(8.dp))
                        YanPillButton(text = "加入", onClick = onJoin)
                    }
                }
            }
        }
        if (room.currentSongName.isNotBlank()) {
            Text(
                text = "正在听：${room.currentSongName}" +
                    if (room.currentArtistName.isNotBlank()) " - ${room.currentArtistName}" else "",
                color = palette.textPrimary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (room.notice.isNotBlank()) {
            Text(
                text = room.notice,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        val tags = ListenTogetherProtocol.allTags(room).map { it.name.ifBlank { it.id } }.filter { it.isNotBlank() }
        if (tags.isNotEmpty()) {
            Text(
                text = tags.joinToString(" · "),
                color = palette.textTertiary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun SessionContent(
    state: ListenTogetherUiState,
    room: ListenTogetherRoom,
    session: KugouSession,
    playerState: PlayerSnapshot,
    listen: ListenTogetherManager,
    horizontalPadding: Dp,
    copiedRoomId: Boolean,
    copiedShare: Boolean,
    onCopyRoomId: () -> Unit,
    onShareRoom: () -> Unit,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val busy = state.syncing || state.leaving
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 24.dp,
        ),
    ) {
        item(key = "togetherSessionHeader") {
            LibrarySubpageHeader(
                title = "一起听",
                subtitle = "众乐房会话",
                onBack = onBack,
            )
        }
        item(key = "togetherSessionRoom") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.9f))
                    .border(1.dp, palette.border.copy(alpha = 0.7f), shape)
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = room.name,
                            color = palette.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "房主 ${room.ownerName} · ${room.memberCount} 人",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Text(
                        text = if (ListenTogetherProtocol.isOwner(room, session.userId)) "我是房主" else "成员",
                        color = palette.accent,
                        fontSize = 11.5.sp,
                    )
                }
                Text(
                    text = "房间号：${room.id}",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when {
                            copiedShare -> "房间链接已复制，可直接邀请好友进入"
                            copiedRoomId -> "已复制房间号，可发给好友加入"
                            else -> "复制房间号或邀请链接邀请好友"
                        },
                        color = if (copiedRoomId || copiedShare) palette.success else palette.textSecondary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                    YanPillButton(
                        text = if (copiedRoomId) "已复制" else "复制房间号",
                        filled = false,
                        onClick = onCopyRoomId,
                    )
                    Spacer(Modifier.width(8.dp))
                    YanPillButton(
                        text = if (copiedShare) "已复制" else "邀请链接",
                        filled = true,
                        onClick = onShareRoom,
                    )
                }
                if (room.notice.isNotBlank()) {
                    Text(
                        text = room.notice,
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                if (room.currentSongName.isNotBlank()) {
                    Text(
                        text = "房间歌曲：${room.currentSongName}" +
                            if (room.currentArtistName.isNotBlank()) " - ${room.currentArtistName}" else "",
                        color = palette.textPrimary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        state.message?.let { message ->
            item(key = "togetherSessionMessage") {
                Text(
                    text = message,
                    color = palette.success,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        state.sessionError?.let { error ->
            item(key = "togetherSessionError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = if (!busy) "重试刷新" else null,
                    onAction = if (!busy) {
                        { listen.refreshSession() }
                    } else {
                        null
                    },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item(key = "togetherSessionPlayback") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.85f))
                    .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
                    .padding(14.dp),
            ) {
                Text(
                    text = "房间播放状态",
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                val playback = state.remotePlayback
                if (playback == null) {
                    Text(
                        text = if (state.syncing || state.roomLoading) "正在同步房间播放状态…" else "暂未获取到房间播放状态，可点击“刷新状态”。",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    Text(
                        text = "${if (playback.playing) "播放中" else "已暂停"} · ${formatTogetherPosition(playback.positionSeconds)}",
                        color = palette.accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Text(
                        text = "曲目标识：${playback.hash.take(12)}…",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = if (state.followRoomPlayback) {
                            "已开启跟随：本机按房间远端状态自动切歌、暂停和调整进度；你在本机对房间歌曲的播放/暂停、拖动进度、上一首/下一首与队列切歌会同步回房间，刚同步后的短暂保护窗口内不应用旧快照。"
                        } else {
                            "已关闭跟随：本机不会自动跟随房间，本机控制也不回传；可在房间歌单手动播放（同样不回传房间）。"
                        },
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        item(key = "togetherFollowPlayback") {
            val shape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.85f))
                    .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "跟随房间播放",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "开启后本机按房间远端状态自动切歌、暂停和调整进度，并把本机对房间歌曲的播放/暂停/拖动进度/切歌回传房间；关闭后仅本机手动播放歌单，不回传。",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.followRoomPlayback,
                    onCheckedChange = { listen.setFollowRoomPlayback(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = palette.accent,
                        uncheckedThumbColor = palette.textSecondary,
                        uncheckedTrackColor = palette.track,
                        uncheckedBorderColor = palette.border,
                    ),
                )
            }
        }
        item(key = "togetherRoomControls") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.85f))
                    .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
                    .padding(14.dp),
            ) {
                Text(
                    text = "房间控制",
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                val isOwner = ListenTogetherProtocol.isOwner(room, session.userId)
                val remote = state.remotePlayback
                when {
                    !isOwner -> Text(
                        text = "只有房主可以在这里直接控制房间播放；跟随开启时你对房间歌曲的本机播放/暂停/进度/切歌会同步回房间，关闭跟随后可手动本机播放歌单。",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    state.controlling -> Text(
                        text = "正在提交房间控制…",
                        color = palette.accent,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    state.leaving -> Text(
                        text = "正在离开房间…",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    remote == null -> Text(
                        text = "尚未获取到房间播放状态，刷新后可控制房间播放。",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    else -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            YanPillButton(
                                text = "上一首",
                                filled = false,
                                onClick = { listen.roomPreviousSong() },
                            )
                            YanPillButton(
                                text = if (remote.playing) "暂停房间" else "播放房间",
                                onClick = { listen.toggleRoomPlayback() },
                            )
                            YanPillButton(
                                text = "下一首",
                                filled = false,
                                onClick = { listen.roomNextSong() },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            YanPillButton(
                                text = "后退 10 秒",
                                filled = false,
                                onClick = { listen.seekRoomBy(-10.0) },
                            )
                            YanPillButton(
                                text = "前进 10 秒",
                                filled = false,
                                onClick = { listen.seekRoomBy(10.0) },
                            )
                        }
                        Text(
                            text = "这里的控制会通过房间播放器操作/切歌接口发送给房间；跟随开启时，本机播放页对房间歌曲的播放/暂停/拖动进度/上一首/下一首/队列切歌也会回传房间（非房间曲目与关闭跟随后不回传）。",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
        item(key = "togetherSongOrder") {
            val shape = RoundedCornerShape(16.dp)
            val scope = rememberCoroutineScope()
            var keyword by rememberSaveable { mutableStateOf("") }
            var results by remember { mutableStateOf<List<Track>>(emptyList()) }
            var searching by remember { mutableStateOf(false) }
            var searchError by remember { mutableStateOf<String?>(null) }
            val isOwner = ListenTogetherProtocol.isOwner(room, session.userId)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.85f))
                    .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
                    .padding(14.dp),
            ) {
                Text(
                    text = "点歌",
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val inputShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(inputShape)
                            .background(palette.card.copy(alpha = 0.9f))
                            .border(1.dp, palette.border.copy(alpha = 0.8f), inputShape)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        if (keyword.isEmpty()) {
                            Text("搜索歌名或歌手", color = palette.textTertiary, fontSize = 12.5.sp)
                        }
                        BasicTextField(
                            value = keyword,
                            onValueChange = { keyword = it.take(60) },
                            singleLine = true,
                            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (searching) {
                        Text("搜索中…", color = palette.textSecondary, fontSize = 12.sp)
                    } else {
                        YanPillButton(
                            text = "搜索",
                            filled = false,
                            onClick = {
                                val query = keyword.trim()
                                if (query.isEmpty()) {
                                    searchError = "请输入歌曲名或歌手"
                                } else {
                                    searching = true
                                    searchError = null
                                    scope.launch {
                                        try {
                                            val found = listen.searchOrderCandidates(query)
                                            results = found
                                            if (found.isEmpty()) searchError = "没有找到匹配的歌曲"
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (error: Throwable) {
                                            searchError = error.message ?: "搜索失败，请稍后重试"
                                        } finally {
                                            searching = false
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
                if (results.isNotEmpty()) {
                    Text(
                        text = "搜索结果（点击“点歌”发送给房主处理）",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    results.forEach { track ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    color = palette.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            when {
                                state.orderingHash == track.hash -> Text(
                                    text = "请求中…",
                                    color = palette.accent,
                                    fontSize = 11.5.sp,
                                )
                                state.orderingHash != null -> Text(
                                    text = "请稍候…",
                                    color = palette.textTertiary,
                                    fontSize = 11.sp,
                                )
                                else -> YanPillButton(
                                    text = "点歌",
                                    filled = false,
                                    onClick = { listen.requestSong(track) },
                                )
                            }
                        }
                    }
                }
                searchError?.let { error ->
                    Text(
                        text = error,
                        color = palette.danger,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (isOwner) {
                    Text(
                        text = "待唱请求（房主处理）",
                        color = palette.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    state.songOrdersError?.let { error ->
                        Text(
                            text = error,
                            color = palette.danger,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    when {
                        state.songOrdersLoading -> Text(
                            text = "正在加载待唱请求…",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        state.songOrders.isEmpty() -> Text(
                            text = "暂无点歌请求。",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        else -> state.songOrders.forEach { order ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = order.song.track.title,
                                        color = palette.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${order.song.track.artist} · 来自 ${order.requesterName}",
                                        color = palette.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                if (state.handlingOrderId == order.id) {
                                    Text("处理中…", color = palette.accent, fontSize = 11.5.sp)
                                } else if (state.handlingOrderId != null) {
                                    Text("请稍候…", color = palette.textTertiary, fontSize = 11.sp)
                                } else {
                                    YanPillButton(
                                        text = "加入歌单",
                                        filled = false,
                                        onClick = { listen.approveSongOrder(order) },
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    YanPillButton(
                                        text = "忽略",
                                        filled = false,
                                        onClick = { listen.ignoreSongOrder(order) },
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = "点歌会发送给房主；房主在待唱列表选择“加入歌单”后歌曲才会进入房间歌单，“忽略”会移除该请求；搜索复用酷狗公开搜索。",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item(key = "togetherChat") {
            val shape = RoundedCornerShape(16.dp)
            var chatInput by rememberSaveable { mutableStateOf("") }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(shape)
                    .background(palette.card.copy(alpha = 0.85f))
                    .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "房间聊天",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (ListenTogetherProtocol.isOwner(room, session.userId)) {
                        if (state.updatingChat) {
                            Text("处理中…", color = palette.textSecondary, fontSize = 11.5.sp)
                        } else {
                            YanPillButton(
                                text = if (room.allowChat) "关闭聊天" else "开启聊天",
                                filled = false,
                                onClick = { listen.setChatEnabled(!room.allowChat) },
                            )
                        }
                    }
                }
                if (!room.allowChat) {
                    Text(
                        text = "房主已关闭当前房间的聊天。",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    val visibleMessages = state.messages.takeLast(60)
                    if (visibleMessages.isEmpty()) {
                        Text(
                            text = if (state.messagesLoading) "正在加载聊天消息…" else "还没有消息，说点什么吧。",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            visibleMessages.forEach { message ->
                                ListenTogetherMessageRow(message)
                            }
                        }
                    }
                    state.messagesError?.let { error ->
                        Text(
                            text = error,
                            color = palette.danger,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val inputShape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(inputShape)
                                .background(palette.card.copy(alpha = 0.9f))
                                .border(1.dp, palette.border.copy(alpha = 0.8f), inputShape)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            if (chatInput.isEmpty()) {
                                Text(
                                    text = "说点什么…（最多 ${ListenTogetherProtocol.MAX_CHAT_LENGTH} 字）",
                                    color = palette.textTertiary,
                                    fontSize = 12.5.sp,
                                )
                            }
                            BasicTextField(
                                value = chatInput,
                                onValueChange = {
                                    if (it.length <= ListenTogetherProtocol.MAX_CHAT_LENGTH) chatInput = it
                                },
                                singleLine = true,
                                textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(palette.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (state.sendingMessage) {
                            Text("发送中…", color = palette.textSecondary, fontSize = 12.sp)
                        } else {
                            YanPillButton(
                                text = "发送",
                                filled = false,
                                onClick = {
                                    val text = chatInput.trim()
                                    if (text.isNotEmpty()) {
                                        listen.sendMessage(text)
                                        chatInput = ""
                                    }
                                },
                            )
                        }
                    }
                    Text(
                        text = "消息经酷狗一起听聊天接口发送，随房间同步刷新；未接入图片、表情与撤回。",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        item(key = "togetherSessionActions") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (busy) {
                    Text(
                        text = if (state.leaving) "正在处理…" else "正在刷新…",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                    )
                } else {
                    YanPillButton(
                        text = "刷新状态",
                        filled = false,
                        onClick = { listen.refreshSession() },
                    )
                    YanPillButton(
                        text = "离开房间",
                        filled = false,
                        onClick = { listen.leaveRoom() },
                    )
                    if (ListenTogetherProtocol.isOwner(room, session.userId)) {
                        YanPillButton(
                            text = "结束房间",
                            filled = false,
                            onClick = { listen.dismissRoom() },
                        )
                    }
                }
            }
        }
        item(key = "togetherPlaylistTitle") {
            YanSectionTitle(
                title = "房间歌单",
                subtitle = when {
                    state.playlistLoading -> "正在加载…"
                    state.roomSongs.isNotEmpty() -> "已加载 ${state.roomSongs.size} 首（第一页，最多 50 首）"
                    else -> null
                },
            )
        }
        state.playlistError?.let { error ->
            item(key = "togetherPlaylistError") {
                YanInlineMessage(
                    text = error,
                    actionLabel = if (!busy) "刷新" else null,
                    onAction = if (!busy) {
                        { listen.refreshSession() }
                    } else {
                        null
                    },
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (state.roomSongs.isEmpty()) {
            item(key = "togetherPlaylistEmpty") {
                Text(
                    text = if (state.playlistLoading) "正在加载房间歌单…" else "暂无房间歌单信息，可刷新状态或稍后重试。",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                )
            }
        } else {
            items(
                items = state.roomSongs,
                key = { song -> "togetherSong:${song.track.id}" },
            ) { song ->
                ListenTogetherSongRow(
                    song = song,
                    current = playerState.current?.id == song.track.id,
                    onPlay = { listen.playRoomSong(song) },
                )
            }
            item(key = "togetherPlaylistNote") {
                Text(
                    text = "“本机播放”只在本机从该歌曲开头播放整份已加载歌单，会关闭跟随且不回传房间；房间播放状态卡仍为只读。",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item(key = "togetherMembersTitle") {
            YanSectionTitle(
                title = "房间成员",
                subtitle = if (state.membersLoading) "正在加载成员…" else "${state.members.size} 人",
            )
        }
        if (state.members.isEmpty()) {
            item(key = "togetherMembersEmpty") {
                Text(
                    text = if (state.membersLoading) "正在加载成员…" else "暂无成员信息，可刷新状态或稍后重试。",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                )
            }
        } else {
            items(
                items = state.members,
                key = { member -> "togetherMember:${member.userId}" },
            ) { member ->
                ListenTogetherMemberRow(member)
            }
        }
        item(key = "togetherSessionNote") {
            Text(
                text = "一起听当前支持房间列表、创建/按房间号加入、房间歌单手动播放、跟随远端并把本机对房间歌曲的播放/暂停/进度/切歌回传房间、房主在会话页控制房间播放/切歌/±10秒、成员与远端状态刷新、心跳、离开/结束；非房间曲目与关闭跟随后不回传，聊天与点歌已接入（房主在待唱列表处理点歌请求）。",
                color = palette.textSecondary,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 14.dp),
            )
        }
    }
}

@Composable
private fun ListenTogetherSongRow(
    song: ListenTogetherSong,
    current: Boolean,
    onPlay: () -> Unit,
) {
    val palette = YanTheme.palette
    val track = song.track
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(palette.card.copy(alpha = 0.9f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("♪", color = palette.accent, fontSize = 14.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist + if (track.album.isNotBlank()) " · ${track.album}" else "",
                color = palette.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        if (current) {
            Text("当前本机曲目", color = palette.accent, fontSize = 11.sp)
        } else {
            YanPillButton(
                text = "本机播放",
                filled = false,
                onClick = onPlay,
            )
        }
    }
}

@Composable
private fun ListenTogetherMemberRow(member: ListenTogetherMember) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(palette.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = member.nickname.take(1).ifBlank { "听" },
                color = palette.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = member.nickname,
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when (member.memberType) {
                    1 -> "学习中"
                    2 -> "围观中"
                    else -> "房间成员"
                },
                color = palette.textSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

@Composable
private fun CreateRoomDialog(
    creating: Boolean,
    queueAudios: List<ListenTogetherAudioRef>,
    onDismiss: () -> Unit,
    onCreate: (String, Int, Int) -> Unit,
) {
    val palette = YanTheme.palette
    var name by rememberSaveable { mutableStateOf("") }
    var privacy by rememberSaveable { mutableStateOf(1) }
    var capacity by rememberSaveable { mutableStateOf(5) }
    val canCreate = name.trim().isNotEmpty() && queueAudios.isNotEmpty() && !creating
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(20.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.background)
                    .border(1.dp, palette.border.copy(alpha = 0.8f), shape)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "创建一起听房间",
                            color = palette.textPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "众乐房 · 用当前播放队列初始化（最多 30 首）",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = palette.textSecondary,
                        )
                    }
                }
                Text(
                    text = "房间名称",
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                val fieldShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(fieldShape)
                        .background(palette.card.copy(alpha = 0.9f))
                        .border(1.dp, palette.border.copy(alpha = 0.8f), fieldShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (name.isBlank()) {
                        Text("例如：今晚一起听", color = palette.textTertiary, fontSize = 12.5.sp)
                    }
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it.take(40) },
                        singleLine = true,
                        textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = "房间类型",
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    YanChip(text = "公开房间", selected = privacy == 1, onClick = { privacy = 1 })
                    YanChip(text = "私密房间", selected = privacy == 2, onClick = { privacy = 2 })
                }
                if (privacy == 2) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "人数上限",
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        YanPillButton(
                            text = "−",
                            filled = false,
                            onClick = { capacity = (capacity - 1).coerceIn(2, 20) },
                        )
                        Text(
                            text = capacity.toString(),
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        YanPillButton(
                            text = "+",
                            filled = false,
                            onClick = { capacity = (capacity + 1).coerceIn(2, 20) },
                        )
                    }
                }
                Text(
                    text = if (queueAudios.isEmpty()) {
                        "当前播放队列中没有可播放歌曲，无法创建房间。请先播放歌曲。"
                    } else {
                        "将使用当前队列中的 ${queueAudios.size} 首歌曲；创建后可在房间页查看成员与远端播放状态。"
                    },
                    color = if (queueAudios.isEmpty()) palette.danger else palette.textSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    text = "说明：房间歌单可手动本机播放，或开启跟随与房间双向同步（本机对房间歌曲的播放/暂停/进度/切歌回传房间）；聊天与点歌已接入，当前创建的房间用于房间列表/歌单/成员/远端状态与会话流程。",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YanPillButton(
                        text = "取消",
                        filled = false,
                        onClick = onDismiss,
                    )
                    Spacer(Modifier.width(8.dp))
                    if (creating) {
                        Text("正在创建…", color = palette.textSecondary, fontSize = 12.sp)
                    } else if (canCreate) {
                        YanPillButton(
                            text = "创建",
                            onClick = { onCreate(name, privacy, capacity) },
                        )
                    } else {
                        Text("无法创建", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ListenTogetherMessageRow(message: ListenTogetherMessage) {
    val palette = YanTheme.palette
    if (message.system) {
        Text(
            text = message.text,
            color = palette.textTertiary,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = message.nickname,
                color = palette.accent,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (message.sentAtMs > 0L) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatTogetherClock(message.sentAtMs),
                    color = palette.textTertiary,
                    fontSize = 10.5.sp,
                )
            }
        }
        Text(
            text = message.text,
            color = palette.textPrimary,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}

private fun formatTogetherClock(ms: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))

private fun formatTogetherPosition(seconds: Double): String {
    val total = max(0L, seconds.toLong())
    val minutes = total / 60
    val remaining = total % 60
    return "%02d:%02d".format(minutes, remaining)
}

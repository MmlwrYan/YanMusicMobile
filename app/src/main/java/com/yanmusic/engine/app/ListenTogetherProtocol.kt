package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** 一起听（众乐房）音频引用：`mixSongId` 对齐桌面 `mixsongid/album_audio_id`。 */
data class ListenTogetherAudioRef(
    val hash: String,
    val mixSongId: String = "",
)

data class ListenTogetherTag(
    val id: String,
    val name: String,
)

data class ListenTogetherMemberPreview(
    val userId: String,
    val nickname: String,
    val avatarUrl: String = "",
    val studyStatus: Int = 0,
    /** 列表的 cover_urls 只公开头像，未公开用户身份。 */
    val anonymous: Boolean = false,
)

data class ListenTogetherMember(
    val userId: String,
    val nickname: String,
    val avatarUrl: String = "",
    val studyTime: Long = 0L,
    val memberType: Int? = null,
    val studyStatus: Int = 0,
    val anonymous: Boolean = false,
)

data class ListenTogetherRoom(
    val id: String,
    val name: String,
    val ownerId: String = "",
    val ownerName: String = "房主",
    val ownerAvatarUrl: String = "",
    val roomType: Int = 0,
    val memberCount: Int = 0,
    val memberLimit: Int? = null,
    val allowChat: Boolean = true,
    val channelId: String = "",
    val channelName: String = "",
    val currentSongName: String = "",
    val currentArtistName: String = "",
    val notice: String = "",
    val closed: Boolean = false,
    val closeReason: String = "",
    val tags: List<ListenTogetherTag> = emptyList(),
    /** 音乐风格标签（桌面 `musicStyles`）；房间筛选与标签行与 `tags` 合并使用。 */
    val musicStyles: List<ListenTogetherTag> = emptyList(),
    val memberPreviews: List<ListenTogetherMemberPreview> = emptyList(),
    val audios: List<ListenTogetherAudioRef> = emptyList(),
)

data class ListenTogetherRoomPage(
    val rooms: List<ListenTogetherRoom> = emptyList(),
    val total: Int = 0,
    val ended: Boolean = false,
    val notice: String = "",
)

data class ListenTogetherRemotePlayback(
    val hash: String,
    val mixSongId: String = "",
    /** 与桌面一致，单位为秒。 */
    val positionSeconds: Double,
    val playing: Boolean,
    val updatedAtMs: Long,
)

data class ListenTogetherSyncResult(
    val playback: ListenTogetherRemotePlayback? = null,
    val listVersion: String = "",
    val songs: List<ListenTogetherSong> = emptyList(),
)

/** 房间歌单中的一首歌：`track` 用标准版本身份展示；`roomHash` 是房间播放/同步使用的游标 hash。 */
data class ListenTogetherSong(
    val track: Track,
    val roomHash: String,
    val roomMixSongId: String = "",
)

data class ListenTogetherRoomSource(
    val roomId: String,
    val mixSongId: String,
    val roomHash: String,
)

/** 一起听房间聊天/系统消息；`type=801` 为普通聊天，其余为系统事件（进出房、切歌、点歌等）。 */
data class ListenTogetherMessage(
    val id: String,
    val userId: String = "",
    val nickname: String = "房间成员",
    val avatarUrl: String = "",
    val type: Int = 801,
    val text: String,
    val sentAtMs: Long = 0L,
    val system: Boolean = false,
    val online: Boolean = true,
)

/** 待唱点歌请求：`song` 用标准曲目身份，`requesterId` 用于房主同意/忽略时回传。 */
data class ListenTogetherSongOrder(
    val id: String,
    val song: ListenTogetherSong,
    val requesterId: String,
    val requesterName: String = "房间成员",
    val requesterAvatarUrl: String = "",
)

/** 本机用户操作映射到房间请求的结果；null 表示不转发（非当前房间曲目或歌单未加载）。 */
sealed interface ListenTogetherLocalForward {
    data class PlayPause(val playing: Boolean, val positionMs: Long) : ListenTogetherLocalForward
    data class Seek(val positionMs: Long) : ListenTogetherLocalForward
    data class Switch(val target: ListenTogetherSong, val listVersion: String) : ListenTogetherLocalForward

    val summary: String
        get() = when (this) {
            is PlayPause -> if (playing) "已把本机播放同步到房间" else "已把本机暂停同步到房间"
            is Seek -> "已把本机进度同步到房间"
            is Switch -> "已把本机切歌同步到房间：${target.track.title}"
        }
}

/**
 * 一起听（众乐房 roomType=0）协议：对齐桌面 `api/listenTogether.ts`、
 * `server/module/listen_together_{room,music}.js` 与 `utils/listenTogether.ts`。
 * 本轮只实现房间列表/详情/创建/初始化/加入/状态/心跳/离开/解散/成员/同步播放/
 * 播放地址/切歌/播放器操作与远端播放解析；聊天、点歌队列、歌单与自习室
 * （roomType=1）留待后续。这里不发请求，便于离线单测。
 */
object ListenTogetherProtocol {
    const val MUSIC_BIZ = "1009"
    const val DEFAULT_MUSIC_ROOM_BG =
        "https://youthimgbssdl.kugou.com/6e9cdcef8d163d06225d8cbeaa2f1ece.JPEG"
    const val GATEWAY_BASE = "https://gateway.kugou.com"
    const val MAX_CHAT_LENGTH = 200

    const val AUTH_ROOM = "/rmservice/v1/group/create"
    const val AUTH_JOIN = "/rmservice/v1/group/join"
    const val AUTH_STATE = "/rmservice/v1/group/info"
    const val AUTH_HEARTBEAT = "/rmservice/v1/group/heartbeat"
    const val AUTH_LEAVE = "/rmservice/v1/group/leave"
    const val AUTH_DISMISS = "/rmservice/v1/group/dismiss"
    const val AUTH_STATUS = "/rmservice/v1/user/get_status"
    const val AUTH_UPDATE_CHAT = "/rmservice/v1/group/update_info"
    const val CHAT_SEND = "/rmservice/v1/group/chat"
    const val CHAT_HISTORY = "/rmservice/v1/group/msg_history"
    const val MUSIC_ORDER_SONG = "/youth/v1/genting/order_song"
    const val MUSIC_SONG_ORDERS = "/youth/v1/genting/song_order_list"
    const val MUSIC_REMOVE_SONG = "/youth/v1/genting/remove_song"
    const val MUSIC_ADD = "/youth/v1/genting/music_add"
    const val MUSIC_LIST = "/youth/v2/genting/recommend"
    const val MUSIC_DETAIL = "/youth/v1/genting/get_musicroom_info"
    const val MUSIC_MEMBERS = "/youth/v1/genting/get_musicroom_member"
    const val MUSIC_INITIALIZE = "/youth/v1/genting/init_musicroom"
    const val MUSIC_SYNC_PLAYER = "/youth/v1/genting/music_sync_player"
    const val MUSIC_PLAYBACK_URL = "/youth/v1/genting/music_reqcmd"
    const val MUSIC_SWITCH_SONG = "/youth/v1/genting/music_sw"
    const val MUSIC_PLAYER_OPERATION = "/youth/v1/genting/music_player_opr"
    const val MUSIC_PLAYLIST = "/youth/v1/genting/music_fetch_list"
    const val MUSIC_RECENT_LIST = "/youth/v1/genting/music_recent_list"
    const val MUSIC_HISTORY = "/youth/v1/genting/history"
    const val SHARE_WEB_BASE_URL = "https://mmlwryan.github.io/YanMusic/share/"

    fun bizFor(roomType: Int): String = MUSIC_BIZ

    fun musicRoomListQuery(
        page: Int,
        pageSize: Int,
        tagId: String = "",
    ): Map<String, String> = linkedMapOf(
        "page" to (page.coerceAtLeast(1) - 1).toString(),
        "pagesize" to pageSize.coerceIn(1, 100).toString(),
        "loop_pick" to "0",
        "tags" to tagId.trim(),
        "room_biz" to MUSIC_BIZ,
    )

    fun musicRoomListBody(): JSONObject = JSONObject().put("data", JSONArray())

    /** 房间历史（“我的房间”）：`/youth/v1/genting/history` 仅接受 last_id。 */
    fun musicRoomHistoryQuery(lastId: Long = 0L): Map<String, String> =
        linkedMapOf("last_id" to lastId.coerceAtLeast(0L).toString())

    fun roomDetailQuery(roomId: String): Map<String, String> = linkedMapOf(
        "roomid" to roomId,
        "biz" to MUSIC_BIZ,
    )

    fun membersQuery(
        roomId: String,
        page: Int = 1,
        pageSize: Int = 100,
    ): Map<String, String> = linkedMapOf(
        "roomid" to roomId,
        "page" to page.coerceAtLeast(1).toString(),
        "pagesize" to pageSize.coerceIn(1, 100).toString(),
        "apiver" to "3",
    )

    fun playbackUrlQuery(): Map<String, String> = linkedMapOf(
        "page_id" to "147780134",
        "ppage_id" to "356753938",
    )

    fun syncPlayerQuery(roomId: String): Map<String, String> = linkedMapOf(
        "roomid" to roomId,
        "frm" to "2",
    )

    fun roomQuery(roomId: String): Map<String, String> = linkedMapOf("roomid" to roomId)

    private fun authFields(session: KugouSession): JSONObject = JSONObject().apply {
        put("userid", session.userId)
        put("token", session.token)
    }

    /**
     * 创建众乐房。`privacy=1` 时把 `global_collection_id`（可为空）放进 pass_through_data；
     * 否则在 body 上带 capacity。背景默认使用桌面默认图。
     */
    fun createBody(
        session: KugouSession,
        name: String,
        privacy: Int = 1,
        capacity: Int = 5,
        backgroundUrl: String = "",
    ): JSONObject {
        val bg = backgroundUrl.trim().ifBlank { DEFAULT_MUSIC_ROOM_BG }
        val passThrough = JSONObject().apply {
            put("room_privacy", privacy)
            put("cp_notice", 1)
            put("room_bg_content", JSONObject().apply {
                put("bg_img", bg)
                put("room_bg_type", "2")
            }.toString())
            if (privacy == 1) put("global_collection_id", "")
        }
        return authFields(session).apply {
            put("biz", MUSIC_BIZ)
            put("introduction", name.trim())
            put("pass_through_data", passThrough)
            if (privacy != 1) put("capacity", capacity.coerceAtLeast(1))
        }
    }

    fun joinBody(session: KugouSession, roomId: String): JSONObject = authFields(session).apply {
        put("biz", MUSIC_BIZ)
        put("groupid", roomId)
        put("pass_through_data", JSONObject().put("cp_notice", 1))
    }

    fun groupOperationBody(session: KugouSession, roomId: String): JSONObject = authFields(session).apply {
        put("biz", MUSIC_BIZ)
        put("groupid", roomId)
    }

    /** 房主修改房间聊天开关（桌面 `update_chat`：POST /rmservice/v1/group/update_info，switch.chat=1/2）。 */
    fun updateChatBody(session: KugouSession, roomId: String, allowChat: Boolean): JSONObject =
        groupOperationBody(session, roomId).apply {
            put("switch", JSONObject().put("chat", if (allowChat) 1 else 2))
        }

    /** 发送聊天消息（与桌面 `listen_together_chat` send 一致：msgtype=801，alert 为正文，最多 200 字）。 */
    fun chatSendBody(
        session: KugouSession,
        roomId: String,
        message: String,
        nickname: String = "",
        avatarUrl: String = "",
    ): JSONObject = authFields(session).apply {
        put("biz", MUSIC_BIZ)
        put("groupid", roomId)
        put("message", JSONObject().apply {
            put("msgtype", 801)
            put("nickname", nickname.trim().take(60))
            put("img", avatarUrl.trim())
            put("alert", message.trim().take(MAX_CHAT_LENGTH))
        })
    }

    /** 拉取聊天与系统消息历史（maxid 为上一页游标，0 表示最新一页）。 */
    fun chatHistoryBody(
        session: KugouSession,
        roomId: String,
        maxId: String = "0",
        pageSize: Int = 50,
    ): JSONObject = authFields(session).apply {
        put("biz", MUSIC_BIZ)
        put("groupid", roomId)
        put("maxid", maxId.ifBlank { "0" })
        put("pagesize", pageSize.coerceIn(1, 100))
    }

    /** 向房间点歌：使用标准曲目 hash 与 mixsongid/album_audio_id。 */
    fun orderSongBody(hash: String, mixSongId: String): JSONObject = JSONObject().apply {
        put("mixsongid", mixSongId)
        put("hash", hash)
    }

    fun songOrdersQuery(roomId: String): Map<String, String> = linkedMapOf("roomid" to roomId)

    fun removeSongBody(hash: String, mixSongId: String, requesterId: String): JSONObject =
        JSONObject().apply {
            put("mixsongid", mixSongId)
            put("hash", hash)
            put("order_userid", requesterId)
        }

    /** 房主处理点歌加入房间歌单（带 order_userid 时 action=4、query 附带 source=1）。 */
    fun musicAddBody(
        audios: List<ListenTogetherAudioRef>,
        listVersion: String = "",
        requesterId: String = "",
        action: Int = if (requesterId.isNotBlank()) 4 else 1,
        progressInfo: JSONObject? = null,
    ): JSONObject {
        val array = JSONArray()
        audios.take(50).forEach { audio ->
            val hash = audio.hash.trim()
            if (hash.isNotEmpty()) {
                array.put(
                    JSONObject().apply {
                        put("hash", hash)
                        put("mixsongid", audio.mixSongId)
                        put("fid", 0)
                    },
                )
            }
        }
        return JSONObject().apply {
            put("action", if (action == 4 || action == 1) action else 1)
            put("list_version", listVersion)
            put("sendall", 1)
            put("audios", array)
            if (progressInfo != null) put("progress_info", progressInfo)
        }
    }

    fun musicAddQuery(roomId: String, requesterId: String = ""): Map<String, String> =
        linkedMapOf<String, String>().apply {
            put("roomid", roomId)
            if (requesterId.isNotBlank()) {
                put("order_userid", requesterId)
                put("source", "1")
            }
        }

    /** 房主切换聊天开关后本地追加的系统消息（与桌面一致：type=821，居中展示）。 */
    fun chatSwitchMessage(roomId: String, userId: Long, nickname: String, allowChat: Boolean, nowMs: Long): ListenTogetherMessage =
        ListenTogetherMessage(
            id = "chat-switch:$roomId:${if (allowChat) 1 else 2}:$nowMs",
            userId = userId.toString(),
            nickname = nickname,
            type = 821,
            text = if (allowChat) "已开启聊天" else "已关闭聊天",
            sentAtMs = nowMs,
            system = true,
        )

    /** 解析待唱点歌列表（song_info + user_info），缺歌曲或 hash 的条目跳过；id 为申请人+曲目 hash。 */
    fun parseSongOrders(payload: Any?, roomId: String): List<ListenTogetherSongOrder> {
        val list = findOrderArray(unwrapData(payload), 0)
        val result = ArrayList<ListenTogetherSongOrder>()
        for (index in 0 until list.length()) {
            val record = asRecord(list.opt(index)) ?: continue
            val songRecord = asRecord(record.opt("song_info")) ?: continue
            val userRecord = asRecord(record.opt("user_info")) ?: JSONObject()
            val song = parseSong(songRecord, roomId) ?: continue
            val requesterId = readString(userRecord, "userid", "user_id", "uid")
            result.add(
                ListenTogetherSongOrder(
                    id = "$requesterId:${song.track.hash.lowercase()}",
                    song = song,
                    requesterId = requesterId,
                    requesterName = readString(userRecord, "nick_name", "nickname", "name")
                        .ifBlank { "房间成员" },
                    requesterAvatarUrl = readString(userRecord, "user_pic", "avatar", "img", "pic"),
                ),
            )
        }
        return result
    }

    private fun findOrderArray(value: Any?, depth: Int): JSONArray {
        if (depth > 5) return JSONArray()
        val parsed = parseJsonValue(value)
        if (parsed is JSONArray) {
            if (parsed.length() == 0) return parsed
            for (index in 0 until parsed.length()) {
                val record = asRecord(parsed.opt(index)) ?: continue
                if (record.has("song_info") || record.has("user_info")) return parsed
            }
            return JSONArray()
        }
        val record = parsed as? JSONObject ?: return JSONArray()
        val iterator = record.keys()
        while (iterator.hasNext()) {
            val nested = findOrderArray(record.opt(iterator.next()), depth + 1)
            if (nested.length() > 0) return nested
        }
        return JSONArray()
    }

    fun initializeBody(
        audios: List<ListenTogetherAudioRef>,
        progressInfo: JSONObject? = null,
    ): JSONObject {
        val array = JSONArray()
        audios.take(50).forEach { audio ->
            val hash = audio.hash.trim()
            if (hash.isNotEmpty()) {
                array.put(
                    JSONObject().apply {
                        put("hash", hash)
                        put("mixsongid", audio.mixSongId)
                        put("fid", 0)
                    },
                )
            }
        }
        return JSONObject().apply {
            put("sendall", 1)
            put("audios", array)
            if (progressInfo != null) put("progress_info", progressInfo)
        }
    }

    fun playbackUrlBody(
        session: KugouSession,
        roomId: String,
        audio: ListenTogetherAudioRef,
    ): JSONObject = authFields(session).apply {
        put("roomid", roomId)
        put("audio", JSONObject().apply {
            put("hash", audio.hash)
            put("mixsongid", audio.mixSongId)
        })
    }

    fun switchSongBody(
        roomId: String,
        audio: ListenTogetherAudioRef,
        listVersion: String = "",
        isAuto: Boolean = false,
    ): JSONObject = JSONObject().apply {
        put("act_type", 1)
        put("list_version", listVersion)
        put("is_auto", if (isAuto) "1" else "0")
        put("audio", JSONObject().apply {
            put("hash", audio.hash)
            put("mixsongid", audio.mixSongId)
        })
    }

    /** action=1 切播放模式；action=2 上报播放进度（秒，向下取整）；action=3 上报播放/暂停。 */
    fun playerOperationBody(
        action: Int,
        playMode: Int? = null,
        progressSeconds: Double? = null,
        playing: Boolean? = null,
    ): JSONObject = JSONObject().apply {
        put("action", action)
        when (action) {
            1 -> put("play_mode", (playMode ?: 1).coerceIn(1, 3))
            2 -> put("progress", maxOf(0L, progressSeconds?.toLong() ?: 0L))
            3 -> put("pause", if (playing == true) "1" else "2")
        }
    }

    fun errorMessage(code: Int, message: String = ""): String = when (code) {
        51002 -> "请先登录后再使用一起听"
        20003 -> "房间音乐配置不完整"
        20006 -> "账号当前已有未结束的众乐房会话"
        55004 -> "已达到房间创建上限，请先管理已有房间"
        55006, 20005 -> "房间不存在或已解散"
        20002 -> if (message.contains("群组") || message.contains("房间")) {
            "房间不存在或已解散"
        } else {
            "一起听服务暂不可用（20002）"
        }
        else -> if (code != 0) "一起听服务暂不可用（$code）" else ""
    }

    /**
     * 解析聊天/系统消息历史（对照桌面 `mapListenTogetherMessageList`）：兼容嵌套
     * `message/msg/content` 对象或扁平记录，`msgtype=801` 为聊天（正文取 alert/message/content/text），
     * 其余按桌面系统事件文案映射；缺正文的条目跳过，结果按时间升序。
     */
    fun parseMessageList(payload: Any?): List<ListenTogetherMessage> {
        val source = findMessageArray(unwrapData(payload), 0)
        val result = ArrayList<ListenTogetherMessage>()
        for (index in 0 until source.length()) {
            val record = asRecord(source.opt(index)) ?: continue
            val message = asRecord(record.opt("message"))
                ?: asRecord(record.opt("msg"))
                ?: asRecord(record.opt("content"))
                ?: record
            val type = readLong(message, "msgtype", "msg_type", "type").toInt().takeIf { it != 0 }
                ?: readLong(record, "msgtype", "msg_type", "type").toInt()
            val userId = readString(message, "userid", "uid").ifBlank { readString(record, "uid", "userid") }
            val nickname = readString(message, "nickname", "nick_name", "username", "user_name", "name")
                .ifBlank { "房间成员" }
            val text = if (type == 801) {
                readString(message, "alert", "message", "content", "text", "msg")
            } else {
                systemMessageText(message, type, nickname)
            }
            if (text.isBlank()) continue
            val rawTimestamp = readLong(record, "addtime", "timestamp", "time")
            val sentAtMs = if (rawTimestamp > 0 && rawTimestamp < 10_000_000_000L) rawTimestamp * 1000 else rawTimestamp
            result.add(
                ListenTogetherMessage(
                    id = readString(record, "msgid", "id").ifBlank { "$userId:$sentAtMs:$text" },
                    userId = userId,
                    nickname = nickname.take(60),
                    avatarUrl = readString(message, "img", "avatar", "avatar_url", "user_pic", "pic"),
                    type = type,
                    text = text.take(500),
                    sentAtMs = sentAtMs,
                    system = type != 801,
                    online = readBool(record, true, "is_online", "online"),
                ),
            )
        }
        return result.sortedBy { it.sentAtMs }
    }

    private fun findMessageArray(value: Any?, depth: Int): JSONArray {
        if (depth > 5) return JSONArray()
        val parsed = parseJsonValue(value)
        if (parsed is JSONArray) {
            if (parsed.length() == 0) return parsed
            if (parsed.opt(0) is JSONObject || parsed.opt(0) is String) return parsed
            return JSONArray()
        }
        val record = parsed as? JSONObject ?: return JSONArray()
        for (key in listOf("list", "messages", "msg_list", "msgs", "items")) {
            val nested = parseJsonValue(record.opt(key))
            if (nested is JSONArray) return nested
        }
        val iterator = record.keys()
        while (iterator.hasNext()) {
            val nested = findMessageArray(record.opt(iterator.next()), depth + 1)
            if (nested.length() > 0) return nested
        }
        return JSONArray()
    }

    /** 系统事件文案：上游已给 alert/content 时优先保留原文，否则按桌面 `getSystemMessageText` 映射。 */
    private fun systemMessageText(message: JSONObject, type: Int, nickname: String): String {
        val flag = readString(message, "flag_name")
        val target = readString(message, "flag_nickname")
        val alert = readString(message, "alert", "content", "text", "title", "prompt")
        if (alert.isNotEmpty()) return alert
        val action = readLong(message, "action", "event").toInt()
        val songName = readString(message, "songname", "song_name")
        return when (type) {
            2001 -> "$nickname 开始了学习"
            2002 -> "$nickname 结束了学习"
            2003 -> if (target.isNotEmpty()) {
                "$nickname 向 $target 的 Flag「${flag.ifBlank { "专注学习" }}」递了奶茶"
            } else {
                "$nickname 为「${flag.ifBlank { "专注学习" }}」递了奶茶"
            }
            2004 -> "$nickname 进入了房间"
            2005 -> "$nickname 离开了房间"
            2006 -> "$nickname 暂停了学习"
            2007 -> "$nickname 恢复了学习"
            2008 -> "房间信息已更新"
            2009 -> "房间歌单已更新"
            2010 -> "$nickname 立下了 Flag「${flag.ifBlank { "专注学习" }}」"
            810 -> if (action == 2) "$nickname 离开了房间" else "$nickname 进入了房间"
            820 -> "房主已结束一起听"
            821 -> {
                val roomSwitch = asRecord(message.opt("switch"))
                when (readOptionalLong(roomSwitch ?: JSONObject(), "chat")?.toInt()) {
                    1 -> "已开启聊天"
                    2 -> "已关闭聊天"
                    else -> "房间信息已更新"
                }
            }
            830 -> "$nickname 更新了房间成员设置"
            3001 -> "房主开始了一起听"
            3002 -> "房主结束了一起听"
            3003 -> "房间歌单已更新"
            3004 -> if (songName.isNotEmpty()) "已切换至《$songName》" else "房主切换了歌曲"
            3005 -> "房间播放状态已更新"
            4001 -> "${nickname}已加入一起听"
            4002 -> "$nickname 离开了房间"
            4003 -> "$nickname 为房间打了 call"
            4004 -> if (songName.isNotEmpty()) "$nickname 收藏了《$songName》" else "$nickname 收藏了歌曲"
            4005 -> "$nickname 关注了房主"
            5100 -> if (songName.isNotEmpty()) "$nickname 点播了《$songName》" else "$nickname 发起了点歌请求"
            else -> if (flag.isNotEmpty()) "$nickname：$flag" else "$nickname 更新了房间状态"
        }
    }

    fun parseJsonValue(value: Any?): Any? {
        if (value !is String) return value
        val text = value.trim()
        if (text.isEmpty() || (!text.startsWith("{") && !text.startsWith("["))) return value
        return runCatching { JSONTokener(text).nextValue() }.getOrNull() ?: value
    }

    private fun asRecord(value: Any?): JSONObject? = parseJsonValue(value) as? JSONObject

    private fun asArray(value: Any?): JSONArray? = parseJsonValue(value) as? JSONArray

    private fun unwrapData(payload: Any?): Any? {
        var value = parseJsonValue(payload)
        repeat(5) {
            val record = asRecord(value) ?: return value
            if (!record.has("data")) return value
            value = parseJsonValue(record.opt("data"))
        }
        return value
    }

    private fun mergeRecords(vararg records: JSONObject): JSONObject {
        val result = JSONObject()
        for (record in records) {
            val iterator = record.keys()
            while (iterator.hasNext()) {
                val key = iterator.next()
                result.put(key, record.opt(key))
            }
        }
        return result
    }

    private fun nestedRecord(record: JSONObject, key: String): JSONObject =
        asRecord(record.opt(key)) ?: JSONObject()

    private fun mergeNestedRecord(record: JSONObject): JSONObject = mergeRecords(
        nestedRecord(record, "album_info"),
        nestedRecord(record, "audio"),
        nestedRecord(record, "audio_info"),
        nestedRecord(record, "song_info"),
        nestedRecord(record, "base"),
        record,
    )

    private fun findList(value: Any?, depth: Int = 0): JSONArray {
        if (depth > 4) return JSONArray()
        val parsed = parseJsonValue(value)
        asArray(parsed)?.let { return it }
        val record = asRecord(parsed) ?: return JSONArray()
        for (key in listOf(
            "list", "songs", "audios", "items", "members", "member_list",
            "user_list", "audio_list", "music_list",
        )) {
            asArray(record.opt(key))?.let { return it }
        }
        for (key in listOf("info", "room_info", "member_info")) {
            if (!record.has(key)) continue
            val nested = findList(record.opt(key), depth + 1)
            if (nested.length() > 0) return nested
        }
        return JSONArray()
    }

    private fun dataList(payload: Any?): JSONArray = findList(unwrapData(payload))

    private fun readString(record: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val value = record.opt(key) ?: continue
            if (value is String || value is Number) {
                val text = value.toString().trim()
                if (text.isNotEmpty()) return text
            }
        }
        return ""
    }

    private fun readLong(record: JSONObject, vararg keys: String): Long {
        for (key in keys) {
            val value = record.opt(key) ?: continue
            val parsed = when (value) {
                is Number -> value.toLong()
                is String -> value.trim().toLongOrNull() ?: value.trim().toDoubleOrNull()?.toLong()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return 0L
    }

    private fun readDouble(record: JSONObject, vararg keys: String): Double {
        for (key in keys) {
            val value = record.opt(key) ?: continue
            val parsed = when (value) {
                is Number -> value.toDouble()
                is String -> value.trim().toDoubleOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return 0.0
    }

    private fun readOptionalLong(record: JSONObject, vararg keys: String): Long? {
        for (key in keys) {
            if (!record.has(key)) continue
            val value = record.opt(key)
            val parsed = when (value) {
                is Number -> value.toLong()
                is String -> value.trim().toLongOrNull() ?: value.trim().toDoubleOrNull()?.toLong()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return null
    }

    private fun readOptionalInt(record: JSONObject, vararg keys: String): Int? =
        readOptionalLong(record, *keys)?.toInt()

    private fun readBool(record: JSONObject, fallback: Boolean, vararg keys: String): Boolean {
        for (key in keys) {
            val value = record.opt(key) ?: continue
            when (value) {
                is Boolean -> return value
                is Number -> return value.toInt() != 0
                is String -> {
                    val normalized = value.trim().lowercase()
                    if (normalized == "1" || normalized == "true") return true
                    if (normalized == "0" || normalized == "false") return false
                }
            }
        }
        return fallback
    }

    private fun parseTag(value: Any?): ListenTogetherTag? {
        val record = asRecord(value) ?: return null
        val id = readString(record, "tag_id", "music_style_id", "fm_id", "id")
        val name = readString(record, "tag_name", "music_style_name", "name")
        if (id.isEmpty() && name.isEmpty()) return null
        return ListenTogetherTag(id, name)
    }

    private fun parseTagList(value: Any?): List<ListenTogetherTag> {
        val array = asArray(value) ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                parseTag(array.opt(index))?.let(::add)
            }
        }
    }

    private fun parseAudioRef(value: Any?): ListenTogetherAudioRef? {
        val record = asRecord(value) ?: return null
        val hash = readString(record, "hash", "file_hash", "audio_hash")
        if (hash.isEmpty()) return null
        return ListenTogetherAudioRef(
            hash = hash,
            mixSongId = readString(record, "mixsongid", "mixSongId", "mix_song_id", "album_audio_id", "audio_id"),
        )
    }

    private fun parseMemberPreview(value: Any?): ListenTogetherMemberPreview? {
        val source = asRecord(value) ?: return null
        val record = mergeRecords(
            nestedRecord(source, "user_info"),
            nestedRecord(source, "member_info"),
            source,
        )
        val userId = readString(record, "userid", "user_id", "uid", "id")
        if (userId.isEmpty()) return null
        return ListenTogetherMemberPreview(
            userId = userId,
            nickname = readString(record, "nick_name", "nickname", "username", "user_name", "name")
                .ifBlank { "房间成员" },
            avatarUrl = readString(record, "user_pic", "avatar", "headimg", "head_img", "img", "pic"),
            studyStatus = readLong(record, "study_status").toInt(),
        )
    }

    private fun parseAvatarOnlyPreview(value: Any?, index: Int): ListenTogetherMemberPreview? {
        val avatarUrl = if (value is String) {
            value.trim()
        } else {
            val record = asRecord(value) ?: return null
            readString(record, "url", "avatar", "user_pic", "pic")
        }
        if (avatarUrl.isEmpty()) return null
        return ListenTogetherMemberPreview(
            userId = "avatar:$index:$avatarUrl",
            nickname = "在线听众",
            avatarUrl = avatarUrl,
            studyStatus = 1,
            anonymous = true,
        )
    }

    private fun mergeMemberPreviews(
        structured: List<ListenTogetherMemberPreview>,
        avatarOnly: List<ListenTogetherMemberPreview>,
    ): List<ListenTogetherMemberPreview> {
        val result = mutableListOf<ListenTogetherMemberPreview>()
        for (member in structured + avatarOnly) {
            val sameUser = result.any {
                !it.anonymous && !member.anonymous && it.userId == member.userId
            }
            val sameAvatar = member.avatarUrl.isNotEmpty() && result.any { it.avatarUrl == member.avatarUrl }
            if (!sameUser && !sameAvatar) result += member
        }
        return result
    }

    fun parseRoom(value: Any?, forcedRoomType: Int? = null): ListenTogetherRoom? {
        val source = asRecord(value) ?: return null
        val extraRoom = asRecord(source.opt("extra_room_info")) ?: JSONObject()
        val record = mergeRecords(
            extraRoom,
            nestedRecord(source, "room_info"),
            nestedRecord(source, "base_info"),
            source,
        )
        val ownerRecord = mergeRecords(
            nestedRecord(source, "user_info"),
            nestedRecord(source, "owner_info"),
        )
        val songRecord = mergeRecords(
            nestedRecord(source, "current_audio"),
            nestedRecord(source, "audio"),
            nestedRecord(source, "song_info"),
        )
        val switchRecord = asRecord(record.opt("switch")) ?: JSONObject()
        val chatSwitch = readOptionalInt(switchRecord, "chat")
        val structured = mutableListOf<ListenTogetherMemberPreview>()
        for (key in listOf("member_list", "members", "user_list", "online_user_list")) {
            val array = asArray(record.opt(key)) ?: continue
            for (index in 0 until array.length()) {
                parseMemberPreview(array.opt(index))?.let(structured::add)
            }
        }
        val avatarOnly = mutableListOf<ListenTogetherMemberPreview>()
        asArray(record.opt("cover_urls"))?.let { array ->
            for (index in 0 until array.length()) {
                parseAvatarOnlyPreview(array.opt(index), index)?.let(avatarOnly::add)
            }
        }
        val memberPreviews = mergeMemberPreviews(structured, avatarOnly)
        val currentAudio = parseAudioRef(mergeRecords(record, songRecord))
        val audios = buildList {
            asArray(record.opt("audios"))?.let { array ->
                for (index in 0 until array.length()) {
                    parseAudioRef(array.opt(index))?.let(::add)
                }
            }
            currentAudio?.let(::add)
        }.distinctBy { it.hash }
        val ownerId = readString(ownerRecord, "userid", "owner_id", "uid").ifBlank {
            readString(record, "userid", "owner_id", "uid")
        }
        val ownerName = readString(ownerRecord, "nick_name", "nickname", "owner_name").ifBlank {
            readString(record, "nick_name", "nickname", "owner_name")
        }.ifBlank { "房主" }
        val authors = asArray(songRecord.opt("authors"))?.let { array ->
            buildList {
                for (index in 0 until array.length()) {
                    asRecord(array.opt(index))?.let { author ->
                        readString(author, "author_name", "name").takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }.joinToString("、")
        }.orEmpty()
        val tags = mutableListOf<ListenTogetherTag>()
        parseTagList(record.opt("tag_list")).forEach { tag ->
            if (tags.none { it.id == tag.id && it.name == tag.name }) tags += tag
        }
        parseTag(record)?.let { tag ->
            if (tags.none { it.id == tag.id && it.name == tag.name }) tags += tag
        }
        val musicStyles = mutableListOf<ListenTogetherTag>()
        parseTagList(record.opt("music_style_list")).forEach { tag ->
            if (musicStyles.none { it.id == tag.id && it.name == tag.name }) musicStyles += tag
        }
        if (musicStyles.isEmpty()) {
            // 桌面：music_style 为逗号分隔的 id，名称优先取已知学习室风格名与已解析标签名。
            readString(record, "music_style").split(',').forEach { raw ->
                val id = raw.trim()
                if (id.isEmpty()) return@forEach
                val name = MUSIC_STYLE_NAMES[id]
                    ?: tags.firstOrNull { it.id == id }?.name
                    ?: id
                if (musicStyles.none { it.id == id && it.name == name }) {
                    musicStyles += ListenTogetherTag(id, name)
                }
            }
        }
        val sourceRoomType = readOptionalInt(record, "room_type")
        val roomType = forcedRoomType ?: sourceRoomType ?: 1
        val memberCount = readOptionalLong(
            record, "member_count", "online_count", "online_user_count", "all_user_count", "member_num",
        )?.toInt() ?: memberPreviews.size
        val hidden = readOptionalInt(record, "is_hide")
        val roomStatus = readOptionalInt(record, "room_status")
        val closed = when {
            hidden != null -> hidden == 1
            roomStatus != null -> roomStatus == 0
            else -> false
        }
        val id = readString(record, "room_id", "roomid", "groupid", "id")
        return ListenTogetherRoom(
            id = id,
            name = readString(record, "room_name", "room_theme", "name").ifBlank {
                if (roomType == 0) "${ownerName}的众乐房" else "自习室"
            },
            ownerId = ownerId,
            ownerName = ownerName,
            ownerAvatarUrl = readString(ownerRecord, "user_pic", "avatar", "img").ifBlank {
                readString(record, "user_pic", "avatar", "img")
            },
            roomType = roomType,
            memberCount = memberCount,
            memberLimit = readOptionalInt(record, "member_limit"),
            allowChat = chatSwitch?.let { it == 1 } ?: readBool(record, true, "allow_chat"),
            channelId = readString(record, "global_collection_id", "channel_id"),
            channelName = readString(record, "channel_name"),
            currentSongName = readString(songRecord, "song_name", "songname", "audio_name").ifBlank {
                readString(record, "songname", "ori_audio_name", "audio_name")
            },
            currentArtistName = authors.ifBlank {
                readString(songRecord, "author_name", "singer_name", "singername")
            }.ifBlank {
                readString(record, "author_name", "singer_name", "singername")
            },
            notice = readString(record, "room_notice", "notice"),
            closed = closed,
            closeReason = readString(record, "show_msg", "close_reason", "closeReason"),
            tags = tags,
            musicStyles = musicStyles,
            memberPreviews = memberPreviews,
            audios = audios,
        )
    }

    fun parseRoomList(payload: Any?, roomType: Int = 0): List<ListenTogetherRoom> {
        val array = dataList(payload)
        val result = mutableListOf<ListenTogetherRoom>()
        for (index in 0 until array.length()) {
            val room = parseRoom(array.opt(index), roomType) ?: continue
            if (room.id.isNotEmpty() && !room.closed) result += room
        }
        return result
    }

    fun parseRoomPage(payload: Any?, roomType: Int = 0): ListenTogetherRoomPage {
        val data = asRecord(unwrapData(payload)) ?: JSONObject()
        return ListenTogetherRoomPage(
            rooms = parseRoomList(payload, roomType),
            total = readLong(data, "total").toInt(),
            ended = readBool(data, false, "is_end"),
            notice = readString(data, "notice_content"),
        )
    }

    fun parseRoomDetail(payload: Any?, roomType: Int = 0): ListenTogetherRoom? {
        val data = asRecord(unwrapData(payload)) ?: return null
        return parseRoom(data, roomType)?.takeIf { it.id.isNotEmpty() }
    }

    fun parseMembers(payload: Any?, memberType: Int? = null): List<ListenTogetherMember> {
        val array = dataList(payload)
        return buildList {
            for (index in 0 until array.length()) {
                val preview = parseMemberPreview(array.opt(index)) ?: continue
                val record = asRecord(array.opt(index)) ?: continue
                add(
                    ListenTogetherMember(
                        userId = preview.userId,
                        nickname = preview.nickname,
                        avatarUrl = preview.avatarUrl,
                        studyTime = readLong(record, "study_time"),
                        memberType = memberType ?: readOptionalInt(record, "member_type"),
                        studyStatus = preview.studyStatus,
                        anonymous = preview.anonymous,
                    ),
                )
            }
        }
    }

    private fun findPlaybackRecord(value: Any?, depth: Int = 0): JSONObject? {
        if (depth > 5) return null
        val record = asRecord(value) ?: return null
        val merged = mergeNestedRecord(record)
        val hasTrack = readString(merged, "hash", "file_hash", "audio_hash", "cur_song").isNotEmpty()
        val hasPosition = listOf(
            "progress", "play_progress", "current_time", "current_position", "position",
            "play_pos", "play_time", "pos", "offset",
        ).any { merged.has(it) }
        if (hasTrack || hasPosition) return merged
        for (key in listOf(
            "data", "player", "play_info", "progress_info", "current_audio", "audio", "song", "info",
        )) {
            if (!record.has(key)) continue
            val nested = findPlaybackRecord(record.opt(key), depth + 1) ?: continue
            return mergeRecords(record, nested)
        }
        return null
    }

    fun parseRemotePlayback(payload: Any?, nowMs: Long): ListenTogetherRemotePlayback? {
        val record = findPlaybackRecord(unwrapData(payload)) ?: return null
        val hash = readString(record, "hash", "file_hash", "audio_hash", "cur_song")
        if (hash.isEmpty()) return null
        var position = readDouble(
            record, "progress", "play_progress", "current_time", "current_position", "position",
            "play_pos", "play_time", "pos", "offset",
        )
        if (position > 10_000) position /= 1000.0
        val state = readString(record, "play_status", "playstate", "state", "status").lowercase()
        val paused = state == "pause" || state == "paused" || state == "0"
        val pauseCode = readOptionalInt(record, "pause")
        val rawTimestamp = readLong(record, "timestamp", "server_timestamp", "server_time", "update_time")
        val normalizedTimestamp = if (rawTimestamp > 0 && rawTimestamp < 10_000_000_000L) {
            rawTimestamp * 1000
        } else {
            rawTimestamp
        }
        val snapshotAt = if (normalizedTimestamp > 0 && kotlin.math.abs(nowMs - normalizedTimestamp) <= 60_000L) {
            normalizedTimestamp
        } else {
            nowMs
        }
        return ListenTogetherRemotePlayback(
            hash = hash,
            mixSongId = readString(record, "mixsongid", "mix_song_id", "album_audio_id", "audio_id"),
            positionSeconds = position.coerceAtLeast(0.0),
            playing = pauseCode?.let { it == 1 }
                ?: (!paused && readBool(record, true, "is_playing", "isplay", "playing")),
            updatedAtMs = snapshotAt,
        )
    }

    /** 远端快照的当前估算播放位置（毫秒）：播放中按快照时间与当前时间补 elapsed，暂停时保持快照位置。 */
    fun expectedRemotePositionMs(playback: ListenTogetherRemotePlayback, nowMs: Long): Long {
        val baseMs = playback.positionSeconds.coerceAtLeast(0.0) * 1000.0
        val elapsedMs = if (playback.playing) {
            (nowMs - playback.updatedAtMs).coerceAtLeast(0L)
        } else {
            0L
        }
        return (baseMs + elapsedMs).toLong().coerceAtLeast(0L)
    }

    /**
     * 把本机用户控制映射为一起听房间请求；仅当曲目属于当前房间且仍在已加载歌单中时转发。
     * 歌单尚未加载、曲目不是 `room:<roomId>:...` 或来自其他房间时返回 null（不误回传）。
     */
    fun localForwardFor(
        action: LocalPlaybackAction,
        roomId: String,
        songs: List<ListenTogetherSong>,
        listVersion: String,
    ): ListenTogetherLocalForward? {
        if (roomId.isBlank()) return null
        val source = roomSourceFromTrackId(action.trackId) ?: return null
        if (source.roomId != roomId) return null
        val index = songs.indexOfFirst { it.track.id == action.trackId }
        if (index < 0) return null
        val positionMs = action.positionMs.coerceAtLeast(0L)
        return when (action.kind) {
            LocalPlaybackActionKind.PLAY -> ListenTogetherLocalForward.PlayPause(true, positionMs)
            LocalPlaybackActionKind.PAUSE -> ListenTogetherLocalForward.PlayPause(false, positionMs)
            LocalPlaybackActionKind.SEEK -> ListenTogetherLocalForward.Seek(positionMs)
            LocalPlaybackActionKind.SWITCH -> ListenTogetherLocalForward.Switch(songs[index], listVersion)
        }
    }

    /** 房间歌单的上一首/下一首索引（循环）；歌单为空返回 -1，当前未知时下一首从 0、上一首从末尾。 */
    fun adjacentSongIndex(currentIndex: Int, size: Int, forward: Boolean): Int {
        if (size <= 0) return -1
        val base = if (currentIndex in 0 until size) {
            currentIndex
        } else {
            if (forward) -1 else 0
        }
        return if (forward) {
            (base + 1) % size
        } else {
            (base - 1 + size) % size
        }
    }

    /** 桌面 `STUDY_MUSIC_STYLE_NAMES`：详情里 `music_style` 分隔 id 的已知名称。 */
    private val MUSIC_STYLE_NAMES = mapOf(
        "5" to "杂食",
        "10" to "轻音乐",
        "29" to "治愈",
        "32" to "安静",
        "37" to "元气",
    )

    /** 标签键与桌面一致：`${id}:${name}`。 */
    fun tagKeyOf(tag: ListenTogetherTag): String = "${tag.id}:${tag.name}"

    /** 房间的全部内容标签 + 音乐风格（去重），用于标签行与筛选。 */
    fun allTags(room: ListenTogetherRoom): List<ListenTogetherTag> =
        (room.tags + room.musicStyles).distinctBy { tagKeyOf(it) }

    data class RoomTagCount(val key: String, val name: String, val count: Int)

    /** 已加载房间的标签及出现次数：次数降序、同次数按名称排序（对齐桌面 `roomTags`）。 */
    fun roomTagCounts(rooms: List<ListenTogetherRoom>): List<RoomTagCount> {
        val counts = LinkedHashMap<String, RoomTagCount>()
        rooms.forEach { room ->
            allTags(room).forEach { tag ->
                val key = tagKeyOf(tag)
                val current = counts[key]
                counts[key] = RoomTagCount(
                    key = key,
                    name = tag.name.ifBlank { tag.id },
                    count = (current?.count ?: 0) + 1,
                )
            }
        }
        return counts.values.sortedWith(
            compareByDescending<RoomTagCount> { it.count }.thenBy { it.name },
        )
    }

    /**
     * 客户端筛选已加载的房间（对齐桌面 `filteredRooms`）：标签精确匹配 `${id}:${name}`；
     * 搜索忽略大小写，匹配房间名、房主、频道、当前歌曲/歌手与标签名。空条件返回全部。
     */
    fun filterRooms(
        rooms: List<ListenTogetherRoom>,
        query: String,
        selectedTagKey: String = "",
    ): List<ListenTogetherRoom> {
        val keyword = query.trim().lowercase()
        return rooms.filter { room ->
            val tags = allTags(room)
            val tagOk = selectedTagKey.isBlank() || tags.any { tagKeyOf(it) == selectedTagKey }
            if (!tagOk) return@filter false
            if (keyword.isEmpty()) return@filter true
            listOf(
                room.name,
                room.ownerName,
                room.channelName,
                room.currentSongName,
                room.currentArtistName,
            ).plus(tags.map { it.name }).any { it.lowercase().contains(keyword) }
        }
    }

    /**
     * 房间分享链接：对齐桌面 `shared/share.ts` 的 `buildShareWebUrl`（listen-together 带
     * roomType/roomName，因此使用 `?target=yanmusic://listen-together/<id>?...` 形式）。
     */
    fun roomShareUrl(room: ListenTogetherRoom): String {
        val id = room.id.trim()
        if (id.isEmpty()) return ""
        val target = "yanmusic://listen-together/${encodeSharePart(id)}" +
            "?roomType=${room.roomType}&roomName=${encodeSharePart(room.name.trim())}"
        return "$SHARE_WEB_BASE_URL?target=${encodeSharePart(target)}"
    }

    /** 房间分享文案：与桌面 `buildShareText` 同结构（分享者 + 一起听 + 房间名 + 链接）。 */
    fun roomShareText(room: ListenTogetherRoom, sharer: String): String {
        val url = roomShareUrl(room)
        if (url.isEmpty()) return ""
        val name = room.name.trim()
        val who = sharer.trim().ifEmpty { "YanMusic" }
        return "$who 给你分享了一起听${if (name.isNotEmpty()) "「$name」" else ""}，快去看看吧\n$url"
    }

    private fun encodeSharePart(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    /** 创建/加入/状态响应的房间 ID：优先直接字段，再递归嵌套对象，绝不把 join_time 等数字当 ID。 */
    fun extractRoomId(payload: Any?): String = extractRoomIdRecursive(payload, 0)

    private fun extractRoomIdRecursive(value: Any?, depth: Int): String {
        if (depth > 6) return ""
        val parsed = parseJsonValue(value)
        if (depth == 0 && (parsed is String || parsed is Number)) return parsed.toString().trim()
        val record = asRecord(parsed) ?: return ""
        readString(record, "groupid", "group_id", "room_id", "roomid").takeIf { it.isNotEmpty() }?.let { return it }
        val iterator = record.keys()
        while (iterator.hasNext()) {
            val nested = record.opt(iterator.next())
            if (nested is JSONObject || (nested is String && nested.trim().startsWith("{"))) {
                extractRoomIdRecursive(nested, depth + 1).takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return ""
    }

    fun isRoomLive(payload: Any?): Boolean = readNestedFlag(payload, "room_state", 0)

    private fun readNestedFlag(payload: Any?, key: String, depth: Int): Boolean {
        if (depth > 6) return false
        val parsed = parseJsonValue(payload)
        when (parsed) {
            is JSONArray -> {
                for (index in 0 until parsed.length()) {
                    if (readNestedFlag(parsed.opt(index), key, depth + 1)) return true
                }
                return false
            }
            is JSONObject -> {
                if (parsed.has(key)) {
                    val value = parsed.opt(key)
                    if (value is Boolean && value) return true
                    if (value is Number && value.toInt() == 1) return true
                    if (value is String && (value == "1" || value.equals("true", ignoreCase = true))) return true
                }
                val iterator = parsed.keys()
                while (iterator.hasNext()) {
                    if (readNestedFlag(parsed.opt(iterator.next()), key, depth + 1)) return true
                }
                return false
            }
            else -> return false
        }
    }

    fun readNestedString(payload: Any?, vararg keys: String): String =
        readNestedStringRecursive(payload, keys.toList(), 0)

    private fun readNestedStringRecursive(payload: Any?, keys: List<String>, depth: Int): String {
        if (depth > 6) return ""
        val parsed = parseJsonValue(payload)
        return when (parsed) {
            is JSONObject -> {
                for (key in keys) {
                    val value = parsed.opt(key)
                    if (value is String && value.trim().isNotEmpty()) return value.trim()
                    if (value is Number) return value.toString()
                }
                val iterator = parsed.keys()
                while (iterator.hasNext()) {
                    val found = readNestedStringRecursive(parsed.opt(iterator.next()), keys, depth + 1)
                    if (found.isNotEmpty()) return found
                }
                ""
            }
            is JSONArray -> {
                for (index in 0 until parsed.length()) {
                    val found = readNestedStringRecursive(parsed.opt(index), keys, depth + 1)
                    if (found.isNotEmpty()) return found
                }
                ""
            }
            else -> ""
        }
    }

    fun extractPlaybackUrl(payload: Any?): String {
        val url = readNestedString(payload, "url", "play_url", "playurl")
        return url.takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
    }

    /** 由当前播放队列生成房间初始音频引用（与桌面 toListenTogetherAudioRefs 同语义）。 */
    fun audioRefsFromTracks(tracks: List<Track>, limit: Int = 30): List<ListenTogetherAudioRef> =
        tracks.asSequence()
            .filter { !it.isLocal && it.hash.isNotBlank() }
            .take(limit)
            .map { ListenTogetherAudioRef(hash = it.hash.trim(), mixSongId = it.albumAudioId) }
            .toList()

    fun isOwner(room: ListenTogetherRoom, userId: Long?): Boolean =
        userId != null && room.ownerId == userId.toString()

    /** 解析 music_fetch_list / 同步响应中的房间歌曲数组，最多保留调用方传入的 data。 */
    fun parseSongList(payload: Any?, roomId: String): List<ListenTogetherSong> {
        val array = findSongArray(unwrapData(payload))
        val result = mutableListOf<ListenTogetherSong>()
        for (index in 0 until array.length()) {
            parseSong(array.opt(index), roomId)?.let(result::add)
        }
        return result.distinctBy { it.roomHash.lowercase() }
    }

    fun parseSong(value: Any?, roomId: String): ListenTogetherSong? {
        val source = asRecord(value) ?: return null
        val record = mergeNestedRecord(source)
        val standardHash = readString(record, "hash", "file_hash", "audio_hash").lowercase()
        val originalHash = readString(
            record,
            "original_hash",
            "genting_hash",
            "originalHash",
        )
        val roomHash = originalHash.ifBlank { standardHash }
        val hash = standardHash.ifBlank { roomHash }
        if (hash.isEmpty()) return null
        val mixSongId = readString(
            record,
            "mixsongid",
            "mixSongId",
            "mix_song_id",
            "album_audio_id",
            "albumAudioId",
            "original_album_audio_id",
            "genting_album_audio_id",
            "audio_id",
        )
        val title = readString(
            record,
            "songname",
            "song_name",
            "title",
            "ori_audio_name",
            "audio_name",
            "filename",
            "name",
        ).ifBlank { "房间歌曲" }
        val authors = asArray(record.opt("authors"))?.let { array ->
            buildList {
                for (index in 0 until array.length()) {
                    asRecord(array.opt(index))?.let { author ->
                        readString(author, "author_name", "name").takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }.joinToString("、")
        }.orEmpty()
        val rawArtist = authors.ifBlank {
            readString(record, "author_name", "singername", "singer_name", "artist", "author")
        }
        val artist = rawArtist.takeUnless { it == "一起听" || it == "未知歌手" }.orEmpty().ifBlank { "未知歌手" }
        val album = readString(record, "album_name", "albumName", "album", "albumname")
        val rawDuration = readLong(record, "duration", "timelength", "time_length")
        val durationMs = when {
            rawDuration <= 0L -> 0L
            rawDuration > 10_000L -> rawDuration
            else -> rawDuration * 1000L
        }
        val cover = readString(
            record,
            "img",
            "cover",
            "cover_url",
            "coverUrl",
            "album_img",
            "album_sizable_cover",
            "sizable_cover",
            "cover_pic",
            "union_cover",
            "pic",
        ).replace("{size}", "400")
        val track = Track(
            id = roomTrackId(roomId, mixSongId, roomHash),
            title = title.take(200),
            artist = artist.take(200),
            album = album.take(200),
            durationMs = durationMs,
            hash = hash,
            coverUrl = if (cover.isBlank()) "" else KugouClient.cleanCoverUrl(cover),
            albumId = readString(record, "album_id", "albumId", "albumid"),
            albumAudioId = mixSongId,
        )
        return ListenTogetherSong(track = track, roomHash = roomHash, roomMixSongId = mixSongId)
    }

    /** 房间源曲目 id：`room:<roomId>:<mixSongId>:<roomHash>`（均为数字/十六进制，无冒号）。 */
    fun roomTrackId(roomId: String, mixSongId: String, roomHash: String): String =
        "room:$roomId:$mixSongId:$roomHash"

    fun roomSourceFromTrackId(trackId: String?): ListenTogetherRoomSource? {
        val parts = trackId?.split(":", limit = 4) ?: return null
        if (parts.size != 4 || parts[0] != "room") return null
        if (parts[1].isBlank() || parts[3].isBlank()) return null
        return ListenTogetherRoomSource(
            roomId = parts[1],
            mixSongId = parts[2],
            roomHash = parts[3],
        )
    }

    /** 桌面会跳过 KGS/KGM/KGMA/KGG/VPR 私有加密源；Android 直接按不可播放处理。 */
    fun isPrivateKugouAudioUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return listOf(".kgs", ".kgm", ".kgma", ".kgg", ".vpr").any { path.endsWith(it) }
    }

    private fun arrayHasSongObjects(array: JSONArray): Boolean {
        for (index in 0 until array.length()) {
            val record = asRecord(array.opt(index)) ?: continue
            val merged = mergeNestedRecord(record)
            if (readString(
                    merged,
                    "hash",
                    "file_hash",
                    "audio_hash",
                    "original_hash",
                    "genting_hash",
                ).isNotEmpty()
            ) {
                return true
            }
        }
        return false
    }

    private fun findSongArray(value: Any?, depth: Int = 0): JSONArray {
        if (depth > 5) return JSONArray()
        val parsed = parseJsonValue(value)
        if (parsed is JSONArray) {
            if (arrayHasSongObjects(parsed)) return parsed
            for (index in 0 until parsed.length()) {
                val nested = findSongArray(parsed.opt(index), depth + 1)
                if (nested.length() > 0) return nested
            }
            return JSONArray()
        }
        val record = asRecord(parsed) ?: return JSONArray()
        for (key in listOf(
            "songs", "song_list", "audios", "audio_list", "music_list", "list", "song_info", "info",
        )) {
            if (!record.has(key)) continue
            val nested = findSongArray(record.opt(key), depth + 1)
            if (nested.length() > 0) return nested
        }
        val iterator = record.keys()
        while (iterator.hasNext()) {
            val nested = findSongArray(record.opt(iterator.next()), depth + 1)
            if (nested.length() > 0) return nested
        }
        return JSONArray()
    }
}

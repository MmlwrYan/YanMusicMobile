package com.yanmusic.engine.app

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

class KugouException(
    message: String,
    val kind: PlaybackErrorKind = PlaybackErrorKind.UNKNOWN,
    val httpStatus: Int? = null,
    val upstreamCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

private data class TextResponse(
    val body: String,
    val ssaCode: String,
)

private data class DownloadedLyrics(
    val content: String,
    val contentType: Int,
)

/**
 * 酷狗单音源的最小直连客户端。
 *
 * 取链使用酷狗 CDN 的公开接口；登录/付费曲目按上游真实结果失败，不绕过权益检查。
 */
class KugouClient(
    private val client: OkHttpClient = defaultClient(),
) {
    /** `/v2/get_res_privilege/lite` 的 relate_goods 缓存；只在成功拿到非空结果时写入。 */
    private val relateGoodsCache = java.util.concurrent.ConcurrentHashMap<String, List<RelateGood>>()

    suspend fun search(keyword: String, page: Int = 1): List<Track> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(keyword, Charsets.UTF_8.name())
        // mobilecdn.kugou.com 的证书不包含该主机名；只对这一条只读搜索/榜单域名放行明文。
        val url = "http://mobilecdn.kugou.com/api/v3/search/song" +
            "?format=json&keyword=$encoded&page=${page.coerceAtLeast(1)}&pagesize=30"
        val root = JSONObject(getText(url))
        if (root.optInt("status", 0) != 1) {
            throw KugouException("酷狗搜索暂时不可用，请稍后再试")
        }
        val info = root.optJSONObject("data")?.optJSONArray("info") ?: JSONArray()
        buildList {
            for (i in 0 until info.length()) {
                val item = info.optJSONObject(i) ?: continue
                parseSearchItem(item)?.let(::add)
            }
        }
    }

    /** 分类搜索：歌单（桌面 `/search?type=special` 对应的 `/v1/search/special`）。 */
    suspend fun searchPlaylists(
        device: KugouDevice,
        session: KugouSession?,
        keyword: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): SearchPage<PublicPlaylist> = withContext(Dispatchers.IO) {
        val root = complexSearch("/v1/search/special", keyword, page, pageSize, device, session)
        ensureSearchSuccess(root, "歌单搜索暂时不可用，请稍后再试")
        SearchProtocol.parsePlaylists(root)
    }

    /** 分类搜索：专辑（`/v1/search/album`）。 */
    suspend fun searchAlbums(
        device: KugouDevice,
        session: KugouSession?,
        keyword: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): SearchPage<SearchAlbum> = withContext(Dispatchers.IO) {
        val root = complexSearch("/v1/search/album", keyword, page, pageSize, device, session)
        ensureSearchSuccess(root, "专辑搜索暂时不可用，请稍后再试")
        SearchProtocol.parseAlbums(root)
    }

    /** 分类搜索：歌手（`/v1/search/author`）。 */
    suspend fun searchArtists(
        device: KugouDevice,
        session: KugouSession?,
        keyword: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): SearchPage<SearchArtist> = withContext(Dispatchers.IO) {
        val root = complexSearch("/v1/search/author", keyword, page, pageSize, device, session)
        ensureSearchSuccess(root, "歌手搜索暂时不可用，请稍后再试")
        SearchProtocol.parseArtists(root)
    }

    /** 分类搜索：歌词（`/v1/search/lyric`），返回可播放曲目与命中歌词片段。 */
    suspend fun searchLyrics(
        device: KugouDevice,
        session: KugouSession?,
        keyword: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): SearchPage<LyricSearchItem> = withContext(Dispatchers.IO) {
        val root = complexSearch("/v1/search/lyric", keyword, page, pageSize, device, session)
        ensureSearchSuccess(root, "歌词搜索暂时不可用，请稍后再试")
        SearchProtocol.parseLyrics(root)
    }

    /** 分类搜索：MV（`/v1/search/mv`）。 */
    suspend fun searchMvs(
        device: KugouDevice,
        session: KugouSession?,
        keyword: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): SearchPage<SearchMv> = withContext(Dispatchers.IO) {
        val root = complexSearch("/v1/search/mv", keyword, page, pageSize, device, session)
        ensureSearchSuccess(root, "MV 搜索暂时不可用，请稍后再试")
        SearchProtocol.parseMvs(root)
    }

    /** MV 播放地址：桌面 `/mv/url` 对应的 `trackermv.kugou.com/v2/interface/index`。 */
    suspend fun mvUrl(
        device: KugouDevice,
        session: KugouSession?,
        hash: String,
    ): String = withContext(Dispatchers.IO) {
        val normalized = hash.trim().lowercase()
        if (normalized.isBlank()) {
            throw KugouException("MV 地址无效", PlaybackErrorKind.UPSTREAM_UNAVAILABLE)
        }
        val root = getAndroidJson(
            baseUrl = "https://trackermv.kugou.com",
            path = "/v2/interface/index",
            query = linkedMapOf(
                "backupdomain" to "1",
                "cmd" to "123",
                "ext" to "mp4",
                "ismp3" to "0",
                "hash" to normalized,
                "pid" to "1",
                "type" to "1",
                "key" to KugouProtocol.songKey(device, session, normalized),
            ),
            device = device,
            session = session,
            extraHeaders = mapOf("x-router" to "trackermv.kugou.com"),
        )
        SearchProtocol.parseMvUrl(root, normalized)
            ?: throw KugouException(
                "这个 MV 暂时没有可用的播放地址，可能受版权限制",
                PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
            )
    }

    /**
     * MV 版本与元数据：桌面 `/kmr/audio/mv` 对应的 `/kmr/v1/audio/mv`。
     * 以歌曲 `album_audio_id`（搜索结果的 `MixSongID`）查询，返回该歌曲的多个 MV 版本记录
     * （每个版本带 h264/h265/mkv 各清晰度 hash、标签、作者、播放量等）。
     */
    suspend fun mvVersions(
        device: KugouDevice,
        session: KugouSession?,
        albumAudioId: String,
    ): List<MvMeta> = withContext(Dispatchers.IO) {
        val id = albumAudioId.trim()
        if (id.isBlank()) return@withContext emptyList()
        val body = JSONObject().apply {
            put("data", JSONArray().put(JSONObject().put("album_audio_id", id)))
            put("fields", "mkv,tags,h264,h265,authors")
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/kmr/v1/audio/mv",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "openapi.kugou.com", "KG-TID" to "38"),
        )
        val root = JSONObject(response.body)
        if (root.optInt("status", 0) != 1) emptyList() else MvProtocol.parseMvVersions(root)
    }

    /**
     * MV 片源特权：桌面 `/video/privilege` 对应的 `/v1/get_video_privilege`（`x-router: media.store.kugou.com`），
     * 返回当前 hash 对应的清晰度等级（270P~1080P）、码率与文件大小，用于“视频片源”列表切换。
     */
    suspend fun mvPrivilegeSources(
        device: KugouDevice,
        session: KugouSession?,
        hash: String,
    ): List<MvSource> = withContext(Dispatchers.IO) {
        val normalized = hash.trim()
        if (normalized.isBlank()) return@withContext emptyList()
        val body = JSONObject().apply {
            put("appid", KugouProtocol.APP_ID)
            put("area_code", 1)
            put("behavior", "play")
            put("clientver", KugouProtocol.CLIENT_VER)
            put("dfid", device.dfid)
            put("mid", device.mid)
            put("resource", JSONArray().put(JSONObject().apply {
                put("hash", normalized)
                put("id", 0)
                put("name", "")
            }))
            put("token", session?.token.orEmpty())
            put("userid", session?.userId ?: 0L)
            put("vip", 0)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v1/get_video_privilege",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "media.store.kugou.com"),
        )
        val root = JSONObject(response.body)
        if (root.optInt("status", 0) != 1) emptyList() else MvProtocol.parsePrivilegeSources(root)
    }

    /** 账号歌单列表（侧栏“自建歌单 / 收藏歌单”）：与桌面 `/user/playlist` 相同的 `/v7/get_all_list`。 */
    suspend fun userPlaylistEntries(
        device: KugouDevice,
        session: KugouSession,
    ): List<UserPlaylistEntry> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("userid", session.userId)
            put("token", session.token)
            put("total_ver", 979)
            put("type", 2)
            put("page", 1)
            put("pagesize", 100)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v7/get_all_list",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "cloudlist.service.kugou.com"),
            extraParams = mapOf(
                "plat" to "1",
                "userid" to session.userId.toString(),
                "token" to session.token,
            ),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "歌单列表加载失败，请稍后重试")
        UserPlaylistProtocol.parseEntries(root, session.userId)
    }

    /** 账号歌单歌曲：桌面 `/playlist/track/all/new` 对应的 `/v4/get_list_all_file`（需要登录）。 */
    suspend fun userPlaylistSongs(
        device: KugouDevice,
        session: KugouSession?,
        listId: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): PlaylistSongsPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("listid", listId.toLongOrNull() ?: 0L)
            put("userid", session?.userId ?: 0L)
            put("area_code", 1)
            put("show_relate_goods", 0)
            put("pagesize", pageSize.coerceIn(1, 100))
            put("allplatform", 1)
            put("show_cover", 1)
            put("type", 0)
            put("token", session?.token ?: "0")
            put("page", page.coerceAtLeast(1))
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v4/get_list_all_file",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "cloudlist.service.kugou.com"),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "歌单歌曲加载失败，请稍后重试")
        UserPlaylistProtocol.parseSongs(root)
    }

    /** 新建歌单：桌面 `/playlist/add`（type=0 自建）对应的 `/cloudlist.service/v5/add_list`。 */
    suspend fun createPlaylist(
        device: KugouDevice,
        session: KugouSession,
        name: String,
        isPrivate: Boolean,
    ): String? = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) throw KugouException("歌单名称不能为空")
        val nowSeconds = nowSeconds()
        val body = UserPlaylistProtocol.buildAddListBody(
            userId = session.userId,
            token = session.token,
            name = trimmed,
            isPrivate = isPrivate,
        )
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/cloudlist.service/v5/add_list",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = mapOf(
                "last_time" to nowSeconds.toString(),
                "last_area" to "gztx",
                "userid" to session.userId.toString(),
                "token" to session.token,
            ),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "创建歌单失败，请稍后重试")
        UserPlaylistProtocol.parseCreatedListId(root)
    }

    /**
     * 删除自建歌单 / 取消收藏歌单：桌面 `/playlist/del` 对应的 `/v2/delete_list`。
     * 与云盘加密请求同族的协议：临时 6 位小写 key → AES-CBC-PKCS7 明文 JSON → Base64 字符串作为请求体；
     * RSA(PKCS1 v1.5) 加密 {aes, uid, token} 放进 query 的 `p`；响应是同一 key 加密的二进制。
     */
    suspend fun deletePlaylist(
        device: KugouDevice,
        session: KugouSession,
        listId: String,
    ): Unit = withContext(Dispatchers.IO) {
        val numericId = listId.trim().toLongOrNull() ?: throw KugouException("歌单编号无效")
        val nowSeconds = nowSeconds()
        val tempKey = KugouProtocol.randomAesKey().take(6)
        val bodyText = KugouProtocol.aesCbcEncrypt(
            UserPlaylistProtocol.buildDeleteListPayload(numericId).toString(),
            tempKey,
        )
        val p = KugouProtocol.rsaEncrypt2(
            JSONObject().apply {
                put("aes", tempKey)
                put("uid", session.userId)
                put("token", session.token)
            }.toString(),
        ).uppercase()
        val params = KugouProtocol.defaultParams(device, session, nowSeconds).apply {
            put("clienttime", nowSeconds.toString())
            put("key", KugouProtocol.signParamsKey(nowSeconds.toString()))
            put("last_area", "gztx")
            put("last_time", nowSeconds.toString())
            put("p", p)
            put("signature", KugouProtocol.signatureAndroid(this, bodyText))
        }
        val builder = Request.Builder()
            .url(buildUrl("https://gateway.kugou.com/v2/delete_list", params))
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json,text/plain,*/*")
            .header("x-router", "cloudlist.service.kugou.com")
            .post(bodyText.toRequestBody("application/json; charset=utf-8".toMediaType()))
        protocolHeaders(device, nowSeconds).forEach { (key, value) -> builder.header(key, value) }
        val bytes = executeBytes(builder.build())
        val text = runCatching { KugouProtocol.aesCbcDecrypt(bytes, tempKey) }
            .getOrElse { bytes.toString(Charsets.UTF_8) }
        val root = runCatching { JSONObject(text) }.getOrElse {
            throw KugouException("删除歌单失败，请稍后重试")
        }
        ensureFavoritesSuccess(root, "删除歌单失败，请稍后重试")
    }

    /** 向歌单添加歌曲：桌面 `/playlist/track/add` 对应的 `/cloudlist.service/v6/add_song`。 */
    suspend fun addPlaylistSongs(
        device: KugouDevice,
        session: KugouSession,
        listId: String,
        tracks: List<Track>,
    ): Unit = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext
        val numericId = listId.trim().toLongOrNull() ?: throw KugouException("歌单编号无效")
        val nowSeconds = nowSeconds()
        val body = UserPlaylistProtocol.buildAddSongsBody(
            userId = session.userId,
            token = session.token,
            listId = numericId,
            tracks = tracks,
        )
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/cloudlist.service/v6/add_song",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = mapOf(
                "last_time" to nowSeconds.toString(),
                "last_area" to "gztx",
                "userid" to session.userId.toString(),
                "token" to session.token,
            ),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "添加到歌单失败，请稍后重试")
        val data = root.optJSONObject("data")
        if (data != null && data.has("status") && data.optInt("status", 1) != 1) {
            throw KugouException("添加到歌单失败，请稍后重试")
        }
    }

    /** 从歌单移除歌曲：桌面 `/playlist/track/del` 对应的 `/v4/delete_songs`（`fileid` 为歌单条目序号）。 */
    suspend fun removePlaylistSongs(
        device: KugouDevice,
        session: KugouSession,
        listId: String,
        fileIds: List<String>,
    ): Unit = withContext(Dispatchers.IO) {
        val ids = fileIds.mapNotNull { it.trim().toLongOrNull() }.distinct()
        if (ids.isEmpty()) throw KugouException("歌曲编号无效，无法从歌单移除")
        val body = UserPlaylistProtocol.buildDeleteSongsBody(
            userId = session.userId,
            token = session.token,
            listId = listId.trim(),
            fileIds = ids,
        )
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v4/delete_songs",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "cloudlist.service.kugou.com"),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "从歌单删除失败，请稍后重试")
    }

    /**
     * 热搜分类与关键词：桌面 `/search/hot` 对应的 `/api/v3/search/hot_tab`（x-router msearch）。
     * 上游失败或为空时回退到 mobilecdn 活动热词；两者都不可用返回空列表，由界面回退本地词条。
     */
    suspend fun searchHot(
        device: KugouDevice,
        session: KugouSession?,
    ): List<HotSearchCategory> = withContext(Dispatchers.IO) {
        val categories = runCatching {
            val root = getAndroidJson(
                baseUrl = "https://gateway.kugou.com",
                path = "/api/v3/search/hot_tab",
                query = linkedMapOf("navid" to "1", "plat" to "2"),
                device = device,
                session = session,
                extraHeaders = mapOf("x-router" to "msearch.kugou.com"),
            )
            if (root.optInt("status", 0) == 1) SearchProtocol.parseHotCategories(root) else emptyList()
        }.getOrDefault(emptyList())
        if (categories.isNotEmpty()) return@withContext categories
        runCatching {
            val root = JSONObject(getText("http://mobilecdn.kugou.com/api/v3/search/hot?format=json&plat=0"))
            if (root.optInt("status", 0) == 1) SearchProtocol.parseFallbackHot(root) else emptyList()
        }.getOrDefault(emptyList())
    }

    /** 搜索联想：桌面 `/search/suggest` 对应的 `/v2/getSearchTip`（x-router searchtip）。 */
    suspend fun searchSuggest(
        device: KugouDevice,
        session: KugouSession?,
        keyword: String,
    ): List<SuggestCategory> = withContext(Dispatchers.IO) {
        val trimmed = keyword.trim()
        if (trimmed.isBlank()) return@withContext emptyList()
        val root = getAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v2/getSearchTip",
            query = linkedMapOf(
                "keyword" to trimmed,
                "AlbumTipCount" to "10",
                "CorrectTipCount" to "10",
                "MVTipCount" to "10",
                "MusicTipCount" to "10",
                "radiotip" to "1",
            ),
            device = device,
            session = session,
            extraHeaders = mapOf("x-router" to "searchtip.kugou.com"),
        )
        if (root.optInt("status", 0) != 1) return@withContext emptyList()
        SearchProtocol.parseSuggestCategories(root)
    }

    /** 编辑精选：桌面 `/top/ip` 对应的 `musicadservice.kugou.com/v1/daily_recommend`。 */
    suspend fun topIp(
        device: KugouDevice,
        session: KugouSession?,
    ): List<PublicPlaylist> = withContext(Dispatchers.IO) {
        val response = postAndroidJson(
            baseUrl = "http://musicadservice.kugou.com",
            path = "/v1/daily_recommend",
            body = JSONObject().apply { put("tags", JSONObject()) },
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = mapOf("clientver" to "12349", "area_code" to "1"),
        )
        val root = JSONObject(response.body)
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        if (root.optInt("status", 0) != 1) {
            throw KugouException("编辑精选暂时不可用，请稍后再试", PlaybackErrorKind.UPSTREAM_UNAVAILABLE)
        }
        HomeProtocol.parseTopIp(root)
    }

    private fun complexSearch(
        path: String,
        keyword: String,
        page: Int,
        pageSize: Int,
        device: KugouDevice,
        session: KugouSession?,
    ): JSONObject = getAndroidJson(
        baseUrl = "https://gateway.kugou.com",
        path = path,
        query = linkedMapOf(
            "albumhide" to "0",
            "iscorrection" to "1",
            "keyword" to keyword,
            "nocollect" to "0",
            "page" to page.coerceAtLeast(1).toString(),
            "pagesize" to pageSize.coerceIn(1, 50).toString(),
            "platform" to "AndroidFilter",
        ),
        device = device,
        session = session,
        extraHeaders = mapOf("x-router" to "complexsearch.kugou.com"),
    )

    private fun ensureSearchSuccess(root: JSONObject, fallback: String) {
        if (root.optInt("status", 0) == 1) return
        if (root.optInt("errcode", 0) == 20018) throw KugouAuthExpiredException()
        throw KugouException(fallback, PlaybackErrorKind.UPSTREAM_UNAVAILABLE)
    }

    suspend fun chart(rankId: String, page: Int = 1): List<Track> = withContext(Dispatchers.IO) {
        val url = "http://mobilecdn.kugou.com/api/v3/rank/song" +
            "?version=6&rankid=$rankId&page=${page.coerceAtLeast(1)}&pagesize=30"
        val root = JSONObject(getText(url))
        val info = root.optJSONObject("data")?.optJSONArray("info") ?: JSONArray()
        buildList {
            for (i in 0 until info.length()) {
                val item = info.optJSONObject(i) ?: continue
                parseChartItem(item)?.let(::add)
            }
        }
    }

    suspend fun playlists(): List<PublicPlaylist> = withContext(Dispatchers.IO) {
        val root = JSONObject(getText("https://m.kugou.com/plist/index?json=true"))
        val info = root.optJSONObject("plist")
            ?.optJSONObject("list")
            ?.optJSONArray("info") ?: JSONArray()
        buildList {
            for (i in 0 until info.length()) {
                val item = info.optJSONObject(i) ?: continue
                val specialId = item.optString("specialid").trim()
                val name = item.optString("specialname").trim()
                if (specialId.isBlank() || name.isBlank()) continue
                val creator = item.optString("nickname").ifBlank {
                    item.optString("username").ifBlank { item.optString("singername") }
                }
                add(
                    PublicPlaylist(
                        specialId = specialId,
                        name = name,
                        coverUrl = cleanCoverUrl(item.optString("imgurl")),
                        creator = creator.ifBlank { "酷狗精选" },
                        intro = item.optString("intro"),
                        songCount = item.optInt("songcount", 0),
                        playCount = item.optLong("playcount", 0L),
                    ),
                )
            }
        }
    }

    suspend fun playlistSongs(
        specialId: String,
        page: Int = 1,
    ): PlaylistSongsPage = withContext(Dispatchers.IO) {
        val url = "http://mobilecdn.kugou.com/api/v3/special/song" +
            "?specialid=$specialId&page=${page.coerceAtLeast(1)}&pagesize=30&version=1"
        val root = JSONObject(getText(url))
        val data = root.optJSONObject("data")
        val info = data?.optJSONArray("info") ?: JSONArray()
        val tracks = buildList {
            for (i in 0 until info.length()) {
                val item = info.optJSONObject(i) ?: continue
                parsePlaylistSong(item)?.let(::add)
            }
        }
        PlaylistSongsPage(tracks = tracks, total = data?.optInt("total", tracks.size) ?: tracks.size)
    }

    /**
     * 公开歌单歌曲：桌面 `/playlist/track/all` 对应的 `/pubsongs/v2/get_other_list_file_nofilt`。
     * 仅接受 `collection_*` 形式的 global_collection_id；纯数字 specialid 继续走 mobilecdn。
     */
    suspend fun publicPlaylistSongs(
        device: KugouDevice?,
        session: KugouSession?,
        collectionId: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): PlaylistSongsPage = withContext(Dispatchers.IO) {
        val id = collectionId.trim()
        val numeric = id.toLongOrNull() != null
        if (numeric || device == null) {
            return@withContext playlistSongs(id, page)
        }
        val root = getAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/pubsongs/v2/get_other_list_file_nofilt",
            query = linkedMapOf(
                "area_code" to "1",
                "begin_idx" to ((page.coerceAtLeast(1) - 1) * pageSize).toString(),
                "plat" to "1",
                "type" to "1",
                "mode" to "1",
                "personal_switch" to "1",
                "extend_fields" to "abtags,hot_cmt,popularization",
                "pagesize" to pageSize.coerceIn(1, 100).toString(),
                "global_collection_id" to id,
            ),
            device = device,
            session = session,
        )
        if (root.optInt("status", 0) != 1) {
            // gid 形式不被接受时回退到 mobilecdn 的 specialid 接口（若上游恰好兼容）。
            val fallback = runCatching { playlistSongs(id, page) }.getOrNull()
            if (fallback != null && fallback.tracks.isNotEmpty()) return@withContext fallback
            throw KugouException("歌单歌曲暂时加载失败，请稍后再试", PlaybackErrorKind.UPSTREAM_UNAVAILABLE)
        }
        UserPlaylistProtocol.parseSongs(root)
    }

    /**
     * 依次尝试用户想要的音质、较低的可用音质；实际档位以 CDN 返回为准。
     * [effect] 非 [AudioEffect.NONE] 时先按权益接口的 relate_goods 找音效 hash 再取链，
     * 失败时回退到普通取链并把实际音效标记为 [AudioEffect.NONE]。
     */
    suspend fun resolve(
        track: Track,
        wanted: AudioQuality,
        device: KugouDevice? = null,
        session: KugouSession? = null,
        effect: AudioEffect = AudioEffect.NONE,
    ): StreamLease = withContext(Dispatchers.IO) {
        ListenTogetherProtocol.roomSourceFromTrackId(track.id)?.let { source ->
            if (device?.readyForSongUrl != true) {
                throw KugouException(
                    "设备标识尚未注册，暂时无法获取一起听播放地址",
                    PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
                )
            }
            if (session == null) {
                throw KugouException(
                    "请先登录后播放一起听房间歌曲",
                    PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
                )
            }
            val url = listenTogetherPlaybackUrl(
                device = device,
                session = session,
                roomId = source.roomId,
                audio = ListenTogetherAudioRef(source.roomHash, source.mixSongId),
            )
            if (ListenTogetherProtocol.isPrivateKugouAudioUrl(url)) {
                throw KugouException(
                    "房间歌曲返回了私有加密音源，移动端暂不支持播放",
                    PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
                )
            }
            val path = runCatching { url.toHttpUrl().encodedPath }.getOrDefault("").lowercase()
            val ext = path.substringAfterLast('.', "")
            return@withContext StreamLease(
                url = url,
                quality = if (ext == "flac") AudioQuality.LOSSLESS else AudioQuality.STANDARD,
                bitRate = 0,
                contentType = contentTypeFor(ext.ifBlank { "mp3" }),
                isTrialHint = false,
            )
        }
        if (track.id.startsWith("cloud:")) {
            if (track.hash.isBlank()) {
                throw KugouException("云盘歌曲缺少播放 hash，无法播放", PlaybackErrorKind.UPSTREAM_PROTOCOL)
            }
            if (device?.readyForSongUrl != true) {
                throw KugouException(
                    "设备标识尚未注册，暂时无法获取云盘播放地址",
                    PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
                )
            }
            if (session == null) {
                throw KugouException("请先登录后播放云盘歌曲", PlaybackErrorKind.UPSTREAM_UNAVAILABLE)
            }
            val url = cloudSongUrl(device, session, track.hash)
            val path = runCatching { url.toHttpUrl().encodedPath }.getOrDefault("").lowercase()
            val ext = path.substringAfterLast('.', "")
            val leaseQuality = if (ext == "flac") AudioQuality.LOSSLESS else AudioQuality.STANDARD
            return@withContext StreamLease(
                url = url,
                quality = leaseQuality,
                bitRate = 0,
                contentType = contentTypeFor(ext.ifBlank { "mp3" }),
                isTrialHint = false,
            )
        }
        if (track.hash.isBlank()) {
            throw KugouException("这不是一首可播放的在线歌曲", PlaybackErrorKind.UPSTREAM_PROTOCOL)
        }
        if (device?.readyForSongUrl == true) {
            return@withContext resolveWithRights(track, wanted, device, session, effect)
        }
        if (session != null) {
            throw KugouException(
                "设备标识尚未注册，暂时无法按账号权益取链",
                PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
            )
        }
        // 匿名公开取链不支持音效参数，只按曲目元数据尝试音质。
        val candidates = when (wanted) {
            AudioQuality.SUPER, AudioQuality.HIRES, AudioQuality.LOSSLESS -> listOfNotNull(
                track.losslessHash.takeIf { it.isNotBlank() }?.let { it to "flac" },
                track.highHash.takeIf { it.isNotBlank() }?.let { it to "hq" },
                track.hash to "128",
            )
            AudioQuality.HIGH -> listOfNotNull(
                track.highHash.takeIf { it.isNotBlank() }?.let { it to "hq" },
                track.hash to "128",
            )
            AudioQuality.STANDARD -> listOf(track.hash to "128")
        }
        for ((hash, branch) in candidates.distinctBy { it.first.lowercase() }) {
            val lease = tryTracker(hash.lowercase(), branch)
            if (lease != null) {
                return@withContext lease.copy(
                    availableQualities = AudioResolution.fallbackQualities(track),
                )
            }
        }
        throw KugouException(
            "这首歌暂时没有可用的播放地址，可能需要登录、会员，或已下架",
            PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
        )
    }

    private suspend fun resolveWithRights(
        track: Track,
        wanted: AudioQuality,
        device: KugouDevice,
        session: KugouSession?,
        effect: AudioEffect,
    ): StreamLease {
        val goods = ensureRelateGoods(track, device, session)
        val available = AudioResolution.availableQualities(goods)
            .ifEmpty { AudioResolution.fallbackQualities(track) }
        if (effect != AudioEffect.NONE) {
            resolveEffect(track, device, session, goods, effect, available)?.let { return it }
        }
        val candidates = qualityCandidates(track, wanted, goods)
        var lastFailure: KugouSongUrlException? = null
        for (candidate in candidates) {
            try {
                val result = requestSongUrl(
                    device = device,
                    session = session,
                    hash = candidate.hash,
                    quality = candidate.quality,
                    albumId = track.albumId.toLongOrNull() ?: 0L,
                    albumAudioId = track.albumAudioId.toLongOrNull() ?: 0L,
                    freePart = false,
                    expectedDurationMs = track.durationMs,
                )
                val url = result.urls.firstOrNull().orEmpty()
                if (url.isBlank()) {
                    lastFailure = KugouSongUrlException(
                        "这首歌暂时没有可用的播放地址，可能已下架或受版权限制",
                        SongUrlFailure.UNAVAILABLE,
                    )
                    continue
                }
                return StreamLease(
                    url = url,
                    quality = actualQuality(result.bitRate, result.extName),
                    bitRate = result.bitRate,
                    contentType = contentTypeFor(result.extName),
                    isTrialHint = result.isTrial,
                    audioEffect = AudioEffect.NONE,
                    availableQualities = available,
                )
            } catch (expired: KugouAuthExpiredException) {
                throw expired
            } catch (failure: KugouSongUrlException) {
                if (failure.failure == SongUrlFailure.VERIFICATION) throw failure
                lastFailure = failure
            }
        }
        // 完整播放拿不到时才尝试上游的试听部分；只有上游明确标记为非完整音频才接受，
        // 不把完整文件伪装成“试听”，也不使用试听入口绕过权益。
        val trial = tryTrial(device, session, track)
        if (trial != null) return trial.copy(availableQualities = available)
        if (lastFailure != null) throw lastFailure
        throw KugouException(
            "这首歌暂时没有可用的播放地址，可能需要登录、会员，或已下架",
            PlaybackErrorKind.UPSTREAM_UNAVAILABLE,
        )
    }

    /**
     * 按桌面端 resolver 的规则取音效地址：先用权益接口 relate_goods 中匹配的音效 hash，
     * 再用原曲 hash 兜底；音效失败时返回 null 让调用方回退普通取链。
     */
    private suspend fun resolveEffect(
        track: Track,
        device: KugouDevice,
        session: KugouSession?,
        goods: List<RelateGood>,
        effect: AudioEffect,
        available: List<AudioQuality>,
    ): StreamLease? {
        val matched = goods.firstOrNull { it.quality == effect.apiValue && it.hash != null }
        val hashes = listOfNotNull(matched?.hash, track.hash.takeIf { it.isNotBlank() })
            .map { it.lowercase() }
            .distinct()
        for (hash in hashes) {
            try {
                val result = requestSongUrl(
                    device = device,
                    session = session,
                    hash = hash,
                    quality = effect.requestQuality,
                    albumId = track.albumId.toLongOrNull() ?: 0L,
                    albumAudioId = track.albumAudioId.toLongOrNull() ?: 0L,
                    freePart = false,
                    expectedDurationMs = track.durationMs,
                )
                val url = result.urls.firstOrNull().orEmpty()
                if (url.isBlank()) continue
                val ext = result.extName.lowercase().ifBlank {
                    runCatching {
                        url.toHttpUrl().encodedPath.substringAfterLast('.', "").lowercase()
                    }.getOrDefault("")
                }
                // 人声/伴奏由双轨 mkv 返回：桌面端用 mpv-mkv://track=2|1 抽轨，
                // 系统 MediaPlayer 不能选轨，移动端直接视为不可用并回退原声，避免放出错误音轨。
                if (ext == "mkv") continue
                return StreamLease(
                    url = url,
                    quality = actualQuality(result.bitRate, result.extName),
                    bitRate = result.bitRate,
                    contentType = contentTypeFor(result.extName),
                    isTrialHint = result.isTrial,
                    audioEffect = effect,
                    availableQualities = available,
                )
            } catch (expired: KugouAuthExpiredException) {
                throw expired
            } catch (failure: KugouSongUrlException) {
                if (failure.failure == SongUrlFailure.VERIFICATION) throw failure
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // 单个音效 hash 失败不影响后续回退
            }
        }
        return null
    }

    internal fun qualityCandidates(track: Track, wanted: AudioQuality): List<QualityCandidate> =
        qualityCandidates(track, wanted, emptyList())

    /**
     * 优先用权益接口的 relate_goods 选出目标音质的 hash（与桌面端 doesRelateGoodMatchQuality 同规则），
     * 再用曲目元数据（highHash / losslessHash / hash）兜底。
     */
    internal fun qualityCandidates(
        track: Track,
        wanted: AudioQuality,
        goods: List<RelateGood>,
    ): List<QualityCandidate> {
        val result = mutableListOf<QualityCandidate>()
        if (goods.isNotEmpty()) {
            for (quality in AudioResolution.candidatesFor(wanted)) {
                val matched = goods.firstOrNull {
                    it.hash != null && AudioResolution.matchesQuality(it, quality)
                } ?: continue
                result += QualityCandidate(quality.apiQuality, matched.hash!!.lowercase())
            }
        }
        val fallback = when (wanted) {
            AudioQuality.SUPER, AudioQuality.HIRES, AudioQuality.LOSSLESS -> listOfNotNull(
                track.losslessHash.takeIf { it.isNotBlank() }?.let {
                    QualityCandidate("flac", it.lowercase())
                },
                track.highHash.takeIf { it.isNotBlank() }?.let {
                    QualityCandidate("320", it.lowercase())
                },
                track.hash.takeIf { it.isNotBlank() }?.let {
                    QualityCandidate("128", it.lowercase())
                },
            )
            AudioQuality.HIGH -> listOfNotNull(
                track.highHash.takeIf { it.isNotBlank() }?.let {
                    QualityCandidate("320", it.lowercase())
                },
                track.hash.takeIf { it.isNotBlank() }?.let {
                    QualityCandidate("128", it.lowercase())
                },
            )
            AudioQuality.STANDARD -> listOf(QualityCandidate("128", track.hash.lowercase()))
        }
        result += fallback
        return result.distinctBy { it.hash to it.quality }
    }

    private suspend fun ensureRelateGoods(
        track: Track,
        device: KugouDevice,
        session: KugouSession?,
    ): List<RelateGood> {
        val key = "${track.hash.lowercase()}:${track.albumId}"
        relateGoodsCache[key]?.let { return it }
        val goods = try {
            privilegeLite(device, session, track.hash, track.albumId)
        } catch (expired: KugouAuthExpiredException) {
            throw expired
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            emptyList()
        }
        if (goods.isNotEmpty()) relateGoodsCache[key] = goods
        return goods
    }

    /** 桌面端 `server/module/privilege_lite.js`：Android 签名 POST，x-router 指向 media.store.kugou.com。 */
    private suspend fun privilegeLite(
        device: KugouDevice,
        session: KugouSession?,
        hash: String,
        albumId: String,
    ): List<RelateGood> {
        val body = JSONObject().apply {
            put("appid", KugouProtocol.APP_ID.toInt())
            put("area_code", 1)
            put("behavior", "play")
            put("clientver", KugouProtocol.CLIENT_VER.toInt())
            put("need_hash_offset", 1)
            put("relate", 1)
            put("support_verify", 1)
            put(
                "resource",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("type", "audio")
                            put("page_id", 0)
                            put("hash", hash.lowercase())
                            put("album_id", albumId.toLongOrNull() ?: 0L)
                        },
                    )
                },
            )
            put(
                "qualities",
                JSONArray().apply {
                    listOf(
                        "128", "320", "flac", "high", "viper_atmos",
                        "viper_tape", "viper_clear", "super", "multitrack",
                    ).forEach { put(it) }
                },
            )
        }
        val response = withContext(Dispatchers.IO) {
            postAndroidJson(
                baseUrl = "https://gateway.kugou.com",
                path = "/v2/get_res_privilege/lite",
                body = body,
                device = device,
                session = session,
                nowMs = System.currentTimeMillis(),
                extraHeaders = mapOf(
                    "x-router" to "media.store.kugou.com",
                    "Content-Type" to "application/json",
                ),
            )
        }
        if (response.ssaCode.isNotBlank()) return emptyList()
        val root = runCatching { JSONObject(response.body) }.getOrNull() ?: return emptyList()
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        return AudioResolution.parseRelateGoods(root)
    }

    private suspend fun tryTrial(
        device: KugouDevice,
        session: KugouSession?,
        track: Track,
    ): StreamLease? {
        val result = try {
            requestSongUrl(
                device = device,
                session = session,
                hash = track.hash,
                quality = "128",
                albumId = track.albumId.toLongOrNull() ?: 0L,
                albumAudioId = track.albumAudioId.toLongOrNull() ?: 0L,
                freePart = true,
                expectedDurationMs = track.durationMs,
            )
        } catch (expired: KugouAuthExpiredException) {
            throw expired
        } catch (verification: KugouSongUrlException) {
            if (verification.failure == SongUrlFailure.VERIFICATION) throw verification
            return null
        } catch (_: Throwable) {
            return null
        }
        val url = result.urls.firstOrNull().orEmpty()
        if (!result.isTrial || url.isBlank()) return null
        return StreamLease(
            url = url,
            quality = actualQuality(result.bitRate, result.extName),
            bitRate = result.bitRate,
            contentType = contentTypeFor(result.extName),
            isTrialHint = true,
        )
    }

    suspend fun loginQrKey(device: KugouDevice): QrLoginChallenge = withContext(Dispatchers.IO) {
        val now = nowSeconds()
        val params = KugouProtocol.qrKeyParams(device, now).apply {
            put("signature", KugouProtocol.signatureWeb(this))
        }
        val root = JSONObject(getText(buildUrl("https://login-user.kugou.com/v2/qrcode", params), protocolHeaders(device, now)))
        if (root.optInt("status", 0) != 1) {
            throw KugouException(apiErrorMessage(root, "登录服务暂时不可用，请稍后再试"))
        }
        val data = root.optJSONObject("data")
            ?: throw KugouException("酷狗没有返回登录二维码，请稍后重试")
        parseQrChallenge(data) ?: throw KugouException("酷狗没有返回登录二维码，请稍后重试")
    }

    suspend fun pollQrLogin(device: KugouDevice, qrKey: String): QrLoginStatus = withContext(Dispatchers.IO) {
        val now = nowSeconds()
        val params = KugouProtocol.qrCheckParams(device, qrKey, now).apply {
            put("signature", KugouProtocol.signatureWeb(this))
        }
        val root = JSONObject(
            getText(
                buildUrl("https://login-user.kugou.com/v2/get_userinfo_qrcode", params),
                protocolHeaders(device, now),
            ),
        )
        if (root.optInt("status", 0) != 1) {
            throw KugouException(apiErrorMessage(root, "扫码状态检查失败，请稍后重试"))
        }
        val data = root.optJSONObject("data")
            ?: throw KugouException("扫码状态检查失败，请稍后重试")
        parseQrLoginStatus(data)
    }

    /** 发送登录手机验证码。手机号只作为请求字段，不写日志；60s 倒计时由 AuthManager/UI 管理。 */
    suspend fun sendSmsLoginCode(device: KugouDevice, mobile: String): Unit = withContext(Dispatchers.IO) {
        if (!KugouProtocol.isValidMainlandMobile(mobile)) {
            throw KugouException("请输入正确的手机号")
        }
        val nowMs = System.currentTimeMillis()
        // 同 loginByToken：login.user.kugou.com 的证书不匹配两级子域，改走 gateway + x-router。
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v7/send_mobile_code",
            body = KugouProtocol.sendSmsCodeBody(mobile),
            device = device,
            session = null,
            nowMs = nowMs,
            extraHeaders = mapOf("x-router" to "login.user.kugou.com"),
        )
        if (response.ssaCode.isNotBlank()) {
            throw KugouLoginVerificationException(response.ssaCode)
        }
        val root = JSONObject(response.body)
        if (root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, "发送验证码失败，请稍后重试"))
        }
    }

    /** 手机号 + 验证码登录。成功凭据只在内存返回，由 AuthManager 经 AuthStore 加密保存。 */
    suspend fun loginBySms(
        device: KugouDevice,
        mobile: String,
        code: String,
        nowMs: Long = System.currentTimeMillis(),
    ): KugouSession = withContext(Dispatchers.IO) {
        if (!KugouProtocol.isValidMainlandMobile(mobile)) {
            throw KugouException("请输入正确的手机号")
        }
        if (code.isBlank()) throw KugouException("请输入验证码")
        val payload = KugouProtocol.smsLoginBody(device, mobile, code, nowMs)
        val response = postAndroidJson(
            baseUrl = "https://loginserviceretry.kugou.com",
            path = "/v7/login_by_verifycode",
            body = payload.body,
            device = device,
            session = null,
            nowMs = nowMs,
            extraHeaders = mapOf(
                "support-calm" to "1",
                "User-Agent" to SMS_LOGIN_USER_AGENT,
            ),
        )
        if (response.ssaCode.isNotBlank()) {
            throw KugouLoginVerificationException(response.ssaCode)
        }
        parseLoginSession(JSONObject(response.body), payload.aesKey)
    }

    /** 桌面 Login.vue 的“账号登录”：用户名/密码走 /v9/login_by_pwd。 */
    suspend fun loginByPassword(
        device: KugouDevice,
        username: String,
        password: String,
        nowMs: Long = System.currentTimeMillis(),
    ): KugouSession = withContext(Dispatchers.IO) {
        if (username.isBlank() || password.isBlank()) {
            throw KugouException("请输入用户名和密码")
        }
        val payload = KugouProtocol.passwordLoginBody(device, username, password, nowMs)
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v9/login_by_pwd",
            body = payload.body,
            device = device,
            session = null,
            nowMs = nowMs,
            extraHeaders = mapOf("x-router" to "login.user.kugou.com"),
        )
        if (response.ssaCode.isNotBlank()) {
            throw KugouLoginVerificationException(response.ssaCode)
        }
        parseLoginSession(JSONObject(response.body), payload.aesKey)
    }

    /**
     * 手动提供账号 token 登录（桌面服务端 /login/token 对应 /v5/login_by_token）。
     * token 与 userid 都必须由真实上游验证；不把本地字符串当作已登录，也不写日志。
     */
    suspend fun loginByToken(
        device: KugouDevice,
        token: String,
        userId: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): KugouSession = withContext(Dispatchers.IO) {
        if (token.isBlank()) throw KugouException("请输入账号 token")
        if (userId <= 0L) throw KugouException("请输入账号 userid")
        val payload = KugouProtocol.tokenLoginBody(device, token.trim(), userId, nowMs)
        // login.user.kugou.com 的 TLS 证书是 *.kugou.com，无法匹配两级子域 login.user.kugou.com；
        // 桌面端对此接口直接用 http。这里改走证书匹配的 gateway.kugou.com 并用 x-router
        // 指定同一后端，避免把 token 明文发到 HTTP。
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v5/login_by_token",
            body = payload.body,
            device = device,
            session = null,
            nowMs = nowMs,
            extraHeaders = mapOf("x-router" to "login.user.kugou.com"),
        )
        if (response.ssaCode.isNotBlank()) {
            throw KugouLoginVerificationException(response.ssaCode)
        }
        parseLoginSession(JSONObject(response.body), payload.aesKey)
    }

    /**
     * 微信开放平台登录：桌面 server/module/login_openplat.js 对应 /v6/login_by_openplat。
     * 只接受中转服务换取的真实 openid/access_token；响应仍按通用登录会话解析（secu_params 用本次 aesKey 解密）。
     */
    suspend fun loginByOpenPlat(
        device: KugouDevice,
        openId: String,
        accessToken: String,
        nowMs: Long = System.currentTimeMillis(),
    ): KugouSession = withContext(Dispatchers.IO) {
        if (openId.isBlank() || accessToken.isBlank()) {
            throw KugouException("微信授权信息不完整，请重新登录")
        }
        val payload = KugouProtocol.openPlatLoginBody(device, openId, accessToken, nowMs)
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v6/login_by_openplat",
            body = payload.body,
            device = device,
            session = null,
            nowMs = nowMs,
            extraHeaders = mapOf("x-router" to "login.user.kugou.com"),
        )
        if (response.ssaCode.isNotBlank()) {
            throw KugouLoginVerificationException(response.ssaCode)
        }
        parseLoginSession(JSONObject(response.body), payload.aesKey)
    }

    /**
     * 把微信授权 code 发给中转服务换 openid/access_token。
     * AppSecret 只在中转服务；这里不记录 code、请求体或响应正文。
     */
    suspend fun exchangeWeChatCode(relayUrl: String, code: String): WeChatOAuthTokens = withContext(Dispatchers.IO) {
        if (code.isBlank()) throw KugouException("微信授权已取消或未返回授权码")
        val url = WeChatLoginProtocol.exchangeUrl(relayUrl).toHttpUrl()
        val bodyText = WeChatLoginProtocol.exchangeRequestBody(code).toString()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json,text/plain,*/*")
            .header("User-Agent", USER_AGENT)
            .post(bodyText.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val response = try {
            client.newCall(request).execute()
        } catch (error: IOException) {
            throw ioException(request, error)
        }
        response.use { result ->
            val text = try {
                result.body?.string().orEmpty()
            } catch (error: IOException) {
                throw ioException(request, error)
            }
            WeChatLoginProtocol.parseRelayResponse(result.code, text)
        }
    }

    /**
     * 获取服务器时间（毫秒）用于每日权益日期边界。这个接口需要登录会话；不能以设备本地
     * 日期替代，调用方在失败时应阻止领取/升级而不是猜测日期。
     */
    suspend fun serverNowMs(device: KugouDevice, session: KugouSession): Long = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("token", session.token)
            put("userid", session.userId)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v1/server_now",
            body = body,
            device = device,
            session = session,
            nowMs = nowMs,
            extraHeaders = mapOf("x-router" to "usercenter.kugou.com"),
            extraParams = mapOf("plat" to "3"),
        )
        val root = JSONObject(response.body)
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        VipProtocol.parseServerNowMs(root)
            ?: throw KugouException("无法获取服务器时间，请稍后重试")
    }

    suspend fun vipMonthRecord(device: KugouDevice, session: KugouSession): Set<String> =
        withContext(Dispatchers.IO) {
            val root = getAndroidJson(
                baseUrl = "https://gateway.kugou.com",
                path = "/youth/v1/activity/get_month_vip_record",
                query = mapOf("latest_limit" to "100"),
                device = device,
                session = session,
            )
            if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
            // 桌面 Profile.vue 对月记录只读取 data.list，不强制检查 status；只在明确非成功时失败。
            if (root.has("status") && root.optInt("status", 0) != 1) {
                throw KugouException(loginErrorMessage(root, "每日权益记录加载失败，请稍后重试"))
            }
            VipProtocol.parseMonthRecord(root)
        }

    suspend fun vipDetail(device: KugouDevice, session: KugouSession): List<VipSubscription> =
        withContext(Dispatchers.IO) {
            val root = getAndroidJson(
                baseUrl = "https://kugouvip.kugou.com",
                path = "/v1/get_union_vip",
                query = mapOf("busi_type" to "concept"),
                device = device,
                session = session,
            )
            ensureVipApiSuccess(root, "会员权益详情加载失败，请稍后重试")
            VipProtocol.parseVipDetail(root)
        }

    /** 领取每日畅听会员；receive_day 必须来自服务器时间换算的北京时间日期。 */
    suspend fun claimDailyVip(
        device: KugouDevice,
        session: KugouSession,
        receiveDay: String,
    ): VipActionResult = withContext(Dispatchers.IO) {
        val root = postAndroidEmptyForm(
            baseUrl = "https://gateway.kugou.com",
            path = "/youth/v1/recharge/receive_vip_listen_song",
            query = mapOf(
                "source_id" to "90139",
                "receive_day" to receiveDay,
            ),
            device = device,
            session = session,
            contentType = "application/x-www-form-urlencoded",
        )
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        VipProtocol.parseActionResult(root, upgrade = false)
    }

    /** 升级每日概念会员；上游返回 status=1 或 error_code=297002 都视为已升级/生效。 */
    suspend fun upgradeToConceptVip(
        device: KugouDevice,
        session: KugouSession,
    ): VipActionResult = withContext(Dispatchers.IO) {
        val root = postAndroidEmptyForm(
            baseUrl = "https://gateway.kugou.com",
            path = "/youth/v1/listen_song/upgrade_vip_reward",
            query = mapOf(
                "kugouid" to session.userId.toString(),
                "ad_type" to "1",
            ),
            device = device,
            session = session,
        )
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        VipProtocol.parseActionResult(root, upgrade = true)
    }

    /** 已购单曲：桌面 `/user/purchased/songs` 的 Android 签名上游调用。仅登录后可用。 */
    suspend fun purchasedSongs(
        device: KugouDevice,
        session: KugouSession,
        page: Int = 1,
        pageSize: Int = 30,
    ): PurchasedSongsPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("appid", KugouProtocol.APP_ID.toInt())
            put("userid", session.userId)
            put("token", session.token)
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
            put("clientver", KugouProtocol.CLIENT_VER)
            put("deleted", 0)
            put("need_audio_info", 1)
            put("area_code", "1")
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/openapi/copyright/v1/audio/get_goods",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        )
        val root = JSONObject(response.body)
        ensurePurchasedSuccess(root)
        PurchasedProtocol.parseSongs(root)
    }

    /** 已购专辑：桌面 `/user/purchased/albums` 的 Android 签名上游调用。 */
    suspend fun purchasedAlbums(
        device: KugouDevice,
        session: KugouSession,
        page: Int = 1,
        pageSize: Int = 30,
    ): PurchasedAlbumsPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("appid", KugouProtocol.APP_ID.toInt())
            put("userid", session.userId)
            put("token", session.token)
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
            put("clientver", KugouProtocol.CLIENT_VER)
            put("deleted", 0)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/openapi/v1/copyright/get_album_goods",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        )
        val root = JSONObject(response.body)
        ensurePurchasedSuccess(root)
        PurchasedProtocol.parseAlbums(root)
    }

    private fun ensurePurchasedSuccess(root: JSONObject) {
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        val hasStatus = root.has("status")
        if ((hasStatus && root.optInt("status", 0) != 1) ||
            (!hasStatus && root.optInt("error_code", 0) != 0)
        ) {
            throw KugouException(loginErrorMessage(root, "已购音乐加载失败，请稍后重试"))
        }
    }

    /** 专辑歌曲：桌面 `/album/songs` 对应的 Android 签名上游（`/v1/album_audio/lite`）。 */
    suspend fun albumSongs(
        device: KugouDevice,
        albumId: String,
        page: Int = 1,
        pageSize: Int = 30,
        session: KugouSession? = null,
    ): AlbumSongsPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("album_id", albumId)
            put("is_buy", "")
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v1/album_audio/lite",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf(
                "x-router" to "openapi.kugou.com",
                "kg-tid" to "255",
            ),
        )
        val root = JSONObject(response.body)
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        if (root.has("status") && root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, "专辑歌曲加载失败，请稍后重试"))
        }
        AlbumSongsProtocol.parse(root, pageSize)
    }

    /** 新歌速递：桌面 `/top/song` 对应的上游 `/musicadservice/container/v1/newsong_publish`。 */
    suspend fun exploreNewSongs(
        device: KugouDevice,
        session: KugouSession?,
        page: Int = 1,
        pageSize: Int = 30,
    ): List<Track> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("rank_id", 21608)
            put("userid", session?.userId ?: 0L)
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
            put("tags", JSONArray())
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/musicadservice/container/v1/newsong_publish",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        )
        val root = JSONObject(response.body)
        ensureExploreSuccess(root, "新歌速递加载失败，请稍后重试")
        ExploreProtocol.parseTracks(root)
    }

    /** 排行榜列表：桌面 `/rank/list` 对应的 `/ocean/v6/rank/list`。 */
    suspend fun exploreRanks(
        device: KugouDevice,
        session: KugouSession?,
    ): List<ExploreRank> = withContext(Dispatchers.IO) {
        val root = getAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/ocean/v6/rank/list",
            query = mapOf("plat" to "2", "withsong" to "1", "parentid" to "0"),
            device = device,
            session = session,
        )
        ensureExploreSuccess(root, "排行榜加载失败，请稍后重试")
        ExploreProtocol.parseRanks(root)
    }

    /** 榜单歌曲：桌面 `/rank/audio` 对应的 `/openapi/kmr/v2/rank/audio`。 */
    suspend fun exploreRankSongs(
        device: KugouDevice,
        session: KugouSession?,
        rankId: String,
        page: Int = 1,
        pageSize: Int = 100,
    ): ExploreTracksPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("show_portrait_mv", 1)
            put("show_type_total", 1)
            put("filter_original_remarks", 1)
            put("area_code", 1)
            put("pagesize", pageSize.coerceIn(1, 100))
            put("rank_cid", 0)
            put("type", 1)
            put("page", page.coerceAtLeast(1))
            put("rank_id", rankId.toLongOrNull() ?: rankId)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/openapi/kmr/v2/rank/audio",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("kg-tid" to "369"),
        )
        val root = JSONObject(response.body)
        ensureExploreSuccess(root, "榜单歌曲加载失败，请稍后重试")
        val tracks = ExploreProtocol.parseTracks(root)
        ExploreTracksPage(tracks = tracks, hasMore = tracks.size >= pageSize)
    }

    /** 新碟上架：桌面 `/top/album` 对应的 `/musicadservice/v1/mobile_newalbum_sp`。 */
    suspend fun exploreNewAlbums(
        device: KugouDevice,
        session: KugouSession?,
        type: String = "all",
        page: Int = 1,
        pageSize: Int = 30,
    ): List<ExploreAlbum> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("apiver", 20)
            put("token", session?.token.orEmpty())
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
            put("withpriv", 1)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/musicadservice/v1/mobile_newalbum_sp",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        )
        val root = JSONObject(response.body)
        ensureExploreSuccess(root, "新碟上架加载失败，请稍后重试")
        ExploreProtocol.parseAlbums(root, type)
    }

    /** 歌手列表：桌面 `/artist/lists` 对应的 `/ocean/v6/singer/list`。 */
    suspend fun exploreArtists(
        device: KugouDevice,
        session: KugouSession?,
        sexType: Int = 0,
        type: Int = 0,
        musician: Int = 0,
        hotSize: Int = 100,
    ): ExploreArtistsPage = withContext(Dispatchers.IO) {
        val root = getAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/ocean/v6/singer/list",
            query = mapOf(
                "hotsize" to hotSize.toString(),
                "musician" to musician.toString(),
                "sextype" to sexType.toString(),
                "showtype" to "2",
                "type" to type.toString(),
            ),
            device = device,
            session = session,
        )
        ensureExploreSuccess(root, "歌手列表加载失败，请稍后重试")
        ExploreProtocol.parseArtists(root)
    }

    /** 歌单分类标签：桌面 `/playlist/tags` 对应的 `/opern/v1/home/get_tags`。 */
    suspend fun explorePlaylistTags(
        device: KugouDevice,
        session: KugouSession?,
    ): List<ExplorePlaylistTag> = withContext(Dispatchers.IO) {
        val root = getAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/opern/v1/home/get_tags",
            query = emptyMap(),
            device = device,
            session = session,
        )
        ensureExploreSuccess(root, "歌单分类加载失败，请稍后重试")
        ExploreProtocol.parsePlaylistTags(root)
    }

    /** 分类歌单：桌面 `/top/playlist` 对应的 `/v2/special_recommend`。 */
    suspend fun exploreCategoryPlaylists(
        device: KugouDevice,
        session: KugouSession?,
        categoryId: String,
        page: Int = 1,
        pageSize: Int = 30,
    ): List<PublicPlaylist> = withContext(Dispatchers.IO) {
        val nowSeconds = nowSeconds()
        val body = JSONObject().apply {
            put("appid", KugouProtocol.APP_ID)
            put("mid", device.mid)
            put("clientver", KugouProtocol.CLIENT_VER)
            put("platform", "android")
            put("clienttime", nowSeconds.toString())
            put("userid", session?.userId ?: 0L)
            put("module_id", 1)
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
            put("key", KugouProtocol.signParamsKey(nowSeconds.toString()))
            put(
                "special_recommend",
                JSONObject().apply {
                    put("withtag", 1)
                    put("withsong", 0)
                    put("sort", 1)
                    put("ugc", 1)
                    put("is_selected", 0)
                    put("withrecommend", 1)
                    put("area_code", 1)
                    put("categoryid", categoryId.toIntOrNull() ?: 0)
                },
            )
            put("req_multi", 1)
            put("retrun_min", 5)
            put("return_special_falg", 1)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v2/special_recommend",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "specialrec.service.kugou.com"),
        )
        val root = JSONObject(response.body)
        ensureExploreSuccess(root, "歌单加载失败，请稍后重试")
        ExploreProtocol.parsePlaylists(root)
    }

    /** 歌手详情：桌面 `/artist/detail` 对应的 `/kmr/v3/author`。 */
    suspend fun artistDetail(
        device: KugouDevice,
        session: KugouSession?,
        artistId: String,
    ): ArtistProfile? = withContext(Dispatchers.IO) {
        val body = JSONObject().apply { put("author_id", artistId) }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/kmr/v3/author",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf(
                "x-router" to "openapi.kugou.com",
                "kg-tid" to "36",
            ),
        )
        val root = JSONObject(response.body)
        ensureExploreSuccess(root, "歌手详情加载失败，请稍后重试")
        ArtistProtocol.parseDetail(root)
    }

    /** 歌手歌曲：桌面 `/artist/audios` 对应的 `/kmr/v1/audio_group/author`。 */
    suspend fun artistSongs(
        device: KugouDevice,
        session: KugouSession?,
        artistId: String,
        page: Int = 1,
        pageSize: Int = 30,
        sort: String = "new",
    ): ExploreTracksPage = withContext(Dispatchers.IO) {
        val nowSeconds = nowSeconds()
        val body = JSONObject().apply {
            put("appid", KugouProtocol.APP_ID)
            put("clientver", KugouProtocol.CLIENT_VER)
            put("mid", device.mid)
            put("clienttime", nowSeconds)
            put("key", KugouProtocol.signParamsKey(nowSeconds.toString()))
            put("author_id", artistId.toLongOrNull() ?: artistId)
            put("pagesize", pageSize.coerceIn(1, 200))
            put("page", page.coerceAtLeast(1))
            put("sort", if (sort == "hot") 1 else 2)
            put("area_code", "all")
        }
        val response = postAndroidJson(
            baseUrl = "https://openapi.kugou.com",
            path = "/kmr/v1/audio_group/author",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf(
                "x-router" to "openapi.kugou.com",
                "kg-tid" to "220",
            ),
        )
        val root = JSONObject(response.body)
        ensureExploreSuccess(root, "歌手歌曲加载失败，请稍后重试")
        ArtistProtocol.parseSongs(root, pageSize)
    }

    /** 关注/取消关注歌手：AES 加密 singerid+token、RSA 加密 clienttime+key，对齐桌面模块。 */
    suspend fun setArtistFollow(
        device: KugouDevice,
        session: KugouSession,
        artistId: String,
        follow: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        val nowSeconds = nowSeconds()
        val tempKey = KugouProtocol.randomAesKey()
        val material = md5Hex(tempKey)
        val encryptedParams = KugouProtocol.aesCbcEncryptHex(
            JSONObject().apply {
                put("singerid", artistId.toLongOrNull() ?: artistId)
                put("token", session.token)
            }.toString(),
            material,
            material.substring(16),
        )
        val p = KugouProtocol.rsaEncrypt2(
            JSONObject().apply {
                put("clienttime", nowSeconds)
                put("key", tempKey)
            }.toString(),
        )
        val body = JSONObject().apply {
            put("plat", 0)
            put("userid", session.userId)
            put("singerid", artistId.toLongOrNull() ?: artistId)
            put("source", 7)
            put("p", p)
            put("params", encryptedParams)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = if (follow) "/followservice/v3/follow_singer" else "/followservice/v3/unfollow_singer",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = mapOf("clienttime" to nowSeconds.toString()),
        )
        val root = JSONObject(response.body)
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        val success = root.optInt("status", -1) == 1 ||
            root.optInt("code", 0) == 200 ||
            (root.has("error_code") && root.optInt("error_code", -1) == 0)
        if (!success) {
            throw KugouException(
                loginErrorMessage(
                    root,
                    if (follow) "关注失败，请稍后重试" else "取消关注失败，请稍后重试",
                ),
            )
        }
        true
    }

    /** 云盘列表：桌面 `/user/cloud` 的 AES/RSA 加密 `/v1/get_list`。 */
    suspend fun cloudList(
        device: KugouDevice,
        session: KugouSession,
        page: Int = 1,
        pageSize: Int = 30,
    ): CloudListPage = withContext(Dispatchers.IO) {
        val dataMap = JSONObject().apply {
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
            put("getkmr", 1)
        }
        val root = cloudEncryptedRequest(device, session, "/v1/get_list", dataMap, nowSeconds())
        ensureCloudSuccess(root, "云盘加载失败，请稍后重试")
        CloudProtocol.parseList(root)
    }

    /**
     * 云盘播放地址：桌面 `/user/cloud/url` 对应的 `/bsstrackercdngz/v2/query_musicclound_url`。
     * 需登录会话；返回真实 URL 或抛出明确错误，不返回伪造地址。
     */
    suspend fun cloudSongUrl(
        device: KugouDevice,
        session: KugouSession,
        hash: String,
    ): String = withContext(Dispatchers.IO) {
        val normalizedHash = hash.trim().lowercase()
        if (normalizedHash.isBlank()) {
            throw KugouException("云盘歌曲缺少播放 hash，无法播放")
        }
        val root = getAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/bsstrackercdngz/v2/query_musicclound_url",
            query = mapOf(
                "hash" to normalizedHash,
                "ssa_flag" to "is_fromtrack",
                "version" to "20102",
                "ssl" to "0",
                "album_audio_id" to "0",
                "pid" to "20026",
                "audio_id" to "0",
                "kv_id" to "2",
                "key" to KugouProtocol.signCloudKey(normalizedHash, 20026),
                "bucket" to "musicclound",
                "name" to "",
                "with_res_tag" to "0",
            ),
            device = device,
            session = session,
        )
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        if (root.has("status") && root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, "云盘歌曲暂时无法播放，请稍后重试"))
        }
        CloudProtocol.parseUrl(root)
            ?: throw KugouException("云盘歌曲暂时没有可用的播放地址，请稍后重试")
    }

    /**
     * 删除云盘文件：桌面 `/user/cloud/del` 的加密 `/v1/del_files`。
     * targets 为 (kv_id/fileid, album_audio_id)；缺少 kv_id 的条目不应传入（上游按 kv_id 删除）。
     */
    suspend fun cloudDelete(
        device: KugouDevice,
        session: KugouSession,
        targets: List<Pair<String, String>>,
    ): Boolean = withContext(Dispatchers.IO) {
        if (targets.isEmpty()) throw KugouException("缺少云盘文件标识")
        val array = JSONArray()
        targets.forEach { (fileId, albumAudioId) ->
            array.put(
                JSONObject().apply {
                    put("kv_id", fileId.toLongOrNull() ?: fileId)
                    put("album_audio_id", albumAudioId.toLongOrNull() ?: 0L)
                },
            )
        }
        val root = cloudEncryptedRequest(
            device = device,
            session = session,
            path = "/v1/del_files",
            dataMap = JSONObject().put("data", array),
            nowSeconds = nowSeconds(),
        )
        ensureCloudSuccess(root, "删除云盘歌曲失败，请稍后重试")
        true
    }

    /**
     * 上传音频到云盘。流程对齐桌面 `user_cloud_upload.js`：
     * 授权 → 初始化分片（可能秒传）→ 逐片上传（1 MiB/片，流式读取）→ 完成分片 →
     * 加密 `/v1/add_files` 关联到云盘。文件内容只在准备阶段计算 MD5，不整体读入内存。
     *
     * 与桌面 server 版相比未实现上传前的曲库自动匹配（auto_match）：`hash_std` 使用本地
     * 文件 MD5、`audio_id/album_audio_id` 为 0，由云盘服务端按原样接收；匹配后的歌曲
     * 身份需真实账号验证。不伪造成功：任一步失败都抛出明确错误。
     */
    suspend fun cloudUpload(
        device: KugouDevice,
        session: KugouSession,
        file: CloudUploadFile,
        openStream: () -> InputStream,
        onProgress: (CloudUploadProgress) -> Unit = {},
    ): CloudUploadResult = withContext(Dispatchers.IO) {
        if (session.token.isBlank() || session.userId <= 0L) {
            throw KugouException("请先登录后上传云盘歌曲")
        }
        if (file.sizeBytes <= 0L) {
            throw KugouException("所选文件为空，无法上传")
        }
        val extension = CloudUploadProtocol.normalizeExtension(file.extension)
            ?: throw KugouException("仅支持常见音频格式（mp3、flac、m4a、wav 等）")
        val filenameMd5 = file.md5.trim().lowercase()
        if (filenameMd5.length != 32) {
            throw KugouException("本地文件校验值无效，请重新选择")
        }
        val normalizedFile = file.copy(extension = extension, md5 = filenameMd5)
        val totalParts = CloudUploadProtocol.partCount(file.sizeBytes)
        if (totalParts <= 0) throw KugouException("所选文件为空，无法上传")

        fun report(
            stage: CloudUploadStage,
            uploadedParts: Int = 0,
            uploadedBytes: Long = 0L,
        ) {
            onProgress(
                CloudUploadProgress(
                    stage = stage,
                    uploadedParts = uploadedParts,
                    totalParts = totalParts,
                    uploadedBytes = uploadedBytes,
                    totalBytes = file.sizeBytes,
                ),
            )
        }

        ensureActive()
        report(CloudUploadStage.AUTHORIZING)
        val authRoot = parseUploadResponse(
            uploadRequest(
                method = "GET",
                url = "https://gateway.kugou.com" + CloudUploadProtocol.AUTH_PATH,
                params = CloudUploadProtocol.authQuery(device, session, filenameMd5, nowSeconds()),
            ),
            "获取云盘上传授权失败，请稍后重试",
        )
        ensureUploadNotExpired(authRoot)
        val authorization = CloudUploadProtocol.parseAuth(authRoot)
            ?: throw KugouException(loginErrorMessage(authRoot, "获取云盘上传授权失败，请稍后重试"))

        ensureActive()
        report(CloudUploadStage.INITIATING)
        val initRoot = parseUploadResponse(
            uploadRequest(
                method = "POST",
                url = CloudUploadProtocol.INIT_HOST + CloudUploadProtocol.INIT_PATH,
                params = CloudUploadProtocol.initQuery(
                    device = device,
                    session = session,
                    filenameMd5 = filenameMd5,
                    extension = extension,
                    authorization = authorization,
                    nowSeconds = nowSeconds(),
                ),
                headers = mapOf("Authorization" to authorization),
            ),
            "初始化云盘上传失败，请稍后重试",
        )
        ensureUploadNotExpired(initRoot)
        val init = CloudUploadProtocol.parseInit(initRoot, filenameMd5)
            ?: throw KugouException(loginErrorMessage(initRoot, "初始化云盘上传失败，请稍后重试"))
        var bssFileHash = init.bssFileHash
        val host = if (init.instant) "" else CloudUploadProtocol.withProtocol(init.externalHost)

        if (!init.instant) {
            val localStream = try {
                openStream()
            } catch (error: IOException) {
                throw KugouException("读取本地文件失败，请重新选择", cause = error)
            }
            localStream.use { input ->
                var uploadedBytes = 0L
                try {
                    for (partNumber in 1..totalParts) {
                        ensureActive()
                        val expected = minOf(CloudUploadProtocol.PART_SIZE.toLong(), file.sizeBytes - uploadedBytes)
                            .toInt()
                        val part = CloudUploadProtocol.readChunk(input, expected)
                        if (part.size != expected) {
                            throw KugouException("本地文件读取不完整，可能已被修改，请重新选择")
                        }
                        val partRoot = parseUploadResponse(
                            uploadRequest(
                                method = "POST",
                                url = "$host/v3/multipart/upload",
                                params = CloudUploadProtocol.partQuery(
                                    device = device,
                                    session = session,
                                    filenameMd5 = filenameMd5,
                                    partNumber = partNumber,
                                    uploadId = init.uploadId,
                                    authorization = authorization,
                                    nowSeconds = nowSeconds(),
                                ),
                                headers = mapOf("Authorization" to authorization),
                                body = part,
                                contentType = "application/octet-stream",
                            ),
                            "上传第 $partNumber/$totalParts 个分片失败，请稍后重试",
                        )
                        ensureUploadStatus(partRoot, "上传第 $partNumber/$totalParts 个分片失败，请稍后重试")
                        uploadedBytes += part.size
                        ensureActive()
                        report(CloudUploadStage.UPLOADING, partNumber, uploadedBytes)
                    }
                    if (input.read() != -1) {
                        throw KugouException("文件在上传过程中发生变化，请重新选择")
                    }
                } catch (error: IOException) {
                    throw KugouException("读取本地文件失败，请重新选择", cause = error)
                }
            }

            ensureActive()
            report(CloudUploadStage.COMPLETING, totalParts, file.sizeBytes)
            val completeRoot = parseUploadResponse(
                uploadRequest(
                    method = "POST",
                    url = "$host/v3/multipart/complete",
                    params = CloudUploadProtocol.completeQuery(
                        device = device,
                        session = session,
                        filenameMd5 = filenameMd5,
                        partCount = totalParts,
                        uploadId = init.uploadId,
                        authorization = authorization,
                        nowSeconds = nowSeconds(),
                    ),
                    headers = mapOf("Authorization" to authorization),
                ),
                "完成云盘上传失败，请稍后重试",
            )
            ensureUploadStatus(completeRoot, "完成云盘上传失败，请稍后重试")
            bssFileHash = completeRoot.optJSONObject("data")?.optString("x-bss-filename")
                ?.trim()?.takeIf { it.isNotBlank() } ?: bssFileHash
        }

        ensureActive()
        report(CloudUploadStage.ADDING, totalParts, file.sizeBytes)
        val addRoot = cloudEncryptedRequest(
            device = device,
            session = session,
            path = "/v1/add_files",
            dataMap = CloudUploadProtocol.addFilesBody(normalizedFile, bssFileHash),
            nowSeconds = nowSeconds(),
        )
        ensureCloudSuccess(addRoot, "上传完成，但添加到云盘失败，请稍后重试")

        ensureActive()
        report(CloudUploadStage.DONE, totalParts, file.sizeBytes)
        CloudUploadResult(
            fileHash = bssFileHash,
            instant = init.instant,
            totalParts = totalParts,
            sizeBytes = file.sizeBytes,
        )
    }

    /** 一起听：众乐房推荐列表（roomType=0），按桌面 `/youth/v2/genting/recommend`。 */
    suspend fun listenTogetherRooms(
        device: KugouDevice,
        session: KugouSession,
        page: Int = 1,
        pageSize: Int = 20,
        tagId: String = "",
    ): ListenTogetherRoomPage = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_LIST,
            body = ListenTogetherProtocol.musicRoomListBody(),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.musicRoomListQuery(page, pageSize, tagId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "一起听房间加载失败，请稍后重试")
        ListenTogetherProtocol.parseRoomPage(root, roomType = 0)
    }

    /** 一起听：众乐房历史（“我的房间”来源），按桌面 `/youth/v1/genting/history`。 */
    suspend fun listenTogetherRoomHistory(
        device: KugouDevice,
        session: KugouSession,
        lastId: Long = 0L,
    ): List<ListenTogetherRoom> = withContext(Dispatchers.IO) {
        val root = getAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_HISTORY,
            query = ListenTogetherProtocol.musicRoomHistoryQuery(lastId),
            device = device,
            session = session,
        )
        ensureListenTogetherSuccess(root, "一起听房间历史加载失败，请稍后重试")
        ListenTogetherProtocol.parseRoomList(root, roomType = 0)
    }

    suspend fun listenTogetherRoomDetail(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ): ListenTogetherRoom = withContext(Dispatchers.IO) {
        val root = getAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_DETAIL,
            query = ListenTogetherProtocol.roomDetailQuery(roomId),
            device = device,
            session = session,
        )
        ensureListenTogetherSuccess(root, "一起听房间详情加载失败，请稍后重试")
        ListenTogetherProtocol.parseRoomDetail(root, roomType = 0)
            ?: throw KugouException("房间不存在或已解散")
    }

    suspend fun listenTogetherMembers(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        page: Int = 1,
        pageSize: Int = 100,
    ): List<ListenTogetherMember> = withContext(Dispatchers.IO) {
        val root = getAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_MEMBERS,
            query = ListenTogetherProtocol.membersQuery(roomId, page, pageSize),
            device = device,
            session = session,
        )
        ensureListenTogetherSuccess(root, "一起听成员加载失败，请稍后重试")
        ListenTogetherProtocol.parseMembers(root)
    }

    suspend fun listenTogetherCreateRoom(
        device: KugouDevice,
        session: KugouSession,
        name: String,
        privacy: Int = 1,
        capacity: Int = 5,
        backgroundUrl: String = "",
    ): String = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_ROOM,
            body = ListenTogetherProtocol.createBody(session, name, privacy, capacity, backgroundUrl),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "创建一起听房间失败，请稍后重试")
        ListenTogetherProtocol.extractRoomId(root).ifBlank {
            throw KugouException("服务端未返回新房间 ID")
        }
    }

    suspend fun listenTogetherInitializeRoom(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        audios: List<ListenTogetherAudioRef>,
        progressInfo: JSONObject? = null,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_INITIALIZE,
            body = ListenTogetherProtocol.initializeBody(audios, progressInfo),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.roomQuery(roomId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "初始化一起听房间失败，请稍后重试")
    }

    suspend fun listenTogetherJoinRoom(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_JOIN,
            body = ListenTogetherProtocol.joinBody(session, roomId),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "加入一起听房间失败，请稍后重试")
    }

    /** 查询房间状态；成功但 `room_state` 不为 1 时按已解散/不存在报错（与桌面一致）。 */
    suspend fun listenTogetherRoomState(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_STATE,
            body = JSONObject().put("groupid", roomId),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = mapOf("biz" to ListenTogetherProtocol.MUSIC_BIZ),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "一起听房间状态查询失败，请稍后重试")
        if (!ListenTogetherProtocol.isRoomLive(root)) {
            throw KugouException("房间不存在或已解散", upstreamCode = 20005)
        }
    }

    suspend fun listenTogetherHeartbeat(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_HEARTBEAT,
            body = ListenTogetherProtocol.groupOperationBody(session, roomId),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "一起听房间心跳失败，请稍后重试")
    }

    suspend fun listenTogetherLeaveRoom(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_LEAVE,
            body = ListenTogetherProtocol.groupOperationBody(session, roomId),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "离开一起听房间失败，请稍后重试")
    }

    suspend fun listenTogetherDismissRoom(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_DISMISS,
            body = ListenTogetherProtocol.groupOperationBody(session, roomId),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "结束一起听房间失败，请稍后重试")
    }

    /** 账号当前未结束的众乐房会话（空 groupid 查询），返回房间 ID 或空字符串。 */
    suspend fun listenTogetherStatus(
        device: KugouDevice,
        session: KugouSession,
    ): String = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_STATUS,
            body = ListenTogetherProtocol.groupOperationBody(session, ""),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "一起听会话查询失败，请稍后重试")
        ListenTogetherProtocol.extractRoomId(root)
    }

    suspend fun listenTogetherSyncPlayer(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ): ListenTogetherSyncResult = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_SYNC_PLAYER,
            body = JSONObject(),
            device = device,
            session = session,
            nowMs = nowMs,
            extraParams = ListenTogetherProtocol.syncPlayerQuery(roomId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "同步一起听播放状态失败，请稍后重试")
        ListenTogetherSyncResult(
            playback = ListenTogetherProtocol.parseRemotePlayback(root, nowMs),
            listVersion = ListenTogetherProtocol.readNestedString(root, "list_version"),
            songs = ListenTogetherProtocol.parseSongList(root, roomId),
        )
    }

    /**
     * 房间歌单第一页（`/youth/v1/genting/music_fetch_list`），默认 50 首。
     * 仅返回已解析的房间歌曲；不负责分页翻完整个歌单。
     */
    suspend fun listenTogetherPlaylist(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        pageSize: Int = 50,
        cursor: ListenTogetherAudioRef? = null,
    ): List<ListenTogetherSong> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("pagesize", pageSize.coerceIn(1, 100))
        if (cursor != null && cursor.hash.isNotBlank()) {
            body.put(
                "audio",
                JSONObject().apply {
                    put("hash", cursor.hash)
                    put("mixsongid", cursor.mixSongId)
                },
            )
        }
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_PLAYLIST,
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.roomQuery(roomId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "房间歌单加载失败，请稍后重试")
        ListenTogetherProtocol.parseSongList(root, roomId)
    }

    /**
     * 听众端的房间近期播放队列（`/youth/v1/genting/music_recent_list`）：roomid 在 query，
     * 空请求体（与桌面一致，签名也基于空串）。响应结构与 `music_fetch_list` 相同。
     */
    suspend fun listenTogetherRecentPlaylist(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ): List<ListenTogetherSong> = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_RECENT_LIST,
            body = JSONObject(),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.roomQuery(roomId),
            emptyBody = true,
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "房间最近队列加载失败，请稍后重试")
        ListenTogetherProtocol.parseSongList(root, roomId)
    }

    suspend fun listenTogetherPlaybackUrl(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        audio: ListenTogetherAudioRef,
    ): String = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_PLAYBACK_URL,
            body = ListenTogetherProtocol.playbackUrlBody(session, roomId, audio),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.playbackUrlQuery(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "获取一起听播放地址失败，请稍后重试")
        ListenTogetherProtocol.extractPlaybackUrl(root)
            .ifBlank { throw KugouException("房间歌曲暂时没有可用的播放地址，请稍后重试") }
    }

    suspend fun listenTogetherSwitchSong(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        audio: ListenTogetherAudioRef,
        listVersion: String = "",
        isAuto: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_SWITCH_SONG,
            body = ListenTogetherProtocol.switchSongBody(roomId, audio, listVersion, isAuto),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.roomQuery(roomId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "切换一起听歌曲失败，请稍后重试")
    }

    suspend fun listenTogetherPlayerOperation(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        action: Int,
        playMode: Int? = null,
        progressSeconds: Double? = null,
        playing: Boolean? = null,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_PLAYER_OPERATION,
            body = ListenTogetherProtocol.playerOperationBody(action, playMode, progressSeconds, playing),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.roomQuery(roomId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "同步一起听播放控制失败，请稍后重试")
    }

    /** 一起听房间聊天发送（`/rmservice/v1/group/chat`，正文最多 200 字）。 */
    suspend fun listenTogetherChatSend(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        message: String,
        nickname: String = "",
        avatarUrl: String = "",
    ) = withContext(Dispatchers.IO) {
        val text = message.trim()
        if (text.isEmpty()) throw KugouException("请输入聊天内容")
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.CHAT_SEND,
            body = ListenTogetherProtocol.chatSendBody(session, roomId, text, nickname, avatarUrl),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "发送聊天消息失败，请稍后重试")
    }

    /** 拉取一起听房间聊天/系统消息历史（新的一页，解析后按时间升序）。 */
    suspend fun listenTogetherChatHistory(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        maxId: String = "0",
        pageSize: Int = 50,
    ): List<ListenTogetherMessage> = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.CHAT_HISTORY,
            body = ListenTogetherProtocol.chatHistoryBody(session, roomId, maxId, pageSize),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "聊天消息加载失败，请稍后重试")
        ListenTogetherProtocol.parseMessageList(root)
    }

    /** 房主修改房间聊天开关（switch.chat=1 开 / 2 关）。 */
    suspend fun listenTogetherUpdateChat(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        allowChat: Boolean,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.AUTH_UPDATE_CHAT,
            body = ListenTogetherProtocol.updateChatBody(session, roomId, allowChat),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, if (allowChat) "开启聊天失败，请稍后重试" else "关闭聊天失败，请稍后重试")
    }

    /** 向一起听房间点歌（标准曲目 hash + mixsongid），由房主在待唱列表处理。 */
    suspend fun listenTogetherOrderSong(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        hash: String,
        mixSongId: String,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_ORDER_SONG,
            body = ListenTogetherProtocol.orderSongBody(hash.trim(), mixSongId),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.roomQuery(roomId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "点歌失败，请稍后重试")
    }

    /** 待唱点歌请求列表（房主处理用）。 */
    suspend fun listenTogetherSongOrders(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
    ): List<ListenTogetherSongOrder> = withContext(Dispatchers.IO) {
        val root = getAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_SONG_ORDERS,
            query = ListenTogetherProtocol.songOrdersQuery(roomId),
            device = device,
            session = session,
        )
        ensureListenTogetherSuccess(root, "点歌请求加载失败，请稍后重试")
        ListenTogetherProtocol.parseSongOrders(root, roomId)
    }

    /** 房主忽略一条点歌请求。 */
    suspend fun listenTogetherRemoveSongOrder(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        hash: String,
        mixSongId: String,
        requesterId: String,
    ) = withContext(Dispatchers.IO) {
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_REMOVE_SONG,
            body = ListenTogetherProtocol.removeSongBody(hash.trim(), mixSongId, requesterId),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.roomQuery(roomId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "忽略点歌请求失败，请稍后重试")
    }

    /** 房主把歌曲（或已同意的点歌）加入房间歌单：带 requesterId 时 action=4 且 query 附带 order_userid/source=1。 */
    suspend fun listenTogetherMusicAdd(
        device: KugouDevice,
        session: KugouSession,
        roomId: String,
        audios: List<ListenTogetherAudioRef>,
        listVersion: String = "",
        requesterId: String = "",
    ) = withContext(Dispatchers.IO) {
        if (audios.none { it.hash.isNotBlank() }) throw KugouException("缺少可加入房间歌单的歌曲")
        val root = postAndroidJson(
            baseUrl = ListenTogetherProtocol.GATEWAY_BASE,
            path = ListenTogetherProtocol.MUSIC_ADD,
            body = ListenTogetherProtocol.musicAddBody(
                audios = audios,
                listVersion = listVersion,
                requesterId = requesterId,
            ),
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = ListenTogetherProtocol.musicAddQuery(roomId, requesterId),
        ).let { JSONObject(it.body) }
        ensureListenTogetherSuccess(root, "加入房间歌单失败，请稍后重试")
    }

    /**
     * 上传链路原始请求：与桌面 server 的 http() 对齐（Android 参考 UA、KG 头、
     * 每次随机 7 位 hex 的 KG-THash）。参数签名由 CloudUploadProtocol 构造。
     */
    private fun uploadRequest(
        method: String,
        url: String,
        params: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        contentType: String? = null,
    ): String {
        val builder = Request.Builder()
            .url(buildUrl(url, params))
            .header("Accept", "application/json,text/plain,*/*")
            .header("User-Agent", "Android15-1070-${KugouProtocol.CLIENT_VER}-201-0-wifi")
            .header("KG-RC", "1")
            .header("KG-Rec", "1")
            .header("KG-THash", Random.nextInt(0xfffffff).toString(16).padStart(7, '0'))
        headers.forEach { (key, value) -> builder.header(key, value) }
        if (method.equals("GET", ignoreCase = true)) {
            builder.get()
        } else {
            val requestBody = (body ?: ByteArray(0)).toRequestBody(
                contentType?.toMediaType(),
            )
            builder.post(requestBody)
        }
        return executeText(builder.build())
    }

    private fun parseUploadResponse(text: String, fallback: String): JSONObject =
        runCatching { JSONObject(text) }.getOrElse { throw KugouException(fallback) }

    private fun ensureUploadNotExpired(root: JSONObject) {
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
    }

    private fun ensureUploadStatus(root: JSONObject, fallback: String) {
        ensureUploadNotExpired(root)
        if (root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, fallback))
        }
    }

    /**
     * 云盘加密请求：临时 6 位小写 key → AES-CBC-PKCS7(body JSON) → Base64 解码为二进制 body；
     * RSA(PKCS1 v1.5, 大写 hex) 加密 {aes,uid,token}；query 仅 clienttime/mid/key/clientver/
     * appid/p（对应桌面 clearDefaultParams + notSignature），不附加 Android 签名参数。
     */
    private fun cloudEncryptedRequest(
        device: KugouDevice,
        session: KugouSession,
        path: String,
        dataMap: JSONObject,
        nowSeconds: Long,
    ): JSONObject {
        val tempKey = KugouProtocol.randomAesKey().take(6)
        val encryptedBase64 = KugouProtocol.aesCbcEncrypt(dataMap.toString(), tempKey)
        val encryptedBytes = Base64.getDecoder().decode(encryptedBase64)
        val p = KugouProtocol.rsaEncrypt2(
            JSONObject().apply {
                put("aes", tempKey)
                put("uid", session.userId)
                put("token", session.token)
            }.toString(),
        )
        val params = linkedMapOf(
            "clienttime" to nowSeconds.toString(),
            "mid" to device.mid,
            "key" to KugouProtocol.signParamsKey(nowSeconds.toString()),
            "clientver" to KugouProtocol.CLIENT_VER,
            "appid" to KugouProtocol.APP_ID,
            "p" to p,
        )
        val builder = Request.Builder()
            .url(buildUrl("https://mcloudservice.kugou.com" + path, params))
            .header("Accept", "application/json,text/plain,*/*")
            .header("Content-Type", "application/octet-stream")
            .post(encryptedBytes.toRequestBody("application/octet-stream".toMediaType()))
        protocolHeaders(device, nowSeconds).forEach { (key, value) -> builder.header(key, value) }
        val bytes = executeBytes(builder.build())
        val text = runCatching { KugouProtocol.aesCbcDecrypt(bytes, tempKey) }
            .getOrElse { bytes.toString(Charsets.UTF_8) }
        return runCatching { JSONObject(text) }.getOrElse {
            throw KugouException("云盘服务响应异常，请稍后重试")
        }
    }

    private fun ensureListenTogetherSuccess(root: JSONObject, fallback: String) {
        val code = root.optInt("error_code", root.optInt("errcode", 0))
        if (code == 51002 || code == 20018) throw KugouAuthExpiredException()
        val failed = root.optInt("status", 1) == 0 || code != 0
        if (!failed) return
        val upstream = root.optString("error_msg").ifBlank {
            root.optString("error").ifBlank { root.optString("msg") }
        }.trim()
        val mapped = upstream.ifBlank { ListenTogetherProtocol.errorMessage(code) }
        throw KugouException(mapped.ifBlank { fallback }, upstreamCode = code)
    }

    private fun ensureCloudSuccess(root: JSONObject, fallback: String) {
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        val hasStatus = root.has("status")
        if ((hasStatus && root.optInt("status", 0) != 1) ||
            (!hasStatus && root.has("error_code") && root.optInt("error_code", 0) != 0)
        ) {
            throw KugouException(loginErrorMessage(root, fallback))
        }
    }

    private fun ensureExploreSuccess(root: JSONObject, fallback: String) {
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        if (root.has("status") && root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, fallback))
        }
    }

    /** 关注列表：桌面 `/user/follow` 对应的 `/v4/follow_list`（需要登录 token）。 */
    suspend fun userFollowed(
        device: KugouDevice,
        session: KugouSession,
    ): FollowedResult = withContext(Dispatchers.IO) {
        val nowSeconds = nowSeconds()
        val p = KugouProtocol.rsaRawHex(
            JSONObject().apply {
                put("clienttime", nowSeconds)
                put("token", session.token)
            }.toString(),
        ).uppercase()
        val body = JSONObject().apply {
            put("merge", 2)
            put("need_iden_type", 1)
            put("ext_params", "k_pic,jumptype,singerid,score")
            put("userid", session.userId)
            put("type", 0)
            put("id_type", 0)
            put("p", p)
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v4/follow_list",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "relationuser.kugou.com"),
            extraParams = mapOf("plat" to "1"),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "关注列表加载失败，请稍后重试")
        FavoritesProtocol.parseFollow(root)
    }

    /** 用户歌单/收藏专辑：桌面 `/user/playlist` 对应的 `/v7/get_all_list`。 */
    suspend fun userFavoritePlaylists(
        device: KugouDevice,
        session: KugouSession,
        page: Int = 1,
        pageSize: Int = 30,
    ): UserPlaylistsPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("userid", session.userId)
            put("token", session.token)
            put("total_ver", 979)
            put("type", 2)
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v7/get_all_list",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraHeaders = mapOf("x-router" to "cloudlist.service.kugou.com"),
            extraParams = mapOf(
                "plat" to "1",
                "userid" to session.userId.toString(),
                "token" to session.token,
            ),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "收藏专辑加载失败，请稍后重试")
        FavoritesProtocol.parseUserPlaylists(root)
    }

    /** 收藏视频：桌面 `/user/video/collect` 对应的 `/collectservice/v2/collect_list_mixvideo`。 */
    suspend fun userCollectedVideos(
        device: KugouDevice,
        session: KugouSession,
        page: Int = 1,
        pageSize: Int = 30,
    ): UserVideosPage = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("userid", session.userId)
            put("token", session.token)
            put("page", page.coerceAtLeast(1))
            put("pagesize", pageSize.coerceIn(1, 100))
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/collectservice/v2/collect_list_mixvideo",
            body = body,
            device = device,
            session = session,
            nowMs = System.currentTimeMillis(),
            extraParams = mapOf("plat" to "1"),
        )
        val root = JSONObject(response.body)
        ensureFavoritesSuccess(root, "收藏视频加载失败，请稍后重试")
        FavoritesProtocol.parseUserVideos(root, pageSize)
    }

    private fun ensureFavoritesSuccess(root: JSONObject, fallback: String) {
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        if (root.has("status") && root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, fallback))
        }
    }

    /**
     * 私人 FM：桌面 `/personal/fm` 对应的上游 `/v2/personal_recommend`。
     * 需要登录会话；反馈（action=garbage）与下一批推荐共用本接口。
     */
    suspend fun personalFm(
        device: KugouDevice,
        session: KugouSession,
        mode: String = "normal",
        songPoolId: Int = 0,
        action: String = "play",
        hash: String? = null,
        songId: String? = null,
        playtime: Long = 0L,
        isOverplay: Boolean = false,
        remainSongCount: Int = 0,
    ): List<Track> = withContext(Dispatchers.IO) {
        val dateTime = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("appid", KugouProtocol.APP_ID)
            put("clienttime", dateTime)
            put("mid", device.mid)
            put("action", action)
            put("recommend_source_locked", 0)
            put("song_pool_id", songPoolId)
            put("callerid", 0)
            put("m_type", 1)
            put("platform", "ios")
            put("area_code", 1)
            put("remain_songcnt", remainSongCount)
            put("clientver", KugouProtocol.CLIENT_VER)
            put("is_overplay", if (isOverplay) 1 else 0)
            put("mode", mode)
            put("fakem", "ca981cfc583a4c37f28d2d49000013c16a0a")
            put("key", KugouProtocol.signParamsKey(dateTime.toString()))
            put("userid", session.userId)
            put("kguid", session.userId)
            put("token", session.token)
            if (session.vipType != 0) put("vip_type", session.vipType)
            if (!hash.isNullOrBlank()) put("hash", hash)
            if (!songId.isNullOrBlank()) put("songid", songId)
            put("playtime", playtime.coerceAtLeast(0L))
        }
        val response = postAndroidJson(
            baseUrl = "https://gateway.kugou.com",
            path = "/v2/personal_recommend",
            body = body,
            device = device,
            session = session,
            nowMs = dateTime,
            extraHeaders = mapOf("x-router" to "persnfm.service.kugou.com"),
        )
        val root = JSONObject(response.body)
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        if (root.has("status") && root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, "私人 FM 加载失败，请稍后重试"))
        }
        PersonalFmProtocol.parse(root)
    }

    suspend fun registerDevice(device: KugouDevice, session: KugouSession? = null): String =
        withContext(Dispatchers.IO) {
            val now = nowSeconds()
            val payload = KugouProtocol.registerDevicePayload(device, session)
            val params = KugouProtocol.registerDeviceQuery(device, session, payload.rsa, now).apply {
                put("signature", KugouProtocol.signatureAndroid(this, payload.encryptedBody))
            }
            val builder = Request.Builder()
                .url(buildUrl("https://userservice.kugou.com/risk/v2/r_register_dev", params))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .post(payload.encryptedBody.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            protocolHeaders(device, now).forEach { (key, value) -> builder.header(key, value) }
            val bytes = executeBytes(builder.build())
            val text = runCatching { KugouProtocol.aesCbcDecrypt(bytes, payload.aesKey) }
                .getOrElse { bytes.toString(Charsets.UTF_8) }
            val root = runCatching { JSONObject(text) }.getOrNull()
                ?: throw KugouException("设备注册失败，请稍后再试")
            if (root.optInt("error_code", 0) == 20018) {
                throw KugouAuthExpiredException()
            }
            if (root.optInt("status", 0) != 1) {
                throw KugouException(apiErrorMessage(root, "设备注册失败，请稍后再试"))
            }
            val dfid = root.optJSONObject("data")?.optString("dfid").orEmpty()
            if (dfid.isBlank()) throw KugouException("设备注册没有返回有效设备标识，请稍后再试")
            dfid
        }

    suspend fun userDetail(device: KugouDevice, session: KugouSession): KugouProfile =
        withContext(Dispatchers.IO) {
            val now = nowSeconds()
            val body = KugouProtocol.userDetailBody(session, now)
            val params = KugouProtocol.userDetailQuery(device, session, now).apply {
                put("signature", KugouProtocol.signatureAndroid(this, body))
            }
            val builder = Request.Builder()
                .url(buildUrl("https://gateway.kugou.com/v3/get_my_info", params))
                .header("x-router", "usercenter.kugou.com")
                .header("Content-Type", "application/json; charset=utf-8")
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            protocolHeaders(device, now).forEach { (key, value) -> builder.header(key, value) }
            val root = JSONObject(executeText(builder.build()))
            if (root.optInt("error_code", 0) == 20018) {
                throw KugouAuthExpiredException()
            }
            if (root.optInt("status", 0) != 1) {
                throw KugouException(apiErrorMessage(root, "获取账号信息失败，请稍后重试"))
            }
            val data = root.optJSONObject("data")
                ?: throw KugouException("账号信息暂时不可用，请稍后重试")
            KugouProfile(
                userId = data.optLong("userid", session.userId),
                nickname = data.optString("nickname").ifBlank { session.nickname },
                avatarUrl = cleanCoverUrl(data.optString("pic")).ifBlank { session.avatarUrl },
                vipType = data.optInt("vip_type", session.vipType),
                level = data.optInt("p_grade", 0),
                follows = data.optInt("follows", 0),
                fans = data.optInt("fans", 0),
                visitors = data.optInt("hvisitors", 0),
                gender = data.optInt("gender", -1),
                rtime = data.optLong("rtime", 0L),
                listenMinutes = data.optLong("duration", 0L),
                province = data.optString("province").orEmpty(),
                city = data.optString("city").orEmpty(),
                signature = data.optString("descri").orEmpty(),
            )
        }

    private suspend fun requestSongUrl(
        device: KugouDevice,
        session: KugouSession?,
        hash: String,
        quality: String,
        albumId: Long,
        albumAudioId: Long,
        freePart: Boolean,
        expectedDurationMs: Long,
    ): SongUrlResult {
        val now = nowSeconds()
        val params = KugouProtocol.songUrlParams(
            device = device,
            session = session,
            hash = hash,
            quality = quality,
            albumId = albumId,
            albumAudioId = albumAudioId,
            freePart = freePart,
            nowSeconds = now,
        )
        val headers = protocolHeaders(device, now) + ("x-router" to "trackercdn.kugou.com")
        // 概念版取链实际会校验 Android 签名（参考实现的 notSign 字段并未生效）。
        // 签名覆盖包括 key 在内的全部查询参数，请求体为空。
        params["signature"] = KugouProtocol.signatureAndroid(params)
        val builder = Request.Builder()
            .url(buildUrl("https://gateway.kugou.com/v5/url", params))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json,text/plain,*/*")
        headers.forEach { (key, value) -> builder.header(key, value) }
        val payload = executeTextWithHeadersCancellable(builder.build())
        val root = JSONObject(payload.body)
        return try {
            parseSongUrlResult(root, quality, expectedDurationMs, payload.ssaCode)
        } catch (failure: KugouSongUrlException) {
            Log.w(
                "KugouClient",
                "song url rejected quality=$quality failure=${failure.failure} code=${failure.upstreamCode}",
            )
            throw failure
        }
    }

    /**
     * 按曲目身份搜索歌词并优先取 KRC（含行级翻译），KRC 不可用时回退 LRC。
     *
     * 搜索参数同时带标题、酷狗 hash 和歌曲时长；候选还要通过 [LyricMatcher] 的歌手/时长校验，
     * 宁可不显示歌词也不把错歌或翻唱的歌词贴到当前歌曲。网络错误会抛出，由播放层转成 FAILED，
     * 不影响音频播放；没有匹配候选则返回 EMPTY/INSTRUMENTAL。
     */
    suspend fun lyrics(track: Track): LyricResult = withContext(Dispatchers.IO) {
        if (track.isLocal || track.hash.isBlank()) {
            return@withContext LyricResult(LyricLoadState.EMPTY)
        }
        if (LyricParser.looksLikeInstrumentalTrack(track)) {
            return@withContext LyricResult(LyricLoadState.INSTRUMENTAL)
        }
        val searchUrl = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1")
            .addQueryParameter("man", "yes")
            .addQueryParameter("client", "pc")
            .addQueryParameter("keyword", track.title)
            .addQueryParameter("duration", track.durationMs.toString())
            .addQueryParameter("hash", track.hash)
            .build()
        val root = JSONObject(getLyricsText(searchUrl.toString()))
        if (root.optInt("status", 0) != 200) {
            throw KugouException("歌词搜索暂时不可用，请稍后重试")
        }
        val candidatesJson = root.optJSONArray("candidates") ?: JSONArray()
        val candidates = buildList {
            for (i in 0 until candidatesJson.length()) {
                val item = candidatesJson.optJSONObject(i) ?: continue
                add(
                    LyricCandidate(
                        id = item.optString("id").trim(),
                        accessKey = item.optString("accesskey").trim(),
                        song = item.optString("song"),
                        singer = item.optString("singer"),
                        durationMs = item.optLong("duration", 0L),
                        score = item.optInt("score", 0),
                        krcType = item.optInt("krctype", 0),
                    ),
                )
            }
        }
        val ranked = LyricMatcher.select(track, candidates, limit = 3)
        if (ranked.isEmpty()) {
            val state = if (LyricParser.looksLikeInstrumentalTrack(track)) {
                LyricLoadState.INSTRUMENTAL
            } else {
                LyricLoadState.EMPTY
            }
            return@withContext LyricResult(state)
        }

        var sawContent = false
        for (candidate in ranked) {
            val krc = downloadLyrics(candidate, "krc")
            if (krc != null && krc.content.isNotBlank()) {
                sawContent = true
                val text = if (krc.contentType == 0) {
                    LyricParser.decodeKrc(krc.content)
                } else {
                    decodePlainLyrics(krc.content)
                }
                if (text != null) {
                    val lines = if (krc.contentType == 0) {
                        LyricParser.parseKrc(text)
                    } else {
                        LyricParser.parseLrc(text)
                    }
                    val result = resultForLines(lines)
                    if (result != null) return@withContext result
                }
            }
            val lrc = downloadLyrics(candidate, "lrc")
            if (lrc != null && lrc.content.isNotBlank()) {
                sawContent = true
                val text = decodePlainLyrics(lrc.content)
                if (text != null) {
                    val result = resultForLines(LyricParser.parseLrc(text))
                    if (result != null) return@withContext result
                }
            }
        }
        LyricResult(if (sawContent) LyricLoadState.FAILED else LyricLoadState.EMPTY)
    }

    private suspend fun downloadLyrics(candidate: LyricCandidate, format: String): DownloadedLyrics? {
        val url = "https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1")
            .addQueryParameter("client", "pc")
            .addQueryParameter("id", candidate.id)
            .addQueryParameter("accesskey", candidate.accessKey)
            .addQueryParameter("fmt", format)
            .addQueryParameter("charset", "utf8")
            .build()
        val root = JSONObject(getLyricsText(url.toString()))
        if (root.optInt("status", 0) != 200) {
            throw KugouException("歌词服务暂时不可用，请稍后重试")
        }
        val content = root.optString("content")
        if (content.isBlank()) return null
        return DownloadedLyrics(content = content, contentType = root.optInt("contenttype", 0))
    }

    private fun decodePlainLyrics(content: String): String? {
        return runCatching {
            String(Base64.getDecoder().decode(content.trim()), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun resultForLines(lines: List<LyricLine>): LyricResult? {
        if (lines.isEmpty()) return null
        return if (LyricParser.isInstrumentalLines(lines)) {
            LyricResult(LyricLoadState.INSTRUMENTAL)
        } else {
            LyricResult(LyricLoadState.LOADED, lines)
        }
    }

    /**
     * 歌词请求使用可取消的 OkHttp enqueue：切歌、重试或 seek 取消旧协程时会同步取消底层 Call，
     * 而不是让阻塞 IO 在后台继续跑完。
     */
    private suspend fun getLyricsText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json,text/plain,*/*")
            .build()
        return executeTextWithHeadersCancellable(request).body
    }

    private fun parseSearchItem(item: JSONObject): Track? {
        val hash = item.optString("hash").trim().lowercase()
        if (hash.isBlank()) return null
        val song = item.optString("songname").ifBlank { item.optString("filename") }
        val singer = item.optString("singername")
        val (artist, title) = splitArtistTitle(song, singer)
        if (title.isBlank()) return null
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = artist.ifBlank { "未知歌手" },
            album = item.optString("album_name"),
            durationMs = item.optLong("duration", 0L) * 1000L,
            hash = hash,
            highHash = item.optString("320hash").trim().lowercase(),
            losslessHash = item.optString("sqhash").trim().lowercase(),
            coverUrl = cleanCoverUrl(unionCover(item)),
            freeHint = item.optInt("pay_type", 3) == 0 || item.optInt("privilege", 10) == 0,
            albumId = item.optString("album_id").trim(),
            albumAudioId = item.optString("album_audio_id").trim().ifBlank { item.optString("audio_id").trim() },
        )
    }

    private fun parseChartItem(item: JSONObject): Track? {
        val hash = item.optString("hash").trim().lowercase()
        if (hash.isBlank()) return null
        val authors = item.optJSONArray("authors")
        val artists = buildList {
            if (authors != null) {
                for (i in 0 until authors.length()) {
                    val name = authors.optJSONObject(i)?.optString("author_name").orEmpty()
                    if (name.isNotBlank()) add(name)
                }
            }
        }.joinToString("、")
        val filename = item.optString("filename")
        val (fallbackArtist, fallbackTitle) = splitArtistTitle(filename, "")
        val title = item.optString("songname").ifBlank { fallbackTitle }
        if (title.isBlank()) return null
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = artists.ifBlank { fallbackArtist }.ifBlank { "未知歌手" },
            album = item.optString("album_name"),
            durationMs = item.optLong("duration", 0L) * 1000L,
            hash = hash,
            highHash = item.optString("320hash").trim().lowercase(),
            losslessHash = item.optString("sqhash").trim().lowercase(),
            coverUrl = cleanCoverUrl(unionCover(item)),
            freeHint = item.optInt("pay_type", 3) == 0 || item.optInt("privilege", 10) == 0,
            albumId = item.optString("album_id").trim(),
            albumAudioId = item.optString("album_audio_id").trim().ifBlank { item.optString("audio_id").trim() },
        )
    }

    private fun parsePlaylistSong(item: JSONObject): Track? {
        val hash = item.optString("hash").trim().lowercase()
        if (hash.isBlank()) return null
        val filename = item.optString("filename")
        val songName = item.optString("songname")
        val singer = item.optString("singername")
        val combined = when {
            songName.isNotBlank() && singer.isNotBlank() -> "$singer - $songName"
            songName.isNotBlank() -> songName
            else -> filename
        }
        val (artist, title) = splitArtistTitle(combined, singer)
        if (title.isBlank()) return null
        return Track(
            id = "kugou:$hash",
            title = title,
            artist = artist.ifBlank { "未知歌手" },
            album = item.optString("album_name"),
            durationMs = item.optLong("duration", 0L) * 1000L,
            hash = hash,
            highHash = item.optString("320hash").trim().lowercase(),
            losslessHash = item.optString("sqhash").trim().lowercase(),
            coverUrl = cleanCoverUrl(unionCover(item)),
            freeHint = item.optInt("pay_type", 3) == 0 || item.optInt("privilege", 10) == 0,
            albumId = item.optString("album_id").trim(),
            albumAudioId = item.optString("album_audio_id").trim().ifBlank { item.optString("audio_id").trim() },
        )
    }

    private suspend fun tryTracker(hash: String, branch: String): StreamLease? {
        val key = md5Hex(hash + "kgcloudv2")
        val url = "https://trackercdn.kugou.com/i/v2/" +
            "?key=$key&hash=$hash&br=$branch&appid=1005&pid=2&cmd=25&behavior=play"
        val root = JSONObject(getTextCancellable(url))
        if (root.optInt("status", 0) != 1) {
            val code = root.optInt("error_code", 0).takeIf { it != 0 }
                ?: root.optString("errcode").toIntOrNull()
                ?: 0
            if (code == 20018) throw KugouAuthExpiredException()
            if (code == 20028) {
                throw KugouSongUrlException(
                    "需要完成酷狗安全验证",
                    SongUrlFailure.VERIFICATION,
                    code,
                )
            }
            // 某个档位暂不可用时试下一个档位；全部失败后 resolve 会给出明确分类。
            return null
        }
        val urls = root.optJSONArray("url")
            ?: throw KugouException("音频地址服务返回缺字段", PlaybackErrorKind.UPSTREAM_PROTOCOL)
        val rawUrl = urls.optString(0).trim()
        if (rawUrl.isBlank()) {
            throw KugouException("音频地址服务返回空地址", PlaybackErrorKind.UPSTREAM_PROTOCOL)
        }
        // 原始 CDN 地址为 HTTP；libmpv 内置 FFmpeg 在部分 Android/模拟器构建上对 HTTPS 音源兼容性更差。
        // 这里保留上游签名地址，仅对 *.kugou.com 放行明文（见 network_security_config.xml）。
        val streamUrl = rawUrl
        val bitRate = root.optInt("bitRate", 0)
        val ext = root.optString("extName").lowercase()
        val quality = when {
            ext == "flac" || bitRate >= 700_000 -> AudioQuality.LOSSLESS
            bitRate >= 200_000 -> AudioQuality.HIGH
            else -> AudioQuality.STANDARD
        }
        return StreamLease(
            url = streamUrl,
            quality = quality,
            bitRate = bitRate,
            contentType = when (ext) {
                "flac" -> "audio/flac"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                else -> "audio/*"
            },
        )
    }

    private fun unionCover(item: JSONObject): String {
        val fromTopLevel = item.optString("album_sizable_cover")
        if (fromTopLevel.isNotBlank()) return fromTopLevel
        val raw = item.opt("trans_param")
        val json = when (raw) {
            is JSONObject -> raw
            is String -> runCatching { JSONObject(raw) }.getOrNull()
            else -> null
        }
        val cover = json?.optString("union_cover").orEmpty()
        return cover.ifBlank { item.optString("Image") }
    }

    private fun getText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json,text/plain,*/*")
            .build()
        return executeText(request)
    }

    private suspend fun getTextCancellable(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json,text/plain,*/*")
            .build()
        return executeTextWithHeadersCancellable(request).body
    }

    private fun executeText(request: Request): String = executeTextWithHeaders(request).body

    private fun executeTextWithHeaders(request: Request): TextResponse {
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw httpException(request, response.code)
                }
                return TextResponse(
                    body = response.body?.string().orEmpty(),
                    ssaCode = response.header("ssa-code").orEmpty().trim(),
                )
            }
        } catch (e: IOException) {
            val host = request.url.host
            Log.w("KugouClient", "request failed host=$host type=${e.javaClass.simpleName}")
            throw ioException(request, e)
        }
    }

    private fun executeBytes(request: Request): ByteArray {
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw httpException(request, response.code)
                }
                return response.body?.bytes() ?: ByteArray(0)
            }
        } catch (e: IOException) {
            val host = request.url.host
            Log.w("KugouClient", "request failed host=$host type=${e.javaClass.simpleName}")
            throw ioException(request, e)
        }
    }

    /**
     * 播放取链/预解析使用的可取消文本请求。协程取消时立即取消底层 OkHttp Call；
     * 调用方无需等待一个已经不会被使用的响应。
     */
    private suspend fun executeTextWithHeadersCancellable(request: Request): TextResponse =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    val host = request.url.host
                    Log.w("KugouClient", "request failed host=$host type=${e.javaClass.simpleName}")
                    continuation.resumeWithException(ioException(request, e))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { result ->
                            if (!result.isSuccessful) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(httpException(request, result.code))
                                }
                                return
                            }
                            val text = TextResponse(
                                body = result.body?.string().orEmpty(),
                                ssaCode = result.header("ssa-code").orEmpty().trim(),
                            )
                            if (continuation.isActive) continuation.resume(text)
                        }
                    } catch (error: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                KugouException(
                                    "读取服务响应失败，请稍后重试",
                                    PlaybackErrorKind.NETWORK,
                                    cause = error,
                                ),
                            )
                        }
                    }
                }
            })
        }

    private fun httpException(request: Request, status: Int): KugouException {
        val failure = PlaybackErrorPolicy.httpFailure(request.url.host, status)
        return KugouException(
            failure.userMessage,
            failure.kind,
            httpStatus = status,
        )
    }

    private fun ioException(request: Request, error: IOException): KugouException {
        val failure = PlaybackErrorPolicy.classify(error, networkAvailable = true)
        return KugouException(failure.userMessage, failure.kind, cause = error)
    }

    private fun getText(url: HttpUrl, headers: Map<String, String>): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json,text/plain,*/*")
        headers.forEach { (key, value) -> builder.header(key, value) }
        return executeText(builder.build())
    }

    private fun buildUrl(base: String, params: Map<String, String>): HttpUrl {
        val builder = base.toHttpUrl().newBuilder()
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    /**
     * 与桌面服务端 useAxios(encryptType: 'android') 对齐：默认参数 + Android 签名 + JSON 请求体。
     * 登录接口的请求体可能包含加密凭据，这里不记录请求体、URL 查询参数或任何 token。
     */
    private fun postAndroidJson(
        baseUrl: String,
        path: String,
        body: JSONObject,
        device: KugouDevice,
        session: KugouSession?,
        nowMs: Long,
        extraHeaders: Map<String, String> = emptyMap(),
        extraParams: Map<String, String> = emptyMap(),
        emptyBody: Boolean = false,
    ): TextResponse {
        val nowSeconds = nowMs / 1000L
        val bodyText = if (emptyBody) "" else body.toString()
        val params = KugouProtocol.defaultParams(device, session, nowSeconds).apply {
            extraParams.forEach { (key, value) -> put(key, value) }
            put("signature", KugouProtocol.signatureAndroid(this, bodyText))
        }
        val builder = Request.Builder()
            .url(buildUrl(baseUrl.trimEnd('/') + path, params))
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json,text/plain,*/*")
            .post(bodyText.toRequestBody("application/json; charset=utf-8".toMediaType()))
        protocolHeaders(device, nowSeconds).forEach { (key, value) -> builder.header(key, value) }
        extraHeaders.forEach { (key, value) -> builder.header(key, value) }
        return executeTextWithHeaders(builder.build())
    }

    /** Android 签名的 GET：桌面 useAxios(encryptType:'android', method:'GET') 与 params 合并规则。 */
    private fun getAndroidJson(
        baseUrl: String,
        path: String,
        query: Map<String, String>,
        device: KugouDevice,
        session: KugouSession?,
        nowMs: Long = System.currentTimeMillis(),
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject {
        val nowSeconds = nowMs / 1000L
        val params = KugouProtocol.defaultParams(device, session, nowSeconds).apply {
            query.forEach { (key, value) -> put(key, value) }
            put("signature", KugouProtocol.signatureAndroid(this, ""))
        }
        val builder = Request.Builder()
            .url(buildUrl(baseUrl.trimEnd('/') + path, params))
            .header("Accept", "application/json,text/plain,*/*")
            .get()
        protocolHeaders(device, nowSeconds).forEach { (key, value) -> builder.header(key, value) }
        extraHeaders.forEach { (key, value) -> builder.header(key, value) }
        return JSONObject(executeText(builder.build()))
    }

    /** Android 签名的空请求体 POST：用于领取/升级 VIP 等以 query 传参的接口。 */
    private fun postAndroidEmptyForm(
        baseUrl: String,
        path: String,
        query: Map<String, String>,
        device: KugouDevice,
        session: KugouSession?,
        nowMs: Long = System.currentTimeMillis(),
        contentType: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject {
        val nowSeconds = nowMs / 1000L
        val params = KugouProtocol.defaultParams(device, session, nowSeconds).apply {
            query.forEach { (key, value) -> put(key, value) }
            put("signature", KugouProtocol.signatureAndroid(this, ""))
        }
        val builder = Request.Builder()
            .url(buildUrl(baseUrl.trimEnd('/') + path, params))
            .header("Accept", "application/json,text/plain,*/*")
            .post("".toRequestBody(contentType?.toMediaType()))
        if (contentType != null) builder.header("Content-Type", contentType)
        protocolHeaders(device, nowSeconds).forEach { (key, value) -> builder.header(key, value) }
        extraHeaders.forEach { (key, value) -> builder.header(key, value) }
        return JSONObject(executeText(builder.build()))
    }

    private fun protocolHeaders(device: KugouDevice, nowSeconds: Long): Map<String, String> = mapOf(
        "User-Agent" to REFERENCE_USER_AGENT,
        "dfid" to device.dfid.ifBlank { "-" },
        "clienttime" to nowSeconds.toString(),
        "mid" to device.mid,
        "kg-rc" to "1",
        "kg-thash" to "5d816a0",
        "kg-rec" to "1",
        "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
    )

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000L

    private fun apiErrorMessage(root: JSONObject, fallback: String): String = when (root.optInt("error_code", 0)) {
        20018 -> "登录已失效，请重新登录"
        20028 -> "需要完成酷狗安全验证"
        35104 -> "这首歌需要会员或购买权益，当前账号暂时无法播放"
        31863 -> "当前账号暂时无法播放所请求的音质，可能需要会员或购买权益"
        else -> fallback
    }

    private fun ensureVipApiSuccess(root: JSONObject, fallback: String) {
        if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
        if (root.optInt("status", 0) != 1) {
            throw KugouException(loginErrorMessage(root, fallback))
        }
    }

    private fun qualityDisplayName(quality: String): String = when (quality) {
        "flac" -> "无损"
        "320" -> "HQ"
        else -> "标准"
    }

    private fun actualQuality(bitRate: Int, extName: String): AudioQuality {
        val ext = extName.lowercase()
        return when {
            ext == "dsf" || ext == "dff" || ext == "dsd" -> AudioQuality.SUPER
            ext == "flac" || bitRate >= 700_000 ->
                if (bitRate >= 1_800_000) AudioQuality.HIRES else AudioQuality.LOSSLESS
            bitRate >= 200_000 -> AudioQuality.HIGH
            else -> AudioQuality.STANDARD
        }
    }

    private fun contentTypeFor(extName: String): String = when (extName.lowercase()) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        else -> "audio/*"
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; YanMusic) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
        private const val REFERENCE_USER_AGENT =
            "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"
        private const val SMS_LOGIN_USER_AGENT =
            "Android16-1070-11440-130-0-LOGIN-wifi"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(28, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun md5Hex(text: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        internal fun parseQrChallenge(data: JSONObject): QrLoginChallenge? {
            val key = data.optString("qrcode").ifBlank { data.optString("key") }
            val image = data.optString("qrcode_img")
            if (key.isBlank() || !image.startsWith("data:image/")) return null
            return QrLoginChallenge(key = key, imageDataUrl = image)
        }

        internal fun parseQrLoginStatus(data: JSONObject): QrLoginStatus = QrLoginStatus(
            status = data.optInt("status", -1),
            token = data.optString("token"),
            userId = data.optLong("userid", 0L),
            nickname = data.optString("nickname").ifBlank { data.optString("userName") },
            avatarUrl = cleanCoverUrl(data.optString("pic")),
            vipType = data.optInt("vip_type", 0),
        )

        internal fun loginErrorMessage(root: JSONObject, fallback: String): String {
            if (root.optInt("error_code", 0) == 20018) return "登录已失效，请重新登录"
            val raw = listOf("error", "message", "msg", "error_msg")
                .map { root.optString(it) }
                .firstOrNull { it.isNotBlank() }
            return raw?.let { DiagnosticsRedactor.sanitize(it, 140) } ?: fallback
        }

        /**
         * 解析登录响应。SMS/密码/token 接口可能把 token 放在 AES 加密的 secu_params 中；
         * 解密密钥是请求时为该次登录生成的随机 key，不包含在本方法的返回值里。
         */
        internal fun parseLoginSession(root: JSONObject, decryptKey: String): KugouSession {
            if (root.optInt("error_code", 0) == 20018) throw KugouAuthExpiredException()
            if (root.optInt("status", 0) != 1) {
                throw KugouException(loginErrorMessage(root, "登录失败，请稍后重试"))
            }
            val data = root.optJSONObject("data")
                ?: throw KugouException("登录返回缺少账号凭据，请重试")
            val merged = JSONObject(data.toString())
            val secu = data.optString("secu_params")
            if (secu.isNotBlank()) {
                val decrypted = runCatching {
                    KugouProtocol.aesCbcDecryptHex(secu, decryptKey)
                }.getOrElse {
                    throw KugouException("登录返回无法解密，请稍后重试")
                }
                val obj = runCatching { JSONObject(decrypted) }.getOrNull()
                if (obj != null) {
                    for (key in obj.keys()) merged.put(key, obj.opt(key))
                } else {
                    merged.put("token", decrypted)
                }
            }
            val token = merged.optString("token").trim()
            val userId = merged.optLong("userid", 0L).takeIf { it > 0L }
                ?: merged.optLong("user_id", 0L)
            if (token.isBlank() || userId <= 0L) {
                throw KugouException("登录返回缺少账号凭据，请重试")
            }
            return KugouSession(
                token = token,
                userId = userId,
                nickname = merged.optString("nickname").ifBlank { merged.optString("userName") },
                avatarUrl = cleanCoverUrl(
                    merged.optString("pic").ifBlank { merged.optString("avatar") },
                ),
                vipType = merged.optInt("vip_type", 0),
            )
        }

        /**
         * 把酷狗取链响应统一映射成权益/登录/验证/不可用失败或一次可用流。
         * 只有上游明确标记非完整音频、或返回时长短于曲目时长时，才允许标成试听片段。
         */
        internal fun parseSongUrlResult(
            root: JSONObject,
            quality: String,
            expectedDurationMs: Long,
            ssaCode: String = "",
        ): SongUrlResult {
            val errorCode = upstreamErrorCode(root)
            val upstreamMessage = listOf("error_msg", "msg", "info", "message")
                .map { root.optString(it) }
                .joinToString(" ")
            val regionHint = Regex("(?i)地区|区域|region|area")
                .containsMatchIn(upstreamMessage)
            val qualityLabel = when (quality) {
                "flac" -> "无损"
                "320" -> "高品质"
                "high" -> "Hi-Res"
                "super" -> "臻品"
                "acappella" -> "人声/伴奏"
                in listOf("magic_piano", "magic_subwoofer", "magic_ancient", "magic_surnay", "magic_dj") -> "音效"
                "viper_tape", "viper_atmos", "viper_clear" -> "蝰蛇音效"
                else -> "标准"
            }
            val verificationEventId = ssaCode.ifBlank {
                root.optString("eventid").ifBlank { root.optString("ssaCode") }
            }.trim().takeIf { it.isNotBlank() }
            when (errorCode) {
                0 -> Unit
                20018 -> throw KugouAuthExpiredException()
                20028 -> throw KugouSongUrlException(
                    "需要完成酷狗安全验证",
                    SongUrlFailure.VERIFICATION,
                    errorCode,
                    verificationEventId,
                )
                35104 -> throw KugouSongUrlException(
                    "这首歌需要会员或购买权益，当前账号暂时无法播放",
                    SongUrlFailure.RIGHTS,
                    errorCode,
                )
                31863 -> throw KugouSongUrlException(
                    "当前账号暂时无法播放$qualityLabel 音质，可能需要会员或购买权益",
                    SongUrlFailure.RIGHTS,
                    errorCode,
                )
                20006 -> throw KugouSongUrlException(
                    "酷狗服务校验未通过，请稍后重试",
                    SongUrlFailure.UNAVAILABLE,
                    errorCode,
                )
                20010 -> throw KugouSongUrlException(
                    "当前曲目信息不完整，暂时无法取链",
                    SongUrlFailure.UNAVAILABLE,
                    errorCode,
                )
                else -> {
                    if (regionHint) {
                        throw KugouSongUrlException(
                            "这首歌在当前地区无法播放",
                            SongUrlFailure.REGION,
                            errorCode,
                        )
                    }
                    throw KugouSongUrlException(
                    "酷狗暂时无法提供播放地址，请稍后重试",
                    SongUrlFailure.UNAVAILABLE,
                    errorCode,
                    )
                }
            }
            val code = root.optInt("code", -1)
            val urls = root.optJSONArray("url")?.let { array ->
                buildList {
                    for (i in 0 until array.length()) {
                        array.optString(i).trim().takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }.orEmpty()
            if (root.optInt("status", 0) != 1 || code == 2 || urls.isEmpty()) {
                if (errorCode == 0 && regionHint) {
                    throw KugouSongUrlException(
                        "这首歌在当前地区无法播放",
                        SongUrlFailure.REGION,
                    )
                }
                if (errorCode == 0 && (!root.has("status") || !root.has("url"))) {
                    throw KugouSongUrlException(
                        "酷狗播放接口返回缺字段",
                        SongUrlFailure.UPSTREAM,
                    )
                }
                val message = if (quality == "128") {
                    "当前账号暂时无法播放这首歌，可能需要会员或购买权益"
                } else {
                    "当前账号暂时无法播放$qualityLabel 音质，可能需要会员或购买权益"
                }
                throw KugouSongUrlException(message, SongUrlFailure.RIGHTS, errorCode.takeIf { it != 0 } ?: code)
            }
            val timeLength = root.optInt("timeLength", 0)
            val apiFullAudio = if (root.has("is_full_audio")) root.optInt("is_full_audio", 1) != 0 else true
            val shorterThanTrack = timeLength > 0 &&
                expectedDurationMs > 0L &&
                timeLength * 1000L < expectedDurationMs - 5000L
            return SongUrlResult(
                urls = urls,
                bitRate = root.optInt("bitRate", 0),
                extName = root.optString("extName").lowercase(),
                isTrial = !apiFullAudio || shorterThanTrack,
                timeLengthSeconds = timeLength,
            )
        }

        private fun upstreamErrorCode(root: JSONObject): Int {
            val explicit = root.optInt("error_code", 0)
            if (explicit != 0) return explicit
            return root.opt("errcode")?.toString()?.trim()?.toIntOrNull() ?: 0
        }

        fun cleanCoverUrl(raw: String): String {
            if (raw.isBlank()) return ""
            return raw
                .replace("{size}", "400")
                .replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        }

        fun splitArtistTitle(fileName: String, singer: String): Pair<String, String> {
            if (singer.isNotBlank()) {
                val title = fileName.removePrefix("$singer - ").removePrefix("$singer-").trim()
                return singer.trim() to title.ifBlank { fileName.trim() }
            }
            val marker = fileName.indexOf(" - ")
            return if (marker > 0) {
                fileName.substring(0, marker).trim() to fileName.substring(marker + 3).trim()
            } else {
                "" to fileName.trim()
            }
        }

        fun parseLrc(text: String): List<LyricLine> = LyricParser.parseLrc(text)

        fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int =
            LyricParser.activeLyricIndex(lines, positionMs)
    }
}

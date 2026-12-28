package com.yanmusic.engine.app

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class KugouException(message: String) : Exception(message)

/**
 * 酷狗单音源的最小直连客户端。
 *
 * 取链使用酷狗 CDN 的公开接口；登录/付费曲目按上游真实结果失败，不绕过权益检查。
 */
class KugouClient(
    private val client: OkHttpClient = defaultClient(),
) {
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
     * 依次尝试用户想要的音质、较低的可用音质；实际档位以 CDN 返回为准。
     */
    suspend fun resolve(track: Track, wanted: AudioQuality): StreamLease = withContext(Dispatchers.IO) {
        if (track.hash.isBlank()) throw KugouException("这不是一首可播放的在线歌曲")
        val candidates = when (wanted) {
            AudioQuality.LOSSLESS -> listOfNotNull(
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
            if (lease != null) return@withContext lease
        }
        throw KugouException("这首歌暂时没有可用的播放地址，可能需要登录、会员，或已下架")
    }

    suspend fun lyrics(track: Track): List<LyricLine> = withContext(Dispatchers.IO) {
        if (track.hash.isBlank()) return@withContext emptyList()
        val keyword = URLEncoder.encode(track.title, Charsets.UTF_8.name())
        val searchUrl = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc" +
            "&keyword=$keyword&duration=${track.durationMs}&hash=${track.hash}"
        val root = JSONObject(getText(searchUrl))
        val candidates = root.optJSONArray("candidates") ?: return@withContext emptyList()
        if (candidates.length() == 0) return@withContext emptyList()

        var best: JSONObject? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until candidates.length()) {
            val c = candidates.optJSONObject(i) ?: continue
            val song = c.optString("song")
            val titlePenalty = if (
                song.isNotBlank() &&
                (song.contains(track.title, ignoreCase = true) || track.title.contains(song, ignoreCase = true))
            ) 0L else 1_000_000L
            val score = titlePenalty + abs(c.optLong("duration", 0L) - track.durationMs)
            if (score < bestScore) {
                bestScore = score
                best = c
            }
        }
        val chosen = best ?: return@withContext emptyList()
        val id = chosen.optString("id")
        val accessKey = chosen.optString("accesskey")
        if (id.isBlank() || accessKey.isBlank()) return@withContext emptyList()

        val downloadUrl = "https://lyrics.kugou.com/download?ver=1&client=pc" +
            "&id=$id&accesskey=$accessKey&fmt=lrc&charset=utf8"
        val downloaded = JSONObject(getText(downloadUrl))
        if (downloaded.optInt("status", 0) != 200) return@withContext emptyList()
        val content = downloaded.optString("content")
        if (content.isBlank()) return@withContext emptyList()
        val text = String(Base64.getDecoder().decode(content), Charsets.UTF_8)
        parseLrc(text)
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
        )
    }

    private fun tryTracker(hash: String, branch: String): StreamLease? {
        val key = md5Hex(hash + "kgcloudv2")
        val url = "https://trackercdn.kugou.com/i/v2/" +
            "?key=$key&hash=$hash&br=$branch&appid=1005&pid=2&cmd=25&behavior=play"
        val root = JSONObject(getText(url))
        if (root.optInt("status", 0) != 1) return null
        val urls = root.optJSONArray("url") ?: return null
        val rawUrl = urls.optString(0).trim()
        if (rawUrl.isBlank()) return null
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
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw KugouException("酷狗服务暂时不可用（HTTP ${response.code}）")
                }
                return response.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            val host = url.substringAfter("://").substringBefore("/")
            Log.w("KugouClient", "request failed host=$host type=${e.javaClass.simpleName} message=${e.message}")
            throw KugouException("网络连接失败，请检查网络后重试")
        }
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; YanMusic) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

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

        private val timeTag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

        fun parseLrc(text: String): List<LyricLine> {
            val lines = mutableListOf<LyricLine>()
            for (raw in text.lineSequence()) {
                val tags = timeTag.findAll(raw).toList()
                if (tags.isEmpty()) continue
                val lyric = raw.replace(timeTag, "").trim()
                if (lyric.isBlank()) continue
                for (tag in tags) {
                    val minutes = tag.groupValues[1].toLongOrNull() ?: continue
                    val seconds = tag.groupValues[2].toLongOrNull() ?: continue
                    val fraction = tag.groupValues[3]
                    val millis = when (fraction.length) {
                        0 -> 0L
                        1 -> (fraction + "00").toLong()
                        2 -> (fraction + "0").toLong()
                        else -> fraction.take(3).toLong()
                    }
                    lines += LyricLine((minutes * 60_000L) + (seconds * 1000L) + millis, lyric)
                }
            }
            return lines.sortedBy { it.timeMs }
        }

        fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
            if (lines.isEmpty()) return -1
            var low = 0
            var high = lines.lastIndex
            var answer = -1
            while (low <= high) {
                val mid = (low + high) ushr 1
                if (lines[mid].timeMs <= positionMs) {
                    answer = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            return answer
        }
    }
}

package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.Normalizer
import java.util.Base64
import java.util.Locale
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.max

/** 一次歌词解析/请求的结果；FAILED 不缓存，下一次进入或重试可重新请求。 */
data class LyricResult(
    val state: LyricLoadState,
    val lines: List<LyricLine> = emptyList(),
)

/** 酷狗歌词搜索候选。只保留匹配身份所需的字段。 */
data class LyricCandidate(
    val id: String,
    val accessKey: String,
    val song: String,
    val singer: String,
    val durationMs: Long,
    val score: Int = 0,
    val krcType: Int = 0,
)

/**
 * 酷狗歌词文本的纯函数解析器。
 *
 * KRC 的 `[language:...]` 是附加在行级歌词上的翻译（type 1）与音译（type 0）；各自只有在
 * 行数与时间行数完全一致时才逐行合并，不一致时宁可隐藏该语言段，也不把错位内容贴到别的
 * 歌词上（与桌面 decodeLanguageLine 的 type 约定一致）。
 */
object LyricParser {
    private const val KRC_HEADER_BYTES = 4
    private const val MAX_DECODED_BYTES = 2 * 1024 * 1024
    private const val MAX_LINES = 2_000
    private const val MAX_LINE_CHARS = 2_000
    private val krcKey = byteArrayOf(
        64, 71, 97, 119, 94, 50, 116, 71,
        81, 54, 49, 45, 206.toByte(), 210.toByte(), 110, 105,
    )
    private val timeTag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val lrcOffset = Regex("^\\s*\\[offset:([+-]?\\d+)]\\s*$")
    private val krcTimedLine = Regex("^\\[(\\d+),(\\d+)](.*)$")
    private val krcCharTag = Regex("<[^>]*>")
    private val krcCharSegment = Regex("<(\\d+),(\\d+),(\\d+)>([^<]*)")
    private val bracketPart = Regex("[（(\\[【].*?[）)\\]】]")
    private val featureSuffix = Regex("(?i)\\s+(?:feat\\.?|ft\\.?)\\s+.*$")
    private val artistSeparator = Regex("[/、,，&;；]|\\b(?:feat\\.?|ft\\.?)\\b", RegexOption.IGNORE_CASE)
    private val whiteSpace = Regex("\\s+")
    private val punctuation = Regex("[\\p{Punct}，。！？、；：…—·・]")
    private val pureLineNormalized = setOf(
        "纯音乐",
        "纯音乐请欣赏",
        "纯音乐敬请欣赏",
        "此歌曲为没有填词的纯音乐",
        "此歌曲为没有填词的纯音乐请欣赏",
        "请欣赏",
        "instrumental",
        "instrumentalmusic",
    )
    private val instrumentalTitleMarkers = listOf(
        "纯音乐",
        "伴奏",
        "钢琴版",
        "钢琴曲",
        "演奏版",
        "器乐版",
        "instrumental",
        "karaoke",
        "off vocal",
        "backing track",
    )

    private data class TimedLine(
        val startMs: Long,
        val text: String,
        val characters: List<LyricChar>,
    )

    /**
     * 解码酷狗 KRC：Base64 → 跳过 4 字节文件头 → 16 字节循环 XOR → zlib inflate → UTF-8。
     * 任何格式错误都返回 null，由调用方回退普通 LRC。
     */
    fun decodeKrc(base64Content: String): String? {
        return try {
            val raw = Base64.getMimeDecoder().decode(base64Content.trim())
            if (raw.size <= KRC_HEADER_BYTES) return null
            val data = raw.copyOfRange(KRC_HEADER_BYTES, raw.size)
            for (index in data.indices) {
                data[index] = (data[index].toInt() xor krcKey[index % krcKey.size].toInt()).toByte()
            }
            val inflater = Inflater()
            try {
                inflater.setInput(data)
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (!inflater.finished()) {
                    val count = inflater.inflate(buffer)
                    if (count == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) return null
                        continue
                    }
                    total += count
                    if (total > MAX_DECODED_BYTES) return null
                    output.write(buffer, 0, count)
                }
                if (total == 0) return null
                output.toString(Charsets.UTF_8.name())
            } finally {
                inflater.end()
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 解析解码后的 KRC 文本。保留行级时间、翻译/音译段以及主歌词的逐字时间（KRC 标签
     * `<offset,duration,flags>text`，offset 相对行起始）；字符文本拼接结果必须与行文本
     * 完全一致，否则放弃逐字时间只保留行文本，避免错位高亮。
     */
    fun parseKrc(text: String): List<LyricLine> {
        val normalized = text.removePrefix("\uFEFF")
        val timed = mutableListOf<TimedLine>()
        var languageBase64: String? = null
        for (raw in normalized.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[language:") && line.endsWith("]") && line.length > 11) {
                languageBase64 = line.substring(10, line.length - 1).trim()
                continue
            }
            val match = krcTimedLine.matchEntire(line) ?: continue
            if (timed.size >= MAX_LINES) break
            val start = match.groupValues[1].toLongOrNull() ?: continue
            val body = match.groupValues[3]
            val lyric = decodeEntities(krcCharTag.replace(body, "")).trim().take(MAX_LINE_CHARS)
            val rawCharacters = parseKrcCharacters(body, start)
            val characters = if (rawCharacters.joinToString("") { it.text } == lyric) {
                rawCharacters
            } else {
                emptyList()
            }
            timed += TimedLine(start, lyric, characters)
        }
        if (timed.isEmpty()) return emptyList()
        val languageRows = languageBase64?.let { parseLanguageRows(it, timed.size) }
        val translations = languageRows?.first ?: emptyList()
        val romanizations = languageRows?.second ?: emptyList()
        return timed.mapIndexedNotNull { index, line ->
            val translation = translations.getOrNull(index).orEmpty().trim().take(MAX_LINE_CHARS)
            val romanized = romanizations.getOrNull(index).orEmpty().trim().take(MAX_LINE_CHARS)
            if (line.text.isEmpty() && translation.isEmpty() && romanized.isEmpty()) {
                null
            } else {
                LyricLine(
                    timeMs = line.startMs,
                    text = line.text,
                    translation = translation,
                    romanized = romanized,
                    characters = line.characters,
                )
            }
        }.sortedBy { it.timeMs }
    }

    private fun parseKrcCharacters(body: String, lineStartMs: Long): List<LyricChar> {
        val result = mutableListOf<LyricChar>()
        var totalChars = 0
        for (segment in krcCharSegment.findAll(body)) {
            val offset = segment.groupValues[1].toLongOrNull() ?: continue
            val duration = segment.groupValues[2].toLongOrNull() ?: 0L
            val decoded = decodeEntities(segment.groupValues[4])
            if (decoded.isEmpty()) continue
            val remaining = MAX_LINE_CHARS - totalChars
            if (remaining <= 0) break
            val clipped = decoded.take(remaining)
            result += LyricChar(
                startMs = (lineStartMs + offset).coerceAtLeast(0L),
                durationMs = duration.coerceAtLeast(0L),
                text = clipped,
            )
            totalChars += clipped.length
        }
        return result
    }

    /** 解析酷狗普通 LRC；兼容多时间标签、毫秒/厘秒和 `[offset:]`。 */
    fun parseLrc(text: String): List<LyricLine> {
        val normalized = text.removePrefix("\uFEFF")
        var offsetMs = 0L
        for (raw in normalized.lineSequence()) {
            val match = lrcOffset.matchEntire(raw) ?: continue
            offsetMs = match.groupValues[1].toLongOrNull()?.coerceIn(-86_400_000L, 86_400_000L) ?: 0L
            break
        }
        val lines = mutableListOf<LyricLine>()
        for (raw in normalized.lineSequence()) {
            val tags = timeTag.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val lyric = raw.replace(timeTag, "").trim()
            if (lyric.isBlank()) continue
            for (tag in tags) {
                if (lines.size >= MAX_LINES) break
                val minutes = tag.groupValues[1].toLongOrNull() ?: continue
                val seconds = tag.groupValues[2].toLongOrNull() ?: continue
                val fraction = tag.groupValues[3]
                val millis = when (fraction.length) {
                    0 -> 0L
                    1 -> (fraction + "00").toLong()
                    2 -> (fraction + "0").toLong()
                    else -> fraction.take(3).toLong()
                }
                val time = ((minutes * 60_000L) + (seconds * 1000L) + millis + offsetMs)
                    .coerceAtLeast(0L)
                lines += LyricLine(time, lyric.take(MAX_LINE_CHARS))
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

    /** KRC 里的“纯音乐，请欣赏”等占位行不应被当成有歌词。 */
    fun isInstrumentalLines(lines: List<LyricLine>): Boolean {
        return lines.isNotEmpty() && lines.all { line ->
            val normalized = punctuation.replace(whiteSpace.replace(line.text.trim().lowercase(Locale.ROOT), ""), "")
            normalized in pureLineNormalized ||
                (normalized.startsWith("纯音乐") && line.translation.isBlank() && line.romanized.isBlank())
        }
    }

    /** 仅用于在请求前识别明确的纯音乐/伴奏元数据，避免把原曲歌词贴到伴奏上。 */
    fun looksLikeInstrumentalTrack(track: Track): Boolean {
        val text = Normalizer.normalize(
            "${track.title} ${track.album}",
            Normalizer.Form.NFKC,
        ).lowercase(Locale.ROOT)
        return instrumentalTitleMarkers.any { marker ->
            if (marker.any { it.code > 127 }) text.contains(marker) else Regex("\\b${Regex.escape(marker)}\\b").containsMatchIn(text)
        }
    }

    internal fun normalizeTitle(raw: String): String {
        var text = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        text = bracketPart.replace(text, " ")
        text = featureSuffix.replace(text, " ")
        text = text.lowercase(Locale.ROOT)
        return text.filter { it.isLetterOrDigit() }
    }

    internal fun normalizeArtistTokens(raw: String): Set<String> {
        var text = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        text = bracketPart.replace(text, " ")
        return text.split(artistSeparator)
            .map { part -> part.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    internal fun isUnknownArtist(raw: String): Boolean {
        val tokens = normalizeArtistTokens(raw)
        return tokens.isEmpty() || tokens.all { it in unknownArtistTokens }
    }

    private fun decodeEntities(text: String): String {
        return text.replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    /** 返回 (翻译行, 音译行)。只接受 type 1 = 翻译、type 0 = 音译，且行数必须与主歌词一致。 */
    private fun parseLanguageRows(base64: String, expectedRows: Int): Pair<List<String>, List<String>> {
        return try {
            val root = JSONObject(String(Base64.getDecoder().decode(base64.trim()), Charsets.UTF_8))
            val content = root.optJSONArray("content") ?: return emptyList<String>() to emptyList()
            var translation: List<String>? = null
            var romanization: List<String>? = null
            for (i in 0 until content.length()) {
                val entry = content.optJSONObject(i) ?: continue
                val type = entry.optInt("type", -1)
                if (type != 0 && type != 1) continue
                val rows = entry.optJSONArray("lyricContent") ?: continue
                if (rows.length() != expectedRows) continue
                val parsed = buildList {
                    for (rowIndex in 0 until rows.length()) {
                        val row = rows.opt(rowIndex)
                        val text = when (row) {
                            is JSONArray -> buildString {
                                for (cell in 0 until row.length()) append(row.optString(cell))
                            }
                            is String -> row
                            else -> ""
                        }
                        add(text.trim().take(MAX_LINE_CHARS))
                    }
                }
                if (type == 1 && translation == null) translation = parsed
                if (type == 0 && romanization == null) romanization = parsed
                if (translation != null && romanization != null) break
            }
            (translation.orEmpty() to romanization.orEmpty())
        } catch (_: Throwable) {
            emptyList<String>() to emptyList()
        }
    }

    private val unknownArtistTokens = setOf(
        "未知歌手",
        "未知艺术家",
        "未知",
        "unknown",
        "unknownartist",
    )
}

/**
 * 候选过滤与排序。
 *
 * 身份校验规则：
 * - 标题规范化后必须相等（忽略括号内版本说明、大小写、空白和标点）；
 * - 已知歌手必须至少有一个共同名字，否则直接拒绝，避免同名翻唱；
 * - 歌手已知时允许时长的合理偏差（8 秒与 5% 取大，最多 20 秒）；歌手未知时收紧到 2 秒。
 * - 没有匹配候选时返回空，由调用方明确显示“无歌词/纯音乐/失败”，不能退而取第二名。
 */
object LyricMatcher {
    fun select(track: Track, candidates: List<LyricCandidate>, limit: Int = 3): List<LyricCandidate> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        val wantedTitle = LyricParser.normalizeTitle(track.title)
        if (wantedTitle.isEmpty()) return emptyList()
        val trackArtistUnknown = LyricParser.isUnknownArtist(track.artist)
        val trackArtists = LyricParser.normalizeArtistTokens(track.artist)
        val matched = candidates.mapNotNull { candidate ->
            if (candidate.id.isBlank() || candidate.accessKey.isBlank()) return@mapNotNull null
            val candidateTitle = candidateTitle(candidate)
            if (candidateTitle != wantedTitle) return@mapNotNull null

            val candidateArtistUnknown = candidate.singer.isBlank() ||
                LyricParser.isUnknownArtist(candidate.singer)
            val artistMatch: Boolean? = when {
                trackArtistUnknown || candidateArtistUnknown -> null
                else -> artistsOverlap(trackArtists, LyricParser.normalizeArtistTokens(candidate.singer))
            }
            if (artistMatch == false) return@mapNotNull null

            val hasBothDurations = track.durationMs > 0L && candidate.durationMs > 0L
            val durationDiff = if (hasBothDurations) abs(track.durationMs - candidate.durationMs) else null
            if (artistMatch == true) {
                if (durationDiff != null) {
                    val tolerance = max(8_000L, (track.durationMs * 5L) / 100L).coerceAtMost(20_000L)
                    if (durationDiff > tolerance) return@mapNotNull null
                }
            } else {
                if (durationDiff == null || durationDiff > 2_000L) return@mapNotNull null
            }
            CandidateMatch(candidate, artistMatch, durationDiff)
        }.sortedWith(
            compareBy<CandidateMatch> {
                if (it.artistMatch == true) 0 else 1
            }.thenByDescending { it.candidate.score }
                .thenBy { it.durationDiff ?: Long.MAX_VALUE }
                .thenByDescending { it.candidate.krcType }
                .thenByDescending { it.candidate.id },
        ).take(limit)
        return matched.map { it.candidate }
    }

    private data class CandidateMatch(
        val candidate: LyricCandidate,
        val artistMatch: Boolean?,
        val durationDiff: Long?,
    )

    private fun candidateTitle(candidate: LyricCandidate): String {
        var song = candidate.song.trim()
        val singer = candidate.singer.trim()
        if (singer.isNotBlank()) {
            for (prefix in listOf("$singer - ", "$singer-", "$singer – ", "$singer — ")) {
                if (song.startsWith(prefix, ignoreCase = true)) {
                    song = song.removePrefix(prefix).trim()
                    break
                }
            }
            for (suffix in listOf(" - $singer", "-$singer", " – $singer", " — $singer")) {
                if (song.endsWith(suffix, ignoreCase = true)) {
                    song = song.removeSuffix(suffix).trim()
                    break
                }
            }
        }
        return LyricParser.normalizeTitle(song)
    }

    private fun artistsOverlap(wanted: Set<String>, other: Set<String>): Boolean {
        if (wanted.isEmpty() || other.isEmpty()) return false
        for (left in wanted) {
            for (right in other) {
                if (left == right) return true
                if (left.length >= 2 && right.length >= 2 &&
                    (left.contains(right) || right.contains(left))
                ) {
                    return true
                }
                // 酷狗候选常把日文姓名里的「師」写成简体「师」；只对足够长的近似名字放宽一个字符，
                // 不放宽整个歌手校验，避免把同名不同歌手的翻唱直接当成原唱。
                if (left.length >= 3 && right.length >= 3 && oneEditApart(left, right)) {
                    return true
                }
            }
        }
        return false
    }

    private fun oneEditApart(left: String, right: String): Boolean {
        if (abs(left.length - right.length) > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < left.length && j < right.length) {
            if (left[i] == right[j]) {
                i++
                j++
            } else {
                edits++
                if (edits > 1) return false
                if (left.length > right.length) {
                    i++
                } else if (right.length > left.length) {
                    j++
                } else {
                    i++
                    j++
                }
            }
        }
        if (i < left.length || j < right.length) edits++
        return edits <= 1
    }
}

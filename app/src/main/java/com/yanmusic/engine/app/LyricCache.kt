package com.yanmusic.engine.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * 按曲目身份缓存歌词/翻译的有界本地缓存。
 *
 * - 最多 [maxEntries] 首，超出时淘汰最久未使用的文件；
 * - 条目保存 [ttlMs] 后过期，读取到过期文件会删除并重新请求；
 * - 只缓存 LOADED / EMPTY / INSTRUMENTAL，不缓存 FAILED，失败后可以重试；
 * - 损坏、非本版本或超大的文件按未命中处理，不抛出到播放线程；
 * - [put] 可携带 [epoch] 防止清理缓存后，旧请求的迟到结果又写回来。
 */
class LyricCache(
    private val directory: File,
    private val maxEntries: Int = 80,
    private val ttlMs: Long = 72L * 60L * 60L * 1000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    data class Entry(
        val state: LyricLoadState,
        val lines: List<LyricLine>,
        val savedAtMs: Long,
    )

    private var epochValue = 0L
    private val entryLimit = maxEntries.coerceAtLeast(1)

    fun keyFor(track: Track): String? {
        val hash = track.hash.trim().lowercase(Locale.ROOT)
        if (hash.isEmpty()) return null
        return "$hash:${track.durationMs}"
    }

    @Synchronized
    fun epoch(): Long = epochValue

    @Synchronized
    fun get(key: String): Entry? {
        val now = clock()
        val file = fileFor(key)
        if (!file.isFile) return null
        val entry = readEntry(file, key) ?: run {
            runCatching { file.delete() }
            null
        } ?: return null
        if (entry.savedAtMs > now || now - entry.savedAtMs > ttlMs) {
            runCatching { file.delete() }
            return null
        }
        runCatching { file.setLastModified(now.coerceAtLeast(0L)) }
        return entry
    }

    @Synchronized
    fun put(
        key: String,
        state: LyricLoadState,
        lines: List<LyricLine>,
        epoch: Long? = null,
    ): Boolean {
        if (state != LyricLoadState.LOADED && state != LyricLoadState.EMPTY &&
            state != LyricLoadState.INSTRUMENTAL
        ) {
            return false
        }
        if (epoch != null && epoch != epochValue) return false
        if (state == LyricLoadState.LOADED && lines.isEmpty()) return false
        val now = clock()
        return runCatching {
            directory.mkdirs()
            pruneExpiredLocked(now)
            val target = fileFor(key)
            val temp = File(directory, "${target.name}.tmp")
            val payload = serialize(key, state, lines, now)
            temp.writeText(payload, Charsets.UTF_8)
            if (target.exists() && !target.delete()) return false
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target.setLastModified(now.coerceAtLeast(0L))
            trimToLimitLocked()
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun clear() {
        epochValue++
        val files = directory.listFiles() ?: return
        for (file in files) {
            if (file.isFile && (file.name.endsWith(".json") || file.name.endsWith(".tmp"))) {
                runCatching { file.delete() }
            }
        }
    }

    /** 清理过期条目后返回当前文件数，主要用于验证缓存上限。 */
    @Synchronized
    fun size(): Int {
        if (!directory.isDirectory) return 0
        pruneExpiredLocked(clock())
        return listFiles().size
    }

    private fun serialize(key: String, state: LyricLoadState, lines: List<LyricLine>, now: Long): String {
        val root = JSONObject()
        root.put("version", FORMAT_VERSION)
        root.put("key", key)
        root.put("savedAt", now)
        root.put("state", state.name)
        val array = JSONArray()
        lines.take(MAX_LINES).forEach { line ->
            val characters = JSONArray()
            line.characters.take(MAX_CHARS_PER_LINE).forEach { character ->
                characters.put(
                    JSONObject()
                        .put("t", character.startMs)
                        .put("d", character.durationMs)
                        .put("x", character.text.take(MAX_TEXT_CHARS)),
                )
            }
            array.put(
                JSONObject()
                    .put("t", line.timeMs)
                    .put("x", line.text.take(MAX_TEXT_CHARS))
                    .put("tr", line.translation.take(MAX_TEXT_CHARS))
                    .put("ro", line.romanized.take(MAX_TEXT_CHARS))
                    .put("ch", characters),
            )
        }
        root.put("lines", array)
        return root.toString()
    }

    private fun readEntry(file: File, expectedKey: String?): Entry? {
        if (file.length() <= 0L || file.length() > MAX_FILE_BYTES) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            if (root.optInt("version", 0) != FORMAT_VERSION) return null
            if (expectedKey != null && root.optString("key") != expectedKey) return null
            val savedAt = root.optLong("savedAt", -1L)
            if (savedAt <= 0L) return null
            val state = runCatching { LyricLoadState.valueOf(root.optString("state")) }.getOrNull()
                ?: return null
            if (state != LyricLoadState.LOADED && state != LyricLoadState.EMPTY &&
                state != LyricLoadState.INSTRUMENTAL
            ) {
                return null
            }
            val array = root.optJSONArray("lines") ?: return null
            if (array.length() > MAX_LINES) return null
            val lines = buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: return null
                    val text = item.optString("x")
                    val translation = item.optString("tr")
                    val romanized = item.optString("ro")
                    if (text.length > MAX_TEXT_CHARS || translation.length > MAX_TEXT_CHARS ||
                        romanized.length > MAX_TEXT_CHARS
                    ) {
                        return null
                    }
                    val characterArray = item.optJSONArray("ch")
                    if (characterArray != null && characterArray.length() > MAX_CHARS_PER_LINE) return null
                    val characters = if (characterArray == null) {
                        emptyList()
                    } else {
                        buildList {
                            for (characterIndex in 0 until characterArray.length()) {
                                val character = characterArray.optJSONObject(characterIndex) ?: continue
                                val characterText = character.optString("x")
                                if (characterText.length > MAX_TEXT_CHARS) return null
                                add(
                                    LyricChar(
                                        startMs = character.optLong("t", -1L).coerceAtLeast(0L),
                                        durationMs = character.optLong("d", 0L).coerceAtLeast(0L),
                                        text = characterText,
                                    ),
                                )
                            }
                        }
                    }
                    add(
                        LyricLine(
                            timeMs = item.optLong("t", -1L).coerceAtLeast(0L),
                            text = text,
                            translation = translation,
                            romanized = romanized,
                            characters = characters,
                        ),
                    )
                }
            }
            if (state == LyricLoadState.LOADED && lines.isEmpty()) return null
            Entry(state, lines, savedAt)
        }.getOrNull()
    }

    private fun pruneExpiredLocked(now: Long) {
        directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".tmp") && now - it.lastModified() > 60_000L }
            ?.forEach { runCatching { it.delete() } }
        for (file in listFiles()) {
            val entry = readEntry(file, null)
            if (entry == null) {
                runCatching { file.delete() }
                continue
            }
            if (entry.savedAtMs > now || now - entry.savedAtMs > ttlMs) {
                runCatching { file.delete() }
            }
        }
    }

    private fun trimToLimitLocked() {
        val files = listFiles()
        if (files.size <= entryLimit) return
        files.sortedWith(
            compareBy<File> { it.lastModified() }.thenBy { it.name },
        ).take(files.size - entryLimit).forEach { old ->
            runCatching { old.delete() }
        }
    }

    private fun listFiles(): List<File> {
        return directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            .orEmpty()
    }

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.json")
    }

    companion object {
    private const val FORMAT_VERSION = 3
        private const val MAX_FILE_BYTES = 1_000_000L
        private const val MAX_LINES = 2_000
    private const val MAX_TEXT_CHARS = 2_000
    private const val MAX_CHARS_PER_LINE = 2_000
        const val DEFAULT_TTL_MS = 72L * 60L * 60L * 1000L
        const val DEFAULT_MAX_ENTRIES = 80
    }
}

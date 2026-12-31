package com.yanmusic.engine.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * 本机听歌档案事件仓：启动同步读入内存，写入按顺序异步落 Room（独立数据库，
 * 不依赖登录、不上传）。数据库不可用时不崩溃播放层，只在本次会话内存中保留事件。
 */
class JournalStore(context: Context) {
    private val appContext = context.applicationContext
    private val database: JournalDatabase? = runCatching { JournalDatabase.open(appContext) }.getOrNull()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _events = MutableStateFlow<List<JournalPlayEvent>>(emptyList())
    val events: StateFlow<List<JournalPlayEvent>> = _events.asStateFlow()

    @Volatile
    private var baselineSynthesized = false

    init {
        val loaded = runCatching {
            runBlocking(Dispatchers.IO) {
                val dao = database?.journalDao() ?: return@runBlocking null
                val rows = dao.loadEvents().map { it.toModel() }
                val meta = dao.loadMeta()
                rows to (meta?.baselineSynthesized ?: false)
            }
        }.getOrNull()
        if (loaded != null) {
            _events.value = JournalCalculator.normalize(loaded.first)
            baselineSynthesized = loaded.second
        }
    }

    /** 从旧播放历史合成一次近似基线；旧记录时间戳为 0 的不参与。清空后不会再次合成。 */
    @Synchronized
    fun ensureBaseline(history: List<HistoryEntry>) {
        if (baselineSynthesized) return
        baselineSynthesized = true
        val synthesized = JournalCalculator.synthesizeBaselineEvents(history)
        if (synthesized.isNotEmpty()) {
            var merged = _events.value
            for (event in synthesized) merged = JournalCalculator.append(merged, event)
            _events.value = merged
        }
        val dao = database?.journalDao() ?: return
        scope.launch {
            runCatching {
                if (synthesized.isNotEmpty()) {
                    dao.upsertEvents(synthesized.map { it.toEntity() })
                    dao.trimTo(JournalCalculator.MAX_EVENTS)
                }
                dao.upsertMeta(JournalMetaEntity(id = 1, baselineSynthesized = true))
            }
        }
    }

    /** 记录一次真实播放事件（同 id 幂等）；不修改历史队列或收藏。 */
    @Synchronized
    fun recordPlay(track: Track, playedAtMs: Long = System.currentTimeMillis()) {
        val event = JournalCalculator.createPlayEvent(track, playedAtMs) ?: return
        if (_events.value.any { it.id == event.id }) return
        _events.value = JournalCalculator.append(_events.value, event)
        val dao = database?.journalDao() ?: return
        scope.launch {
            runCatching {
                dao.upsertEvents(listOf(event.toEntity()))
                dao.trimTo(JournalCalculator.MAX_EVENTS)
            }
        }
    }

    @Synchronized
    fun setMood(eventId: String, mood: String) {
        val current = _events.value
        val next = JournalCalculator.applyMood(current, eventId, mood)
        if (next == current) return
        _events.value = next
        val updated = next.firstOrNull { it.id == eventId } ?: return
        val dao = database?.journalDao() ?: return
        scope.launch {
            runCatching { dao.upsertEvents(listOf(updated.toEntity())) }
        }
    }

    /** 清空事件但保留基线标记，避免清空后由旧历史再次填回；年度回顾等随之归零。 */
    @Synchronized
    fun clear() {
        _events.value = emptyList()
        val dao = database?.journalDao() ?: return
        scope.launch {
            runCatching { dao.clearEvents() }
        }
    }
}

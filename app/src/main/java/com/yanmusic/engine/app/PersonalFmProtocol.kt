package com.yanmusic.engine.app

import org.json.JSONObject

/**
 * 私人 FM 响应的解析入口。桌面 `fetchPersonalFmSongs` 用 extractList + mapTopSong；
 * 这里复用 ExploreProtocol 的同字段解析，响应常见形态为 data.song_list / data.info / data.list。
 */
object PersonalFmProtocol {
    fun parse(root: JSONObject): List<Track> = ExploreProtocol.parseTracks(root)
}

/** 私人 FM 在队列末尾追加新批次时，只追加尚未出现在当前队列中的曲目。 */
object PersonalFmQueue {
    fun fresh(batch: List<Track>, existing: List<Track>): List<Track> {
        val seen = existing.mapTo(HashSet()) { it.id }
        return batch.filter { track -> seen.add(track.id) }
    }
}

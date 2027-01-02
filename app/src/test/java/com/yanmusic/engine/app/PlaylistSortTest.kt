package com.yanmusic.engine.app

import org.junit.Test
import kotlin.test.assertEquals

class PlaylistSortTest {
    private fun entry(
        id: String,
        name: String,
        createTime: Long = 0L,
        isDefault: Boolean = false,
        isOwner: Boolean = true,
    ) = UserPlaylistEntry(
        listId = id,
        gid = "",
        name = name,
        isOwner = isOwner,
        isDefault = isDefault,
        createTime = createTime,
    )

    private val created = listOf(
        entry("1", "默认收藏", createTime = 100, isDefault = true),
        entry("2", "我喜欢", createTime = 50, isDefault = true),
        entry("10", "写作业", createTime = 300),
        entry("11", "1", createTime = 100),
        entry("12", "2号", createTime = 500),
        entry("13", "唯一", createTime = 200),
    )

    @Test
    fun defaultOrderKeepsOriginalList() {
        assertEquals(
            listOf("默认收藏", "我喜欢", "写作业", "1", "2号", "唯一"),
            UserPlaylistProtocol.sortCreated(created, PlaylistSortOrder.DEFAULT).map { it.name },
        )
    }

    @Test
    fun createdPinsDefaultPlaylistsThenSortsRest() {
        val byTimeAsc = UserPlaylistProtocol.sortCreated(created, PlaylistSortOrder.TIME_ASC)
        assertEquals(
            listOf("默认收藏", "我喜欢", "1", "唯一", "写作业", "2号"),
            byTimeAsc.map { it.name },
        )
        val byTimeDesc = UserPlaylistProtocol.sortCreated(created, PlaylistSortOrder.TIME_DESC)
        assertEquals(
            listOf("默认收藏", "我喜欢", "2号", "写作业", "唯一", "1"),
            byTimeDesc.map { it.name },
        )
        // 置顶歌单保持原顺序，不受排序影响
        assertEquals(listOf("默认收藏", "我喜欢"), byTimeDesc.take(2).map { it.name })
    }

    @Test
    fun nameSortUsesLocaleCollatorAndReverses() {
        val entries = listOf(
            entry("1", "b歌单"),
            entry("2", "A歌单"),
            entry("3", "a歌单"),
            entry("4", "中文"),
        )
        val asc = UserPlaylistProtocol.sortEntries(entries, PlaylistSortOrder.NAME_ASC).map { it.listId }
        val desc = UserPlaylistProtocol.sortEntries(entries, PlaylistSortOrder.NAME_DESC).map { it.listId }
        // 大小写不敏感：A歌单 与 a歌单 视为相等并相邻（稳定排序保持原相对顺序），b歌单 其后，中文最后
        assertEquals(setOf("2", "3"), asc.take(2).toSet())
        assertEquals("1", asc[2])
        assertEquals("4", asc.last())
        // 倒序：中文在前，b歌单 其次，A/a 仍相邻在后
        assertEquals("4", desc.first())
        assertEquals("1", desc[1])
        assertEquals(setOf("2", "3"), desc.drop(2).toSet())
    }

    @Test
    fun favoritedSortExcludesDefaultAndKeepsEmpty() {
        val favorited = listOf(
            entry("20", "收藏B", createTime = 10, isOwner = false),
            entry("21", "收藏A", createTime = 30, isOwner = false),
        )
        assertEquals(
            listOf("收藏A", "收藏B"),
            UserPlaylistProtocol.sortFavorited(favorited, PlaylistSortOrder.TIME_DESC).map { it.name },
        )
        assertEquals(
            listOf("收藏B", "收藏A"),
            UserPlaylistProtocol.sortFavorited(favorited, PlaylistSortOrder.TIME_ASC).map { it.name },
        )
        assertEquals(emptyList(), UserPlaylistProtocol.sortFavorited(emptyList(), PlaylistSortOrder.NAME_ASC))
        // 默认歌单不参与收藏排序
        val withDefault = listOf(entry("1", "默认收藏", isDefault = true)) + favorited
        assertEquals(2, UserPlaylistProtocol.sortFavorited(withDefault, PlaylistSortOrder.NAME_ASC).size)
    }

    @Test
    fun sortOrderFromKeyFallsBackToDefault() {
        assertEquals(PlaylistSortOrder.TIME_DESC, PlaylistSortOrder.fromKey("time-desc"))
        assertEquals(PlaylistSortOrder.NAME_ASC, PlaylistSortOrder.fromKey("name-asc"))
        assertEquals(PlaylistSortOrder.DEFAULT, PlaylistSortOrder.fromKey("unknown"))
        assertEquals(PlaylistSortOrder.DEFAULT, PlaylistSortOrder.fromKey(null))
        assertEquals(
            listOf("默认顺序", "时间正序", "时间倒序", "字母正序", "字母倒序"),
            PlaylistSortOrder.entries.map { it.label },
        )
    }
}

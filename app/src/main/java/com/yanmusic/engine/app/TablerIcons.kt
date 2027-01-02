package com.yanmusic.engine.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * 与桌面端 YanMusic 相同的 Tabler 线性图标（`@iconify/icons-tabler`）。
 *
 * 路径数据直接取自桌面端依赖（viewBox 24×24、2px 描边、圆角端点与连接），
 * 供播放页与播放控制相关按钮使用，避免移动端 Material 实心图标与桌面风格不一致。
 */
internal object TablerIcons {
    val ChevronDown: ImageVector by lazy {
        strokeIcon("TablerChevronDown", "m6 9l6 6l6-6")
    }
    val DotsVertical: ImageVector by lazy {
        strokeIcon(
            "TablerDotsVertical",
            "M11 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0m0 7a1 1 0 1 0 2 0a1 1 0 1 0-2 0m0-14a1 1 0 1 0 2 0a1 1 0 1 0-2 0",
        )
    }
    val Dots: ImageVector by lazy {
        strokeIcon(
            "TablerDots",
            "M4 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0m7 0a1 1 0 1 0 2 0a1 1 0 1 0-2 0m7 0a1 1 0 1 0 2 0a1 1 0 1 0-2 0",
        )
    }
    val Playlist: ImageVector by lazy {
        strokeIcon(
            "TablerPlaylist",
            "M11 17a3 3 0 1 0 6 0a3 3 0 1 0-6 0m6 0V4h4m-8 1H3m0 4h10m-4 4H3",
        )
    }
    val MusicPlus: ImageVector by lazy {
        strokeIcon(
            "TablerMusicPlus",
            "M3 17a3 3 0 1 0 6 0a3 3 0 0 0-6 0m6 0V4h10v8M9 8h10m-3 11h6m-3-3v6",
        )
    }
    val Heart: ImageVector by lazy {
        strokeIcon("TablerHeart", "M19.5 12.572L12 20l-7.5-7.428A5 5 0 1 1 12 6.006a5 5 0 1 1 7.5 6.572")
    }
    val HeartFilled: ImageVector by lazy {
        filledIcon(
            "TablerHeartFilled",
            "M6.979 3.074a6 6 0 0 1 4.988 1.425l.037.033l.034-.03a6 6 0 0 1 4.733-1.44l.246.036a6 6 0 0 1 3.364 10.008l-.18.185l-.048.041l-7.45 7.379a1 1 0 0 1-1.313.082l-.094-.082l-7.493-7.422A6 6 0 0 1 6.979 3.074z",
        )
    }
    val Music: ImageVector by lazy {
        strokeIcon(
            "TablerMusic",
            "M3 17a3 3 0 1 0 6 0a3 3 0 0 0-6 0m10 0a3 3 0 1 0 6 0a3 3 0 0 0-6 0",
            "M9 17V4h10v13M9 8h10",
        )
    }
    val MusicOff: ImageVector by lazy {
        strokeIcon(
            "TablerMusicOff",
            "M3 17a3 3 0 1 0 6 0a3 3 0 1 0-6 0m11.42-2.55a3 3 0 1 0 4.138 4.119M9 17V9m0-4V4h10v11m-7-7h7M3 3l18 18",
        )
    }
    val AlertTriangle: ImageVector by lazy {
        strokeIcon(
            "TablerAlertTriangle",
            "M12 9v4m-1.637-9.409L2.257 17.125a1.914 1.914 0 0 0 1.636 2.871h16.214a1.914 1.914 0 0 0 1.636-2.87L13.637 3.59a1.914 1.914 0 0 0-3.274 0zM12 16h.01",
        )
    }
    val Repeat: ImageVector by lazy {
        strokeIcon(
            "TablerRepeat",
            "M4 12V9a3 3 0 0 1 3-3h13m-3-3l3 3l-3 3m3 3v3a3 3 0 0 1-3 3H4m3 3l-3-3l3-3",
        )
    }
    val RepeatOnce: ImageVector by lazy {
        strokeIcon(
            "TablerRepeatOnce",
            "M4 12V9a3 3 0 0 1 3-3h13m-3-3l3 3l-3 3m3 3v3a3 3 0 0 1-3 3H4m3 3l-3-3l3-3m4-4l1-1v4",
        )
    }
    val Shuffle: ImageVector by lazy {
        strokeIcon(
            "TablerShuffle",
            "m18 4l3 3l-3 3m0 10l3-3l-3-3",
            "M3 7h3a5 5 0 0 1 5 5a5 5 0 0 0 5 5h5m0-10h-5a4.978 4.978 0 0 0-3 1m-4 8a4.984 4.984 0 0 1-3 1H3",
        )
    }
    val Gauge: ImageVector by lazy {
        strokeIcon(
            "TablerGauge",
            "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0",
            "M11 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0m2.41-1.41L16 8m-9 4a5 5 0 0 1 5-5",
        )
    }
    val Adjustments: ImageVector by lazy {
        strokeIcon(
            "TablerAdjustments",
            "M4 10a2 2 0 1 0 4 0a2 2 0 0 0-4 0m2-6v4m0 4v8m4-4a2 2 0 1 0 4 0a2 2 0 0 0-4 0m2-12v10m0 4v2m4-13a2 2 0 1 0 4 0a2 2 0 0 0-4 0m2-3v1m0 4v11",
        )
    }
    val List: ImageVector by lazy {
        strokeIcon("TablerList", "M9 6h11M9 12h11M9 18h11M5 6v.01M5 12v.01M5 18v.01")
    }
    val PlayerSkipBack: ImageVector by lazy {
        strokeIcon("TablerPlayerSkipBack", "M20 5v14L8 12zM4 5v14")
    }
    val PlayerSkipForward: ImageVector by lazy {
        strokeIcon("TablerPlayerSkipForward", "M4 5v14l12-7zm16 0v14")
    }
    val Play: ImageVector by lazy {
        strokeIcon(
            "TablerPlay",
            "M5 5v14a2 2 0 0 0 2.75 1.84L20 13.74a2 2 0 0 0 0-3.5L7.75 3.14A2 2 0 0 0 5 4.89",
        )
    }
    val Pause: ImageVector by lazy {
        strokeIcon(
            "TablerPause",
            "M6 4h2a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
            "M16 4h2a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-2a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
        )
    }
    val X: ImageVector by lazy {
        strokeIcon("TablerX", "M18 6L6 18M6 6l12 12")
    }
    val Check: ImageVector by lazy {
        strokeIcon("TablerCheck", "m5 12l5 5L20 7")
    }
    val Trash: ImageVector by lazy {
        strokeIcon(
            "TablerTrash",
            "M4 7h16m-10 4v6m4-6v6M5 7l1 12a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2l1-12M9 7V4a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v3",
        )
    }

    /** 桌面 `iconArrowsSort`（Tabler arrows-sort）：侧栏“歌单排序”按钮。 */
    val ArrowsSort: ImageVector by lazy {
        strokeIcon(
            "TablerArrowsSort",
            "M3 9l4 -4l4 4",
            "M7 5v14",
            "M21 15l-4 4l-4 -4",
            "M17 19v-14",
        )
    }

    /** 桌面端 `AudioWaveIcon.vue`：音质按钮的 26×26 实心声波图标。 */
    val AudioWave: ImageVector by lazy {
        filledIcon(
            "YanAudioWave",
            "M18.813 2.031a.95.95 0 0 0-.75.969v19a.95.95 0 1 0 1.875 0V3a.95.95 0 0 0-1.032-.969a1 1 0 0 0-.093 0m-12 1a.95.95 0 0 0-.75.969v17a.95.95 0 1 0 1.875 0V4a.95.95 0 0 0-1.032-.969a1 1 0 0 0-.093 0m9 3a.95.95 0 0 0-.75.969v11a.95.95 0 1 0 1.874 0V7a.95.95 0 0 0-1.03-.969a1 1 0 0 0-.095 0zm-12 1a.95.95 0 0 0-.75.969v9a.95.95 0 1 0 1.874 0V8a.95.95 0 0 0-1.03-.969a1 1 0 0 0-.095 0zm6 1a.95.95 0 0 0-.75.969v7a.95.95 0 1 0 1.874 0V9a.95.95 0 0 0-1.03-.969a1 1 0 0 0-.095 0zm12 0a.95.95 0 0 0-.75.969v7a.95.95 0 1 0 1.875 0V9a.95.95 0 0 0-1.032-.969a1 1 0 0 0-.093 0m-21 2a.95.95 0 0 0-.75.969v3a.95.95 0 1 0 1.875 0v-3a.95.95 0 0 0-1.032-.969a1 1 0 0 0-.094 0zm12 0a.95.95 0 0 0-.75.969v3a.95.95 0 1 0 1.874 0v-3a.95.95 0 0 0-1.03-.969a1 1 0 0 0-.095 0zm12 0a.95.95 0 0 0-.75.969v3a.95.95 0 1 0 1.875 0v-3a.95.95 0 0 0-1.032-.969a1 1 0 0 0-.093 0",
            viewport = 26f,
        )
    }

    private fun strokeIcon(name: String, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        paths.forEach { data ->
            builder.addPath(
                pathData = PathParser().parsePathString(data).toNodes(),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }

    private fun filledIcon(name: String, vararg paths: String, viewport: Float = 24f): ImageVector {
        val builder = ImageVector.Builder(
            name = name,
            defaultWidth = viewport.dp,
            defaultHeight = viewport.dp,
            viewportWidth = viewport,
            viewportHeight = viewport,
        )
        paths.forEach { data ->
            builder.addPath(
                pathData = PathParser().parsePathString(data).toNodes(),
                fill = SolidColor(Color.Black),
                stroke = null,
            )
        }
        return builder.build()
    }
}

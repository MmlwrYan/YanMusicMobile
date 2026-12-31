package com.yanmusic.engine.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yanmusic.engine.ui.theme.YanTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 听歌档案：对照桌面 `MusicJournal.vue`，全部数据来自本机 JournalStore（不上传、不依赖登录）。
 * 包含窗口选择、统计卡、近似基线说明、时间轴、周汇总、时段分布、手动情绪分布、年度回顾、
 * 最近播放事件的情绪标注、复制摘要与清空档案；导出图片尚未实现。
 */
@Composable
fun JournalScreen(
    manager: PlaybackManager,
    horizontalPadding: Dp,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val context = androidx.compose.ui.platform.LocalContext.current
    val events by manager.journalEvents.collectAsState()
    var days by rememberSaveable { mutableStateOf(14) }
    var hint by remember { mutableStateOf("") }
    val nowMs = remember { System.currentTimeMillis() }
    val year = remember(nowMs) { LocalDate.now().year }
    val offsetMinutes = remember(nowMs) { TimeZone.getDefault().getOffset(nowMs) / 60_000 }
    val view = remember(events, days, nowMs, year, offsetMinutes) {
        JournalCalculator.buildView(
            events = events,
            nowMs = nowMs,
            days = days,
            weeks = 6,
            year = year,
            offsetMinutes = offsetMinutes,
        )
    }
    val taggedRatio = if (view.summary.totalPlays > 0) {
        (view.moods.taggedPlays * 100.0 / view.summary.totalPlays).roundToInt()
    } else {
        0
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
        item(key = "journalHeader") {
            LibrarySubpageHeader(
                title = "听歌档案",
                subtitle = "全部数据仅保存在本机，不上传、不依赖登录",
                onBack = onBack,
            )
        }
        item(key = "journalActions") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(7 to "最近 7 天", 14 to "最近 14 天", 30 to "最近 30 天", 90 to "最近 90 天")
                        .forEach { (value, label) ->
                            YanChip(
                                text = label,
                                selected = days == value,
                                onClick = { days = value },
                            )
                        }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    YanPillButton(
                        text = "复制摘要",
                        filled = false,
                        onClick = {
                            hint = copyJournalText(context, JournalCalculator.buildShareText(view))
                        },
                    )
                    YanPillButton(
                        text = "清空档案",
                        filled = false,
                        onClick = {
                            manager.clearJournal()
                            hint = "档案已清空"
                        },
                    )
                }
                if (hint.isNotBlank()) {
                    Text(
                        text = hint,
                        color = palette.accent,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        item(key = "journalCards") {
            JournalStatCards(
                listOf(
                    Triple("总播放", view.summary.totalPlays.toString(), "次"),
                    Triple("曲目", view.summary.distinctSongs.toString(), "首"),
                    Triple("活跃天数", view.review.activeDays.toString(), "天"),
                    Triple("情绪标注率", "$taggedRatio%", "手动标注"),
                ),
            )
        }
        if (view.summary.syntheticEvents > 0) {
            item(key = "journalBaselineNote") {
                Text(
                    text = "含 ${view.summary.syntheticEvents} 条近似基线：由升级前的播放历史合成，" +
                        "时间点取「最后一次播放」，次数按历史累计计入（图中以第二色柱标识）。",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }
        item(key = "journalTimeline") {
            JournalTimelinePanel(view.timeline, view.maxDailyPlays, days)
        }
        item(key = "journalWeekly") {
            JournalWeeklyPanel(view.weekly)
        }
        item(key = "journalTimeOfDay") {
            JournalTimeOfDayPanel(view.timeOfDay)
        }
        item(key = "journalMoods") {
            JournalMoodPanel(view.moods)
        }
        item(key = "journalYearReview") {
            JournalYearReviewPanel(view.review, year)
        }
        item(key = "journalRecentTitle") {
            YanSectionTitle(
                title = "最近播放（可标注情绪）",
                subtitle = if (events.isNotEmpty()) "最多展示最近 50 条事件，点击情绪标签可标注/取消" else null,
            )
        }
        if (events.isEmpty()) {
            item(key = "journalRecentEmpty") {
                JournalEmptyMessage("暂无记录", "播放歌曲后，这里会记录每次播放并可手动标注情绪。")
            }
        } else {
            items(
                items = events.take(50),
                key = { "journalEvent:${it.id}" },
            ) { event ->
                JournalEventRow(event = event, onMood = { mood ->
                    manager.setJournalMood(event.id, mood)
                })
            }
        }
    }
}

@Composable
private fun JournalStatCards(cards: List<Triple<String, String, String>>) {
    val palette = YanTheme.palette
    Column(
        modifier = Modifier.padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        cards.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { (label, value, caption) ->
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(palette.card.copy(alpha = 0.9f))
                            .border(1.dp, palette.border.copy(alpha = 0.7f), shape)
                            .padding(12.dp),
                    ) {
                        Text(label, color = palette.textSecondary, fontSize = 11.5.sp)
                        Text(
                            text = value,
                            color = palette.textPrimary,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            text = caption,
                            color = palette.textTertiary,
                            fontSize = 10.5.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun JournalPanel(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = YanTheme.palette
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
            text = title,
            color = palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun JournalTimelinePanel(
    timeline: List<JournalTimelinePoint>,
    maxDailyPlays: Int,
    days: Int,
) {
    val palette = YanTheme.palette
    JournalPanel(
        title = "时间轴（最近 $days 天）",
        subtitle = "柱高按当日播放次数，横轴为本地日期；含基线的日期用第二色",
    ) {
        if (timeline.isEmpty()) {
            Text("暂无数据", color = palette.textTertiary, fontSize = 12.sp)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                timeline.forEach { point ->
                    Column(
                        modifier = Modifier.width(26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = if (point.plays > 0) point.plays.toString() else "",
                            color = palette.textSecondary,
                            fontSize = 9.5.sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        Box(
                            modifier = Modifier.height(64.dp).fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            val ratio = if (maxDailyPlays > 0) {
                                point.plays.toFloat() / maxDailyPlays
                            } else {
                                0f
                            }
                            val barHeight = if (point.plays > 0) 64.dp * max(0.04f, ratio) else 2.dp
                            Box(
                                modifier = Modifier
                                    .width(14.dp)
                                    .height(barHeight)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (point.hasSynthetic) palette.secondary else palette.accent,
                                    ),
                            )
                        }
                        Text(
                            text = point.dayKey.drop(5),
                            color = palette.textTertiary,
                            fontSize = 9.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalWeeklyPanel(weekly: List<JournalWeeklyPoint>) {
    val palette = YanTheme.palette
    JournalPanel(title = "周汇总（最近 6 周）", subtitle = "7 天块按 epoch 对齐，跨时区可复现") {
        Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Text("区间", color = palette.textSecondary, fontSize = 11.sp, modifier = Modifier.weight(2.3f))
            Text(
                "播放",
                color = palette.textSecondary,
                fontSize = 11.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            Text(
                "曲目",
                color = palette.textSecondary,
                fontSize = 11.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        weekly.forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = week.label,
                    color = palette.textPrimary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(2.3f),
                )
                Text(
                    text = week.plays.toString(),
                    color = palette.textPrimary,
                    fontSize = 11.5.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = week.distinctSongs.toString(),
                    color = palette.textPrimary,
                    fontSize = 11.5.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun JournalTimeOfDayPanel(buckets: List<JournalTimeBucket>) {
    val palette = YanTheme.palette
    val maxPlays = max(1, buckets.maxOfOrNull { it.plays } ?: 0)
    JournalPanel(title = "时段分布", subtitle = "按最后播放时间所在本地小时归类") {
        buckets.forEach { bucket ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = bucket.label,
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.width(38.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.track),
                ) {
                    if (bucket.plays > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((bucket.plays.toFloat() / maxPlays).coerceIn(0.04f, 1f))
                                .fillMaxHeight()
                                .background(palette.accent),
                        )
                    }
                }
                Text(
                    text = bucket.plays.toString(),
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(42.dp),
                )
            }
        }
    }
}

@Composable
private fun JournalMoodPanel(moods: JournalMoodSummary) {
    val palette = YanTheme.palette
    JournalPanel(title = "情绪分布（手动标注）", subtitle = "不做自动推断，仅统计用户标注") {
        if (moods.moods.isEmpty()) {
            Text(
                text = "还没有标注。可在下方「最近播放」中为任意一次播放选择情绪。",
                color = palette.textTertiary,
                fontSize = 12.sp,
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                moods.moods.forEach { mood ->
                    JournalMoodChip(
                        text = "${mood.mood} · ${mood.plays}",
                        background = palette.accentSoft,
                        foreground = palette.accent,
                    )
                }
                JournalMoodChip(
                    text = "未标注 · ${moods.untaggedPlays}",
                    background = palette.track,
                    foreground = palette.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun JournalMoodChip(text: String, background: Color, foreground: Color) {
    Text(
        text = text,
        color = foreground,
        fontSize = 11.5.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun JournalYearReviewPanel(review: JournalYearReview, year: Int) {
    val palette = YanTheme.palette
    JournalPanel(
        title = "$year 年度回顾",
        subtitle = "次数降序；并列时按名称码位序升序（与桌面一致）",
    ) {
        JournalRankSection("最常听") {
            if (review.topSongs.isEmpty()) {
                JournalEmptyLine()
            }
            review.topSongs.take(10).forEachIndexed { index, song ->
                JournalRankRow(
                    index = index + 1,
                    title = song.title,
                    meta = "${song.artist} · ${song.plays} 次",
                )
            }
        }
        JournalRankSection("最常听歌手") {
            if (review.topArtists.isEmpty()) {
                JournalEmptyLine()
            }
            review.topArtists.take(10).forEachIndexed { index, artist ->
                JournalRankRow(index = index + 1, title = artist.artist, meta = "${artist.plays} 次")
            }
        }
        JournalRankSection("最常听专辑") {
            if (review.topAlbums.isEmpty()) {
                JournalEmptyLine()
            }
            review.topAlbums.take(10).forEachIndexed { index, album ->
                JournalRankRow(index = index + 1, title = album.album, meta = "${album.plays} 次")
            }
        }
        JournalRankSection("最忙的一天") {
            val busiest = review.busiestDay
            if (busiest == null) {
                JournalEmptyLine()
            } else {
                Text(
                    text = "${busiest.dayKey} · ${busiest.plays} 次",
                    color = palette.textPrimary,
                    fontSize = 12.5.sp,
                )
            }
        }
    }
}

@Composable
private fun JournalRankSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val palette = YanTheme.palette
    Column(modifier = Modifier.padding(bottom = 12.dp)) {
        Text(
            text = title,
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        content()
    }
}

@Composable
private fun JournalRankRow(index: Int, title: String, meta: String) {
    val palette = YanTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$index.",
            color = palette.textTertiary,
            fontSize = 11.5.sp,
            modifier = Modifier.width(22.dp),
        )
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = meta,
            color = palette.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun JournalEmptyLine() {
    val palette = YanTheme.palette
    Text("暂无数据", color = palette.textTertiary, fontSize = 12.sp)
}

@Composable
private fun JournalEmptyMessage(title: String, subtitle: String) {
    val palette = YanTheme.palette
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.72f))
            .border(1.dp, palette.border.copy(alpha = 0.65f), shape)
            .padding(vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.History,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(32.dp),
        )
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = subtitle,
            color = palette.textSecondary,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp),
        )
    }
}

@Composable
private fun JournalEventRow(event: JournalPlayEvent, onMood: (String) -> Unit) {
    val palette = YanTheme.palette
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title,
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(event.artist)
                        append(" · ")
                        append(formatJournalTimestamp(event.playedAtMs))
                        if (event.synthetic) {
                            append(" · 近似基线（${event.baselinePlayCount} 次）")
                        }
                    },
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            JournalCalculator.MOOD_PRESETS.forEach { mood ->
                val active = event.mood == mood
                Text(
                    text = mood,
                    color = if (active) palette.accent else palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (active) palette.accentSoft else palette.card.copy(alpha = 0.8f))
                        .border(
                            1.dp,
                            if (active) palette.accent.copy(alpha = 0.5f) else palette.border.copy(alpha = 0.7f),
                            RoundedCornerShape(999.dp),
                        )
                        .clickable { onMood(if (active) "" else mood) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

private fun copyJournalText(context: Context, text: String): String {
    return runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("YanMusic 听歌档案", text))
        "摘要已复制"
    }.getOrElse { "复制失败" }
}

private fun formatJournalTimestamp(timestampMs: Long): String =
    Instant.ofEpochMilli(timestampMs)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

package com.yanmusic.engine.app

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.yanmusic.engine.ui.theme.YanTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * MV 详情与播放页：对照桌面 `MvDetail.vue`，取链走桌面 `/mv/url` 对应的
 * `trackermv.kugou.com/v2/interface/index`，使用系统 `VideoView` 播放，不引入额外解码依赖。
 */
@Composable
fun MvPlayerScreen(
    mv: SearchMv,
    auth: AuthManager,
    horizontalPadding: Dp,
    onBack: () -> Unit,
) {
    val palette = YanTheme.palette
    val client = remember { KugouClient() }
    var attempt by remember(mv.hash) { mutableStateOf(0) }
    var failedMessage by remember(mv.hash) { mutableStateOf<String?>(null) }
    val url by produceState<String?>(initialValue = null, mv.hash, attempt) {
        failedMessage = null
        value = null
        try {
            value = withContext(Dispatchers.IO) {
                val device = auth.ensureDeviceRegistered()
                client.mvUrl(device, auth.sessionSnapshot(), mv.hash)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            failedMessage = error.message ?: "MV 地址获取失败，请稍后重试"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = horizontalPadding, end = horizontalPadding, top = 4.dp, bottom = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = palette.textPrimary)
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "MV",
                color = palette.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(8.dp))
        val videoShape = RoundedCornerShape(18.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(videoShape)
                .background(Color.Black)
                .border(1.dp, palette.border.copy(alpha = 0.7f), videoShape),
            contentAlignment = Alignment.Center,
        ) {
            val playable = url
            when {
                playable != null -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            VideoView(context).apply {
                                setVideoPath(playable)
                                val controller = MediaController(context)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setOnPreparedListener { media ->
                                    media.isLooping = false
                                    start()
                                    controller.show(0)
                                }
                            }
                        },
                        update = { view ->
                            // URL 变化（重试成功）时重新挂载视频源。
                            if (view.tag != playable) {
                                view.tag = playable
                                view.setVideoPath(playable)
                                view.start()
                            }
                        },
                    )
                }
                failedMessage != null -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = failedMessage.orEmpty(),
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        YanPillButton(text = "重试", onClick = { attempt += 1 })
                    }
                }
                else -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Text(
                            text = "正在获取 MV 地址…",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Movie,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = mv.name,
                color = palette.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = mv.artist,
            color = palette.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.card.copy(alpha = 0.9f))
                .border(1.dp, palette.border.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MvInfoLine("时长", if (mv.durationMs > 0L) formatDuration(mv.durationMs) else "-")
            MvInfoLine("发行日期", mv.publishDate.ifBlank { "-" })
            MvInfoLine("来源", "酷狗 MV（trackermv）")
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "MV 播放地址由酷狗实时下发，部分 MV 可能受版权或地区限制而无法播放；应用不会绕过限制。",
            color = palette.textTertiary,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun MvInfoLine(label: String, value: String) {
    val palette = YanTheme.palette
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = palette.textSecondary, fontSize = 12.5.sp, modifier = Modifier.width(72.dp))
        Text(value, color = palette.textPrimary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

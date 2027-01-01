package com.yanmusic.engine.app

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.yanmusic.engine.ui.theme.YanShape
import com.yanmusic.engine.ui.theme.YanTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal object CoverCache {
    private const val MAX_CACHE_BYTES = 32 * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 6 * 1024 * 1024
    private const val MAX_DECODE_EDGE_PX = 1024
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    // 以解码后的位图字节数计量，而不是条目数；避免大量高分辨率封面把进程内存撑满。
    private val memory = object : LruCache<String, ImageBitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return value.asAndroidBitmap().allocationByteCount
        }
    }

    fun peek(url: String): ImageBitmap? = synchronized(memory) { memory.get(url) }

    suspend fun load(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        peek(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13; YanMusic)")
                    .header("Accept", "image/*")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.body?.bytes() ?: return@use null
                    if (bytes.size > MAX_IMAGE_BYTES) return@use null
                    decodeCover(bytes)?.asImageBitmap()
                }
            }.getOrNull()?.also { bitmap ->
                synchronized(memory) { memory.put(url, bitmap) }
            }
        }
    }

    private fun decodeCover(bytes: ByteArray): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_DECODE_EDGE_PX) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}

private val FluidCoverColorFilter: ColorFilter = run {
    val saturation = 1.3f
    val brightness = 1.5f
    val inv = 1f - saturation
    val red = 0.213f
    val green = 0.715f
    val blue = 0.072f
    ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                brightness * (red * inv + saturation), brightness * green * inv, brightness * blue * inv, 0f, 0f,
                brightness * red * inv, brightness * (green * inv + saturation), brightness * blue * inv, 0f, 0f,
                brightness * red * inv, brightness * green * inv, brightness * (blue * inv + saturation), 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}

/**
 * 封面模糊背景的“背景律动”：对齐桌面 LyricFluidBackground 的固定速度四象限流体效果。
 * 四块封面各用 60s 旋转一周（起始相位相差 30°），容器以 150s 反向旋转，统一放大 1.2 并做
 * saturate(1.3)/brightness(1.5) 与 48dp 模糊；与实际播放进度无关。仅在用户同时开启封面
 * 模糊背景与背景律动、且封面已加载时进入组合，关闭后不会再持续重绘。
 */
@Composable
private fun FluidCoverBackdrop(image: ImageBitmap, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "lyricFluidBackground")
    val blockProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 60_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "fluidBlockRotation",
    )
    val containerProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 150_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "fluidContainerRotation",
    )
    Canvas(modifier = modifier.blur(48.dp)) {
        val width = size.width
        val height = size.height
        val maxDimension = maxOf(width, height)
        val halfWidth = image.width / 2
        val halfHeight = image.height / 2
        if (maxDimension <= 0f || halfWidth <= 0 || halfHeight <= 0) return@Canvas
        val blockSize = maxDimension * 0.707f
        val blockPixels = blockSize.roundToInt().coerceAtLeast(1)
        drawRect(Color(0xFF050608))
        withTransform({
            translate(width / 2f, height / 2f)
            rotate(containerProgress * -360f, pivot = Offset.Zero)
            scale(1.2f, 1.2f, pivot = Offset.Zero)
        }) {
            for (index in 0..3) {
                val column = index % 2
                val row = index / 2
                val centerX = if (column == 0) -blockSize * 0.35f else blockSize * 0.35f
                val centerY = if (row == 0) -blockSize * 0.35f else blockSize * 0.35f
                val blockAngle = blockProgress * 360f - index * 30f
                withTransform({
                    translate(centerX, centerY)
                    rotate(blockAngle, pivot = Offset.Zero)
                }) {
                    drawImage(
                        image = image,
                        srcOffset = IntOffset(column * halfWidth, row * halfHeight),
                        srcSize = IntSize(halfWidth, halfHeight),
                        dstOffset = IntOffset(-blockPixels / 2, -blockPixels / 2),
                        dstSize = IntSize(blockPixels, blockPixels),
                        colorFilter = FluidCoverColorFilter,
                        filterQuality = FilterQuality.Low,
                    )
                }
            }
        }
    }
}

/**
 * 跟随当前封面提取主题色，对应桌面端默认的 `accentMode = cover`。
 * 灰阶封面或下载失败时返回 null，由主题层回退到默认品牌蓝。
 */
suspend fun extractAccentFromCover(url: String): Color? {
    val bitmap = CoverCache.load(url) ?: return null
    return withContext(Dispatchers.Default) { extractAccentColor(bitmap) }
}

private fun extractAccentColor(bitmap: ImageBitmap): Color? {
    val source = bitmap.asAndroidBitmap()
    val width = source.width
    val height = source.height
    if (width <= 0 || height <= 0) return null
    val hsv = FloatArray(3)
    val buckets = Array(24) { FloatArray(3) }
    val weights = FloatArray(24)
    val samplesX = min(48, width)
    val samplesY = min(48, height)
    for (sy in 0 until samplesY) {
        val y = ((sy + 0.5f) * height / samplesY).toInt().coerceIn(0, height - 1)
        for (sx in 0 until samplesX) {
            val x = ((sx + 0.5f) * width / samplesX).toInt().coerceIn(0, width - 1)
            val pixel = source.getPixel(x, y)
            android.graphics.Color.colorToHSV(pixel, hsv)
            val saturation = hsv[1]
            val value = hsv[2]
            if (saturation < 0.18f || value < 0.20f || value > 0.97f) continue
            val bucket = (hsv[0] / 15f).toInt().coerceIn(0, 23)
            val weight = saturation * (0.55f + 0.45f * (1f - abs(value - 0.56f) / 0.56f))
            buckets[bucket][0] += android.graphics.Color.red(pixel) * weight
            buckets[bucket][1] += android.graphics.Color.green(pixel) * weight
            buckets[bucket][2] += android.graphics.Color.blue(pixel) * weight
            weights[bucket] += weight
        }
    }
    val best = weights.indices.maxByOrNull { weights[it] } ?: return null
    if (weights[best] < 0.5f) return null
    val weight = weights[best]
    val r = (buckets[best][0] / weight).toInt().coerceIn(0, 255)
    val g = (buckets[best][1] / weight).toInt().coerceIn(0, 255)
    val b = (buckets[best][2] / weight).toInt().coerceIn(0, 255)
    return Color(android.graphics.Color.rgb(r, g, b))
}

@Composable
fun CoverArt(
    url: String,
    title: String,
    modifier: Modifier = Modifier,
    shape: Shape = YanShape.cover,
    showPlaceholderIcon: Boolean = true,
) {
    val palette = YanTheme.palette
    val bitmap by produceState(
        initialValue = CoverCache.peek(url),
        key1 = url,
    ) {
        value = CoverCache.load(url)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        palette.accent.copy(alpha = 0.88f),
                        palette.secondary.copy(alpha = 0.60f),
                        palette.card,
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val reduce = LocalReduceMotion.current
        val image = bitmap
        if (image == null && showPlaceholderIcon) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.90f),
                modifier = Modifier.fillMaxSize(0.42f),
            )
        }
        // 封面加载完成后淡入（桌面端封面过渡同语义），减少动画时直接显示。
        var shown by remember(url) { mutableStateOf(false) }
        LaunchedEffect(image) {
            if (image != null) shown = true
        }
        val alpha by animateFloatAsState(
            targetValue = if (shown && image != null) 1f else 0f,
            animationSpec = tween(if (reduce) 0 else 220, easing = YanMotion.Easing),
            label = "coverAlpha",
        )
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "《${title}》封面",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { this.alpha = alpha },
            )
        }
    }
}

/**
 * 全屏播放页使用的沉浸式背景：模糊封面 + 深色遮罩 + 跟随封面主题色的呼吸光晕。
 */
@Composable
fun ImmersiveBackdrop(
    coverUrl: String,
    accent: Color,
    modifier: Modifier = Modifier,
    coverBlur: Boolean = true,
    backgroundRhythm: Boolean = false,
) {
    val reduceMotion = LocalReduceMotion.current
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = if (coverBlur) CoverCache.peek(coverUrl) else null,
        key1 = coverUrl,
        key2 = coverBlur,
    ) {
        value = if (coverBlur) CoverCache.load(coverUrl) else null
    }
    // 静态氛围光：避免在低端设备/ARM 翻译层上持续全屏重绘导致耗电与掉帧。
    val pulse = 1f
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(accent.copy(alpha = 0.42f), Color(0xFF17181D), Color(0xFF090A0D)),
            ),
        ),
    ) {
        val image = bitmap
        val rhythmEnabled = coverBlur && backgroundRhythm && image != null && !reduceMotion
        if (image != null && coverBlur) {
            if (rhythmEnabled) {
                FluidCoverBackdrop(image = image, modifier = Modifier.matchParentSize())
            } else {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            scaleX = 1.22f
                            scaleY = 1.22f
                            alpha = 0.78f
                        }
                        .blur(56.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.28f),
                            Color.Black.copy(alpha = 0.58f),
                            Color.Black.copy(alpha = 0.86f),
                        ),
                    ),
                ),
        )
        Canvas(modifier = Modifier.matchParentSize()) {
            val radius = size.minDimension * 0.85f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.26f * pulse), Color.Transparent),
                    center = Offset(size.width * 0.20f, size.height * 0.24f),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(size.width * 0.20f, size.height * 0.24f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.16f * pulse), Color.Transparent),
                    center = Offset(size.width * 0.84f, size.height * 0.74f),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(size.width * 0.84f, size.height * 0.74f),
            )
        }
    }
}

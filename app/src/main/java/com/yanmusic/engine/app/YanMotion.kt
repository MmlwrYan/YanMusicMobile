package com.yanmusic.engine.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 移动端动效 token —— 与桌面端 `src/renderer/style.css` 对齐。
 *
 * | 语义 | 桌面端 | 移动端 |
 * |---|---|---|
 * | 页面切换 | `--page-transition-duration: 0.45s` + `ease-out`，进入 `opacity 0→1`、`translateY 6px→0` | [PAGE_MS] / [PAGE_OFFSET_DP] |
 * | 主题与选中态换色 | `transition-colors duration-300` | [THEME_MS] |
 * | 按钮按压 | `active:scale-90`（0.2s） | [PRESS_MS] / [PRESS_SCALE_BUTTON] |
 * | 卡片按压 | `hover` 抬升阴影，移动端以轻按缩放替代 | [PRESS_MS] / [PRESS_SCALE_CARD] |
 * | 弹层进入 | `--shadow-dialog` 弹层 | [DIALOG_MS] |
 *
 * 所有时长在系统「减少动画」开启时归零（[LocalReduceMotion]）。
 */
internal object YanMotion {
    const val PAGE_MS = 450
    const val PAGE_OFFSET_DP = 6
    const val THEME_MS = 300
    const val PRESS_MS = 160
    const val DIALOG_MS = 220
    const val STAGGER_MS = 35
    const val STAGGER_MAX = 8

    const val PRESS_SCALE_BUTTON = 0.92f
    const val PRESS_SCALE_CARD = 0.97f

    /** 桌面 `ease-out` 近似。 */
    val Easing: Easing = CubicBezierEasing(0.0f, 0.0f, 0.58f, 1.0f)

    /** 弹层/浮起使用更柔和的强调缓动。 */
    val Emphasized: Easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
}

/** 按压反馈：按下缩放到 [pressedScale]，松开回弹；减少动画时保持 1。 */
@Composable
internal fun Modifier.yanPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = YanMotion.PRESS_SCALE_CARD,
    enabled: Boolean = true,
): Modifier {
    val reduced = LocalReduceMotion.current
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduced) pressedScale else 1f,
        animationSpec = tween(if (reduced) 0 else YanMotion.PRESS_MS, easing = YanMotion.Easing),
        label = "yanPressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 带桌面同款按压回弹的点击修饰符。
 * 保留系统 ripple 指示（`LocalIndication`），不改变原有点击语义。
 */
@Composable
internal fun Modifier.yanClickable(
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    pressedScale: Float = YanMotion.PRESS_SCALE_CARD,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = this
    .yanPressScale(interactionSource, pressedScale, enabled)
    .clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        enabled = enabled,
        onClick = onClick,
    )

/**
 * 列表/卡片错峰入场：淡入 + 上移 6dp（桌面 `page-route-enter` 同语义）。
 * [index] 用于错峰延迟，超过 [YanMotion.STAGGER_MAX] 后不再累加。
 */
@Composable
internal fun Modifier.yanEnter(index: Int = 0): Modifier {
    val reduced = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) {
            progress.snapTo(1f)
        } else if (progress.value < 1f) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = YanMotion.PAGE_MS,
                    delayMillis = index.coerceIn(0, YanMotion.STAGGER_MAX) * YanMotion.STAGGER_MS,
                    easing = YanMotion.Easing,
                ),
            )
        }
    }
    val offsetPx = with(LocalDensity.current) { YanMotion.PAGE_OFFSET_DP.dp.toPx() }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * offsetPx
    }
}

/** 仅入场一次、不依赖列表索引的简写。 */
@Composable
internal fun Modifier.yanEnterOnce(): Modifier = yanEnter(0)

/**
 * 不透明「主题色氛围卡」背景：替代带 alpha 的渐变。
 * 带阴影的卡片若背景半透明，阴影会透过卡片在边缘形成一圈更深的色带
 * （看起来像卡片里套了一个颜色不同的矩形）；桌面端卡片默认 100% 不透明，
 * 这里用与主色/次色混合的不透明色还原同样的粉色氛围。
 */
@Composable
internal fun yanTintedCardBrush(palette: com.yanmusic.engine.ui.theme.YanPalette): androidx.compose.ui.graphics.Brush =
    androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(
            androidx.compose.ui.graphics.lerp(palette.card, palette.accent, 0.10f),
            palette.card,
            androidx.compose.ui.graphics.lerp(palette.card, palette.secondary, 0.06f),
        ),
    )

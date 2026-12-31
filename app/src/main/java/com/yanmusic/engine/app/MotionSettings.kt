package com.yanmusic.engine.app

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.staticCompositionLocalOf

/** 由 Activity 顶层注入的系统“减少动画”状态；默认 false（正常动画）。 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/**
 * 系统动效偏好，对齐桌面端对 `prefers-reduced-motion: reduce` 的处理方式（桌面没有单独的
 * 设置项）。Android 读取系统“移除动画/动画时长缩放”对应的 Settings.Global：
 * animator_duration_scale 或 transition_animation_scale 为 0 时视为减少动画；半速/1x 不视为
 * 减少动画。
 */
object MotionSettings {
    fun isReduced(animatorDurationScale: Float, transitionAnimationScale: Float): Boolean {
        fun reduced(scale: Float): Boolean = scale.isFinite() && scale <= 0.01f
        return reduced(animatorDurationScale) || reduced(transitionAnimationScale)
    }

    fun systemReduceMotion(context: Context): Boolean {
        val resolver = context.applicationContext.contentResolver
        val animator = runCatching {
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        val transition = runCatching {
            Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        }.getOrDefault(1f)
        return isReduced(animator, transition)
    }
}

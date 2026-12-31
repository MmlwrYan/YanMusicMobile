package com.yanmusic.engine.app

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MotionSettingsTest {
    @Test
    fun reducedMotionOnlyWhenAnimatorOrTransitionScaleIsZero() {
        assertTrue(MotionSettings.isReduced(0f, 1f))
        assertTrue(MotionSettings.isReduced(1f, 0f))
        assertTrue(MotionSettings.isReduced(0f, 0f))
        assertFalse(MotionSettings.isReduced(1f, 1f))
        assertFalse(MotionSettings.isReduced(0.5f, 0.5f))
        assertFalse(MotionSettings.isReduced(Float.NaN, 1f))
        assertFalse(MotionSettings.isReduced(Float.POSITIVE_INFINITY, 1f))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SystemReduceMotionTest {
    @Test
    fun readsAnimatorAndTransitionScalesAndRestores() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = context.contentResolver
        val originalAnimator = Settings.Global.getFloat(
            resolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        val originalTransition = Settings.Global.getFloat(
            resolver,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            1f,
        )
        try {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
            Settings.Global.putFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
            assertTrue(MotionSettings.systemReduceMotion(context))

            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            Settings.Global.putFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 0f)
            assertTrue(MotionSettings.systemReduceMotion(context))

            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0.5f)
            Settings.Global.putFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
            assertFalse(MotionSettings.systemReduceMotion(context))
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, originalAnimator)
            Settings.Global.putFloat(
                resolver,
                Settings.Global.TRANSITION_ANIMATION_SCALE,
                originalTransition,
            )
        }
    }
}

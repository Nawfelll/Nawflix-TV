package com.nuvio.tv.core.perf

import androidx.activity.ComponentActivity
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer

private class FixedMotionScale(override val scaleFactor: Float) : MotionDurationScale

/**
 * Context for animations whose length has a meaning (the intro follows its sound, a countdown is a
 * real countdown): they keep their pace whatever [NawflixPerformance.motionScale] says.
 */
val RealTimeMotion: MotionDurationScale = FixedMotionScale(1f)

/**
 * Shortens every Compose animation of the window at once (scrolls, fades, focus zooms), or removes
 * them when the scale is 0. Must be called before setContent.
 */
@OptIn(InternalComposeUiApi::class)
fun ComponentActivity.applyMotionScale() {
    val scale = NawflixPerformance.motionScale ?: return
    val root = window.decorView
    root.compositionContext = root.createLifecycleAwareWindowRecomposer(FixedMotionScale(scale), lifecycle)
}
package com.nuvio.tv.core.perf

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * As soon as any accessibility service runs, Compose rebuilds and sorts a description of the whole
 * screen after every change. On a TV that service is usually a launcher or a button remapper that
 * never reads it, yet it took 40 % of the main thread at each key press on a 2 GB projector.
 * The description is therefore only published when something that speaks or prints braille is on.
 */
object ScreenReader {
    private var active by mutableStateOf(true)

    fun refresh(context: Context) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        active = manager.isTouchExplorationEnabled || manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE
        ).isNotEmpty()
    }

    /** For the root of the window: hides the semantics of everything below when nobody listens. */
    fun semantics(): Modifier = if (active) Modifier else Modifier.clearAndSetSemantics { }
}
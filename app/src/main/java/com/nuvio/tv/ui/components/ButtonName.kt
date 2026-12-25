package com.nuvio.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioMotion

/** A button that only has a picture: its name shows above while it has the focus. */
@Composable
fun NamedButton(name: String, button: @Composable () -> Unit) {
    if (Glass.old) {
        button()
        return
    }
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.onFocusChanged { focused = it.hasFocus }) {
        button()
        val shown by animateFloatAsState(if (focused) 1f else 0f, NuvioMotion.focusTween(), label = "button_name")
        if (shown > .01f && name.isNotBlank()) Text(
            text = name,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.TopCenter)
                // Takes no room: the buttons around do not move.
                .layout { measurable, _ ->
                    val label = measurable.measure(Constraints())
                    layout(0, 0) { label.place(-label.width / 2, -label.height - 8.dp.roundToPx()) }
                }
                .graphicsLayer {
                    alpha = shown
                    translationY = (1f - shown) * 4.dp.toPx()
                }
                .background(DarkGlass, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

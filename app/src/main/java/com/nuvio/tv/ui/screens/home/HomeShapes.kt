package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** While the home is on its way: where its title, its buttons and its posters will be, never a turning circle. */
@Composable
internal fun HomeShapes() {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.Center).offset(y = (-32).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Shape(320.dp, 84.dp, 14.dp)
            Spacer(Modifier.height(18.dp))
            Shape(200.dp, 14.dp)
            Spacer(Modifier.height(14.dp))
            Shape(480.dp, 13.dp)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Shape(130.dp, 42.dp, 12.dp)
                Shape(130.dp, 42.dp, 12.dp)
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 56.dp).offset(y = 34.dp)) {
            Shape(190.dp, 18.dp)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(6) { Shape(186.dp, 105.dp, 12.dp) }
            }
        }
    }
}

@Composable
private fun Shape(width: Dp, height: Dp, corner: Dp = 7.dp) =
    Box(Modifier.size(width, height).background(Color.White.copy(alpha = .07f), RoundedCornerShape(corner)))

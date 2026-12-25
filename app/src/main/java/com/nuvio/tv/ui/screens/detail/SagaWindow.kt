package com.nuvio.tv.ui.screens.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.playlist.Saga
import com.nuvio.tv.core.playlist.SagaFilm
import com.nuvio.tv.core.playlist.SagaOrder
import com.nuvio.tv.ui.components.DarkGlass
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme

/** Opens the page of another film, from its IMDb number. */
internal val LocalOpenFilm = staticCompositionLocalOf<(String) -> Unit> { {} }

private val Capsule = RoundedCornerShape(50)
private val PosterShape = RoundedCornerShape(12.dp)
private val Ink = Color(0xFF17161B)

/** The picture of the film on top, the order to choose, the films, and one button. Same as Nawflix Desktop. */
@Composable
internal fun SagaWindow(
    saga: Saga,
    here: String?,
    seen: Set<String>,
    chosen: Int,
    onChoose: (Int) -> Unit,
    onAdd: (SagaOrder) -> Unit,
    onClose: () -> Unit,
    onOpen: (SagaFilm) -> Unit
) {
    val order = saga.orders[chosen.coerceIn(0, saga.orders.lastIndex)]
    NuvioDialog(
        onDismiss = onClose,
        title = "",
        width = 860.dp,
        usePlatformDefaultWidth = false,
        containerBrush = SolidColor(DarkGlass),
        containerBorderColor = Color.White.copy(alpha = .14f),
        containerCornerRadius = 24.dp,
        contentPadding = 0.dp,
        contentSpacing = 12.dp
    ) {
        Box(Modifier.fillMaxWidth().height(124.dp)) {
            AsyncImage(
                "https://images.metahub.space/background/medium/${here ?: order.films.first().id}/img",
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(0f, -.35f)
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(DarkGlass.copy(alpha = .15f), DarkGlass.copy(alpha = .55f), DarkGlass))
                )
            )
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 28.dp)) {
                Text(saga.name, color = Color.White, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val years = order.films.map { it.year }.filter { it.isNotBlank() }
                val watched = order.films.count { it.id in seen }
                Text(
                    listOfNotNull(
                        "${order.films.size} films",
                        years.minOrNull()?.let { first -> if (first == years.max()) first else "$first à ${years.max()}" },
                        watched.takeIf { it > 0 }?.let { if (it == 1) "1 déjà vu" else "$it déjà vus" }
                    ).joinToString("  ·  "),
                    color = Color.White.copy(alpha = .72f),
                    fontSize = 14.sp
                )
            }
        }
        if (saga.orders.size > 1) {
            Row(Modifier.padding(horizontal = 28.dp).background(Color.White.copy(alpha = .07f), Capsule).padding(4.dp).focusGroup()) {
                saga.orders.forEachIndexed { index, each -> Pill(each.label, lit = index == chosen) { onChoose(index) } }
            }
        }
        Posters(order, here, seen, onOpen)
        Box(Modifier.padding(start = 28.dp, end = 28.dp, bottom = 18.dp)) {
            Pill("＋  Ajouter à ma bibliothèque", lit = false, ground = .14f) { onAdd(order) }
        }
    }
}

/** White when chosen, outlined in the accent colour when it has the focus. */
@Composable
private fun Pill(label: String, lit: Boolean, ground: Float = 0f, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val accent = NuvioTheme.colors.Secondary
    val back = if (lit) Color.White else if (focused) accent.copy(alpha = .35f) else Color.White.copy(alpha = ground)
    Text(
        label,
        color = if (lit) Ink else Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(Capsule)
            .background(back)
            .border(2.dp, if (focused) accent else Color.Transparent, Capsule)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

/** The films in order, numbered; it opens on the film whose page is behind. */
@Composable
private fun Posters(order: SagaOrder, here: String?, seen: Set<String>, onOpen: (SagaFilm) -> Unit) {
    val row = rememberLazyListState()
    val place = order.films.indexOfFirst { it.id == here }.coerceAtLeast(0)
    val start = remember { FocusRequester() }
    LaunchedEffect(order) { row.scrollToItem((place - 1).coerceAtLeast(0)) }
    LaunchedEffect(Unit) {
        row.scrollToItem((place - 1).coerceAtLeast(0))
        runCatching { start.requestFocus() }
    }
    val accent = NuvioTheme.colors.Secondary
    LazyRow(
        state = row,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 5.dp)
    ) {
        itemsIndexed(order.films, key = { _, film -> film.id }) { index, film ->
            var focused by remember { mutableStateOf(false) }
            val zoom by animateFloatAsState(if (focused) 1.04f else 1f, NuvioMotion.focusTween(), label = "saga-poster")
            Column(Modifier.width(114.dp)) {
                Box(
                    Modifier
                        .then(if (index == place) Modifier.focusRequester(start) else Modifier)
                        .onFocusChanged { focused = it.isFocused }
                        .graphicsLayer { scaleX = zoom; scaleY = zoom }
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(PosterShape)
                        .background(Color.White.copy(alpha = .06f))
                        .border(
                            if (focused) 3.dp else 2.dp,
                            if (focused) Color.White else if (film.id == here) accent else Color.Transparent,
                            PosterShape
                        )
                        .clickable(interactionSource = null, indication = null) { onOpen(film) }
                ) {
                    AsyncImage(film.poster, film.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Mark { Text("${index + 1}", color = Color.White, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold) }
                        if (film.id in seen) Mark { Icon(Icons.Default.Check, "Déjà vu", tint = Color.White, modifier = Modifier.size(13.dp)) }
                    }
                }
                Text(
                    film.name,
                    color = Color.White.copy(alpha = if (focused) 1f else .8f),
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp)
                )
                Text(film.year, color = Color.White.copy(alpha = .5f), fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun Mark(content: @Composable () -> Unit) = Box(
    Modifier.height(21.dp).widthIn(min = 21.dp).background(Color.Black.copy(alpha = .68f), Capsule).padding(horizontal = 6.dp),
    contentAlignment = Alignment.Center
) { content() }

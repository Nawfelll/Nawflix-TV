package com.nuvio.tv.ui.screens.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.style.TextAlign
import coil3.SingletonImageLoader
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Size as CoilSize
import com.nuvio.tv.core.perf.NawflixPerformance
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.components.CinemaScrimTransformation
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PageColor = Color(0xFF08090C)
private val SideMargin = 56.dp
private val TopBarHeight = 66.dp
// Height left under the billboard so that the first shelf peeks out.
private val PeekHeight = 130.dp
private val TileWidth = 158.dp
private val TileHeight = 92.dp
private val TileShape = RoundedCornerShape(10.dp)
private val PrimaryButtonShape = RoundedCornerShape(12.dp)

/**
 * Home: a full screen billboard for the weekly selection, titled shelves floating directly on the
 * page (no panels), the hero fading out and the page dimming as soon as focus goes down into the shelves.
 * Everything animated here is read in the draw phase, so scrolling never recomposes the hero.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun CinemaHomeContent(
    state: HomeUiState,
    onDetail: (String, String, String) -> Unit,
    onResume: (ContinueWatchingItem) -> Unit,
    onImport: () -> Unit,
    onLibrary: (MetaPreview) -> Unit
) {
    val potato = NawflixPerformance.potato
    // "Salle noire": one film of the weekly selection at a time, full screen. Left/right past the buttons changes it.
    val count = weeklyMovieSelection.size
    var featured by rememberSaveable { mutableIntStateOf(0) }
    val hero = weeklyMovieSelection[featured.coerceIn(0, count - 1)]
    val catalogRows = remember(state.catalogRows) { state.catalogRows.filter { it.items.isNotEmpty() } }
    val rowLimit = if (potato) 12 else 24
    val resumeItems = state.continueWatchingItems.take(rowLimit)
    // The first shelf peeks below the billboard: "Reprendre la lecture" when there is something to resume.
    val resumeFirst = resumeItems.isNotEmpty()
    val firstRowState = rememberLazyListState()
    val firstShelfSize = if (resumeFirst) resumeItems.size else count
    val firstRequesters = remember(firstShelfSize) { List(firstShelfSize) { FocusRequester() } }
    var firstFocused by remember { mutableIntStateOf(0) }
    val heroEntry = remember { FocusRequester() }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val scrollToTop: () -> Unit = {
        scope.launch { listState.scrollToItem(0) }
    }
    val focusHero: () -> Unit = {
        scope.launch {
            listState.scrollToItem(0)
            heroEntry.requestFocus()
        }
    }
    val focusFirstShelf: () -> Unit = {
        scope.launch {
            val index = firstFocused.coerceIn(0, firstRequesters.lastIndex)
            // Bring the shelf to the top: a clean second screen instead of a half-scrolled billboard.
            listState.scrollToItem(1)
            firstRowState.scrollToItem(index)
            // Let LazyRow attach the target tile before requesting focus.
            withFrameNanos { }
            firstRequesters[index].requestFocus()
        }
    }
    val scrolledPastHero by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24 }
    }

    val appendContinueShelf: LazyListScope.() -> Unit = {
        if (resumeItems.isNotEmpty()) {
            shelf(CONTINUE_KEY, "Reprendre la lecture", firstRowState) {
                itemsIndexed(resumeItems) { index, item ->
                    val entry = firstRequesters.getOrNull(index)
                        ?.let { firstShelfModifier(it, focusHero) } ?: Modifier
                    val tile = Modifier.stopAtEnds(index, resumeItems.lastIndex).then(entry)
                    when (item) {
                        is ContinueWatchingItem.InProgress -> CinemaTile(
                            title = item.progress.name,
                            url = item.episodeThumbnail ?: item.progress.backdrop ?: item.progress.poster,
                            progress = item.progress.progressPercentage,
                            onClick = { onResume(item) },
                            onFocus = { firstFocused = index },
                            potato = potato,
                            modifier = tile
                        )
                        is ContinueWatchingItem.NextUp -> CinemaTile(
                            title = item.info.name,
                            url = item.info.thumbnail ?: item.info.backdrop ?: item.info.poster,
                            progress = null,
                            onClick = { onResume(item) },
                            onFocus = { firstFocused = index },
                            subtitle = "Saison ${item.info.season} · Ép. ${item.info.episode}",
                            potato = potato,
                            modifier = tile
                        )
                    }
                }
            }
        }
    }

    // Down from the top bar must land on "Regarder", not on the shelf peeking below it.
    val entry = Modifier.focusProperties { enter = { if (scrolledPastHero) FocusRequester.Default else heroEntry } }
    BoxWithConstraints(Modifier.fillMaxSize().then(entry).focusGroup()) {
        val shelvesTop = maxHeight - PeekHeight

        val context = LocalContext.current
        // The contrast gradients are baked into the bitmap (see CinemaScrimTransformation), so the GPU draws
        // one opaque image. Potato: 720p and RGB565 to keep the heap and the fill rate low.
        fun backdrop(url: String?) = ImageRequest.Builder(context)
            .data(url)
            .size(if (potato) CoilSize(1280, 720) else CoilSize(1920, 1080))
            .transformations(CinemaScrimTransformation(if (potato) 1280 else 1920, rgb565 = potato))
            .build()

        val url = hero.background
        val model = remember(url, potato) { backdrop(url) }
        // Keep the previous artwork on screen while the next one loads, instead of flashing black.
        var shown by remember { mutableStateOf<Painter?>(null) }
        // Decode the neighbours ahead so that changing film feels instant.
        LaunchedEffect(featured, potato) {
            delay(400)
            listOf(featured + 1, featured + count - 1).forEach {
                SingletonImageLoader.get(context).enqueue(backdrop(weeklyMovieSelection[it % count].background))
            }
        }
        // Dim the artwork while browsing the shelves so titles stay readable. Read in the draw phase.
        // Potato snaps, so it needs no animation state and no recomposition at all.
        val backdropAlpha = if (potato) null else animateFloatAsState(
            targetValue = if (scrolledPastHero) .45f else 1f,
            animationSpec = tween(250),
            label = "backdrop-dim"
        )
        AsyncImage(
            model = model,
            contentDescription = null,
            placeholder = shown,
            onSuccess = { shown = it.painter },
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = backdropAlpha?.value ?: if (scrolledPastHero) .45f else 1f
                // A single bitmap: apply the alpha to the draw call instead of a full screen offscreen buffer.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        )

        Hero(
            hero = hero,
            position = featured,
            count = count,
            previousName = weeklyMovieSelection[(featured + count - 1) % count].name,
            nextName = weeklyMovieSelection[(featured + 1) % count].name,
            onPrevious = { featured = (featured + count - 1) % count },
            onNext = { featured = (featured + 1) % count },
            onDetail = onDetail,
            onLibrary = onLibrary,
            heroEntry = heroEntry,
            onFocus = scrollToTop,
            onDown = focusFirstShelf,
            // Hidden buttons must not catch the D-pad from the shelves (e.g. Right past the last tile).
            isReachable = { !scrolledPastHero },
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .height(shelvesTop)
                .padding(top = TopBarHeight)
                // Read in the layer block: scrolling must not recompose the whole home.
                .graphicsLayer { alpha = if (scrolledPastHero) 0f else 1f }
        )

        // The shelves' viewport starts under the top bar, so scrolled posters are clipped instead of
        // passing behind the logo and the tabs.
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(top = TopBarHeight),
            contentPadding = PaddingValues(bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            item(key = "hero-spacer") { Spacer(Modifier.height(shelvesTop - TopBarHeight)) }

            appendContinueShelf()
            shelf(
                WEEKLY_KEY,
                "Sélection de la semaine",
                if (resumeFirst) null else firstRowState
            ) {
                itemsIndexed(weeklyMovieSelection, key = { _, item -> item.id }) { index, item ->
                    CinemaTile(
                        title = item.name,
                        url = item.landscapePoster,
                        progress = null,
                        onClick = { onDetail(item.id, item.apiType, item.sourceAddonBaseUrl.orEmpty()) },
                        onFocus = { if (!resumeFirst) firstFocused = index },
                        potato = potato,
                        modifier = Modifier.stopAtEnds(index, count - 1).then(
                            firstRequesters.getOrNull(index)?.takeIf { !resumeFirst }
                                ?.let { firstShelfModifier(it, focusHero) } ?: Modifier
                        )
                    )
                }
            }
            catalogRows.forEach { row ->
                val shelfKey = "${row.addonId}/${row.catalogId}/${row.apiType}"
                shelf(shelfKey, shelfTitle(row.catalogName, row.apiType)) {
                    itemsIndexed(row.items.take(rowLimit), key = { _, it -> it.id }) { index, item ->
                        CinemaTile(
                            title = item.name,
                            url = item.landscapePoster ?: item.background ?: item.poster,
                            progress = null,
                            onClick = { onDetail(item.id, item.apiType, row.addonBaseUrl) },
                            onFocus = {},
                            potato = potato,
                            modifier = Modifier.stopAtEnds(index, minOf(row.items.size, rowLimit) - 1)
                        )
                    }
                }
            }
            if (!state.isLoading && catalogRows.isEmpty()) {
                item(key = "empty-import") {
                    Column(Modifier.padding(horizontal = SideMargin)) {
                        Text("Votre prochaine séance", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Importez vos extensions pour composer votre cinéma.",
                            color = Color.White.copy(alpha = .7f),
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        PrimaryAction("Importer mes extensions", onClick = onImport)
                    }
                }
            }
            shelf(REGE_KEY, "Rege Ciné Club · Regelegorila") {
                itemsIndexed(regeCineClubSelection, key = { _, item -> item.id }) { index, item ->
                    CinemaTile(
                        title = item.name,
                        url = item.landscapePoster ?: item.poster,
                        progress = null,
                        onClick = { onDetail(item.id, item.apiType, item.sourceAddonBaseUrl.orEmpty()) },
                        potato = potato,
                        modifier = Modifier.stopAtEnds(index, regeCineClubSelection.lastIndex)
                    )
                }
            }
        }
    }
}

private const val CONTINUE_KEY = "continue-watching"
private const val WEEKLY_KEY = "weekly-movies"
private const val REGE_KEY = "rege-cine-club-films"

/** Route Up explicitly so a horizontally scrolled shelf always returns to a visible hero button. */
private fun firstShelfModifier(entry: FocusRequester, onUp: () -> Unit): Modifier {
    val up = Modifier.onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
            onUp()
            true
        } else false
    }
    return up.focusRequester(entry)
}

/** Left on the first tile and Right on the last one stay put instead of jumping to the top bar. */
private fun Modifier.stopAtEnds(index: Int, last: Int): Modifier = onPreviewKeyEvent {
    it.type == KeyEventType.KeyDown &&
        ((index == 0 && it.key == Key.DirectionLeft) || (index == last && it.key == Key.DirectionRight))
}

/** "Popular" alone is ambiguous when movies and series both have one: add the content type. */
private fun shelfTitle(name: String, apiType: String): String = when (apiType) {
    "movie" -> "$name · Films"
    "series" -> "$name · Séries"
    else -> name
}

private fun LazyListScope.shelf(key: String, title: String, rowState: LazyListState? = null, content: LazyListScope.() -> Unit) {
    item(key = key) {
        Column {
            Text(
                title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = SideMargin, end = SideMargin, bottom = 9.dp)
            )
            // Focus ring and scale need room: the row is padded instead of clipped.
            LazyRow(
                state = rowState ?: rememberLazyListState(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(horizontal = SideMargin, vertical = 4.dp),
                content = content
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Hero(
    hero: MetaPreview,
    position: Int,
    count: Int,
    previousName: String,
    nextName: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onDetail: (String, String, String) -> Unit,
    onLibrary: (MetaPreview) -> Unit,
    heroEntry: FocusRequester,
    onFocus: () -> Unit,
    onDown: () -> Unit,
    isReachable: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val accent = NuvioTheme.colors.Secondary
    // Down goes to the shelves; the outer button also changes film when the D-pad goes past it.
    fun keys(side: Key, change: () -> Unit) = Modifier
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (it.key) {
                Key.DirectionDown -> { onDown(); true }
                side -> { change(); true }
                else -> false
            }
        }
        .onFocusChanged { if (it.isFocused) onFocus() }
        .focusProperties { canFocus = isReachable() }

    Box(modifier) {
        Column(
            Modifier.align(Alignment.Center).widthIn(max = 580.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                hero.name,
                color = Color.White,
                fontWeight = FontWeight.Light,
                fontSize = 46.sp,
                lineHeight = 52.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val metadata = listOfNotNull(
                hero.releaseInfo,
                hero.runtime,
                hero.genres.take(2).joinToString(", ")
            ).filter(String::isNotBlank)
            if (metadata.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(metadata.joinToString("  •  "), color = Color.White.copy(alpha = .74f), fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                hero.description.orEmpty(),
                color = Color.White.copy(alpha = .88f),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryAction("▶  Regarder", keys(Key.DirectionLeft, onPrevious).focusRequester(heroEntry)) {
                    onDetail(hero.id, hero.apiType, hero.sourceAddonBaseUrl.orEmpty())
                }
                SecondaryAction("＋  Ma liste", keys(Key.DirectionRight, onNext)) { onLibrary(hero) }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(count) {
                    Box(
                        Modifier.size(width = if (it == position) 32.dp else 12.dp, height = 4.dp)
                            .background(if (it == position) accent else Color.White.copy(alpha = .35f), RoundedCornerShape(2.dp))
                    )
                }
            }
        }
        NeighbourHint("‹", previousName, Alignment.Start, Modifier.align(Alignment.CenterStart).padding(start = SideMargin))
        NeighbourHint("›", nextName, Alignment.End, Modifier.align(Alignment.CenterEnd).padding(end = SideMargin))
    }
}

/** Names the film the arrow leads to, so it is obvious that there are others. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NeighbourHint(arrow: String, name: String, side: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier.width(130.dp), horizontalAlignment = side) {
        Text(arrow, color = Color.White, fontSize = 34.sp, lineHeight = 36.sp)
        Text(
            name,
            color = Color.White.copy(alpha = .65f),
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (side == Alignment.End) TextAlign.End else TextAlign.Start
        )
    }
}
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PrimaryAction(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accentRing = NuvioTheme.colors.Secondary.copy(alpha = .4f)
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.colors(
            containerColor = Color.White,
            contentColor = Color(0xFF111216),
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111216)
        ),
        border = ButtonDefaults.border(focusedBorder = Border(BorderStroke(3.dp, accentRing))),
        shape = ButtonDefaults.shape(shape = PrimaryButtonShape),
        scale = ButtonDefaults.scale(focusedScale = 1f)
    ) { Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SecondaryAction(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accentRing = NuvioTheme.colors.Secondary.copy(alpha = .4f)
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.colors(
            containerColor = Color.White.copy(alpha = .16f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111216)
        ),
        border = ButtonDefaults.border(focusedBorder = Border(BorderStroke(3.dp, accentRing))),
        shape = ButtonDefaults.shape(shape = PrimaryButtonShape),
        scale = ButtonDefaults.scale(focusedScale = 1f)
    ) { Text(label, fontSize = 15.sp) }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CinemaTile(
    title: String,
    url: String?,
    progress: Float?,
    onClick: () -> Unit,
    onFocus: () -> Unit = {},
    subtitle: String? = null,
    potato: Boolean = false,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val accent = NuvioTheme.colors.Secondary
    Column(Modifier.width(TileWidth)) {
        Card(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().height(TileHeight).onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocus()
            },
            shape = CardDefaults.shape(TileShape),
            border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.dp, accent), shape = TileShape)),
            scale = CardDefaults.scale(focusedScale = if (potato) 1f else 1.05f)
        ) {
            Box(Modifier.fillMaxSize().clip(TileShape)) {
                AsyncImage(url, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (progress != null) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .75f))))
                    )
                    Box(
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 9.dp, vertical = 8.dp)
                            .fillMaxWidth().height(3.dp)
                            .background(Color.White.copy(alpha = .35f), RoundedCornerShape(3.dp))
                    ) {
                        Box(
                            Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight()
                                .background(accent, RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
        }
        Text(
            title,
            color = if (isFocused) Color.White else Color.White.copy(alpha = .62f),
            fontSize = 12.5.sp,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp, top = 7.dp)
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                color = Color.White.copy(alpha = .5f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp)
            )
        }
    }
}


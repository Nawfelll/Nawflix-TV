package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.unit.TextUnit
import coil3.toBitmap
import com.nuvio.tv.ui.components.FilmOpening
import com.nuvio.tv.ui.components.FilmTint
import com.nuvio.tv.ui.components.posterPlace
import com.nuvio.tv.ui.components.rememberPosterPlace
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.InterFamily
import com.nuvio.tv.ui.theme.DMSansFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import com.nuvio.tv.ui.components.liquidGlass
import com.nuvio.tv.ui.components.glassSource
import com.nuvio.tv.ui.components.LocalGlassBackdrop
import com.nuvio.tv.ui.components.Glass
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.style.TextAlign
import coil3.SingletonImageLoader
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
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
import com.nuvio.tv.ui.components.ContinueWatchingOptionsDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PageColor = Color(0xFF08090C)
private val SideMargin = 56.dp
private val TopBarHeight = 66.dp
// Height left under the billboard so that the first shelf peeks out.
private val PeekHeight = 130.dp
private val TileWidth get() = if (Glass.old) 158.dp else 186.dp
private val TileHeight get() = if (Glass.old) 92.dp else 105.dp
private val TileRadius get() = if (Glass.old) 10.dp else 12.dp
private val TileShape get() = RoundedCornerShape(TileRadius)
private val TileColor = Color(0xFF16171C)

// Neighbours are composed while the app is idle, and kept, so that a key press only has to draw them.
@OptIn(ExperimentalFoundationApi::class)
private val ShelvesAhead = LazyLayoutCacheWindow(ahead = 420.dp, behind = 420.dp)
@OptIn(ExperimentalFoundationApi::class)
private val TilesAhead = LazyLayoutCacheWindow(ahead = 350.dp, behind = 350.dp)
private val PrimaryButtonShape = RoundedCornerShape(12.dp)

/**
 * Home: a full screen billboard for the weekly selection, titled shelves floating directly on the
 * page (no panels), the hero fading out and the page dimming as soon as focus goes down into the shelves.
 * Everything animated here is read in the draw phase, so scrolling never recomposes the hero.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun CinemaHomeContent(
    state: HomeUiState,
    onDetail: (String, String, String) -> Unit,
    onResume: (ContinueWatchingItem) -> Unit,
    onImport: () -> Unit,
    onOptions: (MetaPreview, String) -> Unit,
    onResumeFromStart: (ContinueWatchingItem) -> Unit,
    onResumeRemove: (ContinueWatchingItem) -> Unit,
    onLibrary: (MetaPreview) -> Unit
) {
    val potato = NawflixPerformance.potato
    // "Salle noire": one film of the weekly selection at a time, full screen. Left/right past the buttons changes it.
    // Once something was watched, only recommendations: billboard and shelves.
    val recommendations: RecommendationsViewModel = hiltViewModel()
    val recommended by recommendations.home.collectAsState()
    val selection = recommended?.hero?.takeIf { it.isNotEmpty() } ?: weeklyMovieSelection
    val count = selection.size
    val logos by recommendations.logos.collectAsState()
    LaunchedEffect(selection) { recommendations.loadLogos(selection) }
    var featured by rememberSaveable { mutableIntStateOf(0) }
    val hero = selection[featured.coerceIn(0, count - 1)]
    val catalogRows = remember(state.catalogRows, recommended, state.continueWatchingItems.isEmpty(), Glass.old) {
        val rows = recommended?.rows ?: state.catalogRows.filter { it.items.isNotEmpty() }
        // A short page: the rows that are always there count too.
        val others = (if (state.continueWatchingItems.isEmpty()) 0 else 1) + (if (recommended == null) 2 else 0)
        if (Glass.old) rows else rows.take(HOME_ROWS - others)
    }
    val extreme = NawflixPerformance.extreme
    val rowLimit = if (extreme) 8 else if (potato) 12 else 24
    val resumeItems = state.continueWatchingItems.take(rowLimit)
    // The first shelf peeks below the billboard: "Reprendre la lecture" when there is something to resume.
    val resumeFirst = resumeItems.isNotEmpty()
    val firstRowState = rememberLazyListState(cacheWindow = TilesAhead)
    val firstShelfSize = if (resumeFirst) resumeItems.size
        else recommended?.rows?.firstOrNull()?.items?.size?.coerceAtMost(rowLimit) ?: count
    val firstRequesters = remember(firstShelfSize) { List(firstShelfSize) { FocusRequester() } }
    var firstFocused by remember { mutableIntStateOf(0) }
    val heroEntry = remember { FocusRequester() }

    val listState = rememberLazyListState(cacheWindow = ShelvesAhead)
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
    // What was pressed before leaving the page gets the focus back.
    var leftFrom by rememberSaveable { mutableStateOf<String?>(null) }
    val returnTo = remember { leftFrom.takeIf { !Glass.old } }
    val returnFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        val key = returnTo ?: return@LaunchedEffect
        leftFrom = null
        if (key == HERO_KEY) {
            focusHero()
        } else if (key.startsWith(CONTINUE_KEY)) {
            // The film just watched may have moved in the row, or left it.
            firstFocused = resumeItems.indexOfFirst { key == CONTINUE_KEY + it.contentId() }.coerceAtLeast(0)
            if (resumeFirst) focusFirstShelf() else focusHero()
        } else {
            for (attempt in 1..30) {
                withFrameNanos { }
                if (runCatching { returnFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    }
    fun back(key: String): Modifier = if (key == returnTo) Modifier.focusRequester(returnFocus) else Modifier
    // Holding OK (or Menu) on a tile opens its options.
    var resumeOptions by remember { mutableStateOf<ContinueWatchingItem?>(null) }
    val scrolledPastHero by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24 }
    }

    val appendContinueShelf: LazyListScope.() -> Unit = {
        if (resumeItems.isNotEmpty()) {
            shelf(CONTINUE_KEY, "Reprendre la lecture", firstRowState) {
                itemsIndexed(resumeItems) { index, item ->
                    val entry = firstRequesters.getOrNull(index)
                        ?.let { firstShelfModifier(it, focusHero) } ?: Modifier
                    val tile = Modifier.stopAtEnds(index, resumeItems.lastIndex).onHold { resumeOptions = item }.then(entry)
                    when (item) {
                        is ContinueWatchingItem.InProgress -> CinemaTile(
                            title = item.progress.name,
                            url = item.episodeThumbnail ?: item.progress.backdrop ?: item.progress.poster,
                            progress = item.progress.progressPercentage,
                            onClick = { leftFrom = CONTINUE_KEY + item.contentId(); onResume(item) },
                            onFocus = { firstFocused = index },
                            potato = potato,
                            modifier = tile
                        )
                        is ContinueWatchingItem.NextUp -> CinemaTile(
                            title = item.info.name,
                            url = item.info.thumbnail ?: item.info.backdrop ?: item.info.poster,
                            progress = null,
                            onClick = { leftFrom = CONTINUE_KEY + item.contentId(); onResume(item) },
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
    val style = LocalTextStyle.current
    ProvideTextStyle(if (Glass.old) style else style.copy(fontFamily = style.fontFamily ?: DMSansFamily, letterSpacing = 0.sp)) {
    BoxWithConstraints(Modifier.fillMaxSize().then(entry).focusGroup()) {
        val shelvesTop = maxHeight - PeekHeight

        val context = LocalContext.current
        // The contrast gradients are baked into the bitmap (see CinemaScrimTransformation), so the GPU draws
        // one opaque image. Potato: 720p and RGB565 to keep the heap and the fill rate low.
        val backdropWidth = if (extreme) 960 else if (potato) 1280 else 1920
        fun backdrop(url: String?) = ImageRequest.Builder(context)
            .data(url)
            .size(CoilSize(backdropWidth, backdropWidth * 9 / 16))
            .transformations(CinemaScrimTransformation(backdropWidth, rgb565 = potato))
            .build()

        val url = hero.background
        val model = remember(url, potato) { backdrop(url) }
        // Keep the previous artwork on screen while the next one loads, instead of flashing black.
        var shown by remember { mutableStateOf<Painter?>(null) }
        // Decode the neighbours ahead so that changing film feels instant.
        LaunchedEffect(featured, potato, selection) {
            delay(400)
            listOf(featured + 1, featured + count - 1).forEach {
                SingletonImageLoader.get(context).enqueue(backdrop(selection[it % count].background))
            }
        }
        // Dim the artwork while browsing the shelves so titles stay readable. Read in the draw phase.
        // Potato snaps, so it needs no animation state and no recomposition at all.
        val backdropAlpha = if (potato) null else animateFloatAsState(
            targetValue = if (scrolledPastHero) .45f else 1f,
            animationSpec = NuvioMotion.mediumTween(),
            label = "backdrop-dim"
        )
        // The page takes a little of the colour of the film.
        val tint = remember { FilmTint(PageColor) }
        val tinted = Glass.on
        var picture by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
        LaunchedEffect(picture) { picture?.let { tint.follow(it) } }
        if (tinted) Spacer(Modifier.fillMaxSize().drawBehind {
            // Potato: only once the picture is gone, so the screen is never filled twice.
            if (!potato || scrolledPastHero) drawRect(tint.color)
        })
        AsyncImage(
            model = model,
            contentDescription = null,
            placeholder = shown,
            onSuccess = {
                shown = it.painter
                if (tinted) picture = runCatching { it.result.image.toBitmap() }.getOrNull()
            },
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().glassSource(LocalGlassBackdrop.current).graphicsLayer {
                // Potato: no artwork behind the shelves, it cost a full-screen blended layer per scrolled frame.
                alpha = backdropAlpha?.value ?: if (scrolledPastHero) 0f else 1f
                // A single bitmap: apply the alpha to the draw call instead of a full screen offscreen buffer.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        )
        if (tinted && !potato) Spacer(
            Modifier.fillMaxSize().drawBehind {
                val from = size.height * .55f
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, tint.color.copy(alpha = .75f)), startY = from, endY = size.height),
                    Offset(0f, from),
                    Size(size.width, size.height - from)
                )
            }
        )

        Hero(
            hero = hero,
            logos = logos[hero.id],
            position = featured,
            count = count,
            previousName = selection[(featured + count - 1) % count].name,
            nextName = selection[(featured + 1) % count].name,
            onPrevious = { featured = (featured + count - 1) % count },
            onNext = { featured = (featured + 1) % count },
            onDetail = { id, type, base -> leftFrom = HERO_KEY; onDetail(id, type, base) },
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
            verticalArrangement = Arrangement.spacedBy(if (Glass.old) 22.dp else 30.dp)
        ) {
            item(key = "hero-spacer") { Spacer(Modifier.height(shelvesTop - TopBarHeight)) }

            appendContinueShelf()
            if (recommended == null) shelf(
                WEEKLY_KEY,
                "Sélection de la semaine",
                if (resumeFirst) null else firstRowState
            ) {
                itemsIndexed(weeklyMovieSelection, key = { _, item -> item.id }) { index, item ->
                    CinemaTile(
                        title = item.name,
                        url = item.landscapePoster,
                        progress = null,
                        onClick = { leftFrom = WEEKLY_KEY + item.id; onDetail(item.id, item.apiType, item.sourceAddonBaseUrl.orEmpty()) },
                        onFocus = { if (!resumeFirst) firstFocused = index },
                        potato = potato,
                        film = item,
                        modifier = back(WEEKLY_KEY + item.id).stopAtEnds(index, count - 1)
                            .onHold { onOptions(item, item.sourceAddonBaseUrl.orEmpty()) }.then(
                            firstRequesters.getOrNull(index)?.takeIf { !resumeFirst }
                                ?.let { firstShelfModifier(it, focusHero) } ?: Modifier
                        )
                    )
                }
            }
            catalogRows.forEachIndexed { rowIndex, row ->
                val shelfKey = "${row.addonId}/${row.catalogId}/${row.apiType}"
                // With recommendations and nothing to resume, their first row is the one under the billboard.
                val leads = rowIndex == 0 && recommended != null && !resumeFirst
                shelf(shelfKey, shelfTitle(row.catalogName, row.apiType), firstRowState.takeIf { leads }) {
                    itemsIndexed(row.items.take(rowLimit), key = { _, it -> it.id }) { index, item ->
                        CinemaTile(
                            title = item.name,
                            url = item.landscapePoster ?: item.background ?: item.poster,
                            progress = null,
                            onClick = { leftFrom = shelfKey + item.id; onDetail(item.id, item.apiType, row.addonBaseUrl) },
                            onFocus = { if (leads) firstFocused = index },
                            potato = potato,
                            film = item,
                            modifier = back(shelfKey + item.id).stopAtEnds(index, minOf(row.items.size, rowLimit) - 1)
                                .onHold { onOptions(item, row.addonBaseUrl) }
                                .then(
                                    firstRequesters.getOrNull(index)?.takeIf { leads }
                                        ?.let { firstShelfModifier(it, focusHero) } ?: Modifier
                                )
                        )
                    }
                }
            }
            if (recommended == null && !state.isLoading && catalogRows.isEmpty()) {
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
                        HeroAction("Importer mes extensions", onClick = onImport)
                    }
                }
            }
            if (recommended == null) shelf(REGE_KEY, "Rege Ciné Club · Regelegorila") {
                itemsIndexed(regeCineClubSelection, key = { _, item -> item.id }) { index, item ->
                    CinemaTile(
                        title = item.name,
                        url = item.landscapePoster ?: item.poster,
                        progress = null,
                        onClick = { leftFrom = REGE_KEY + item.id; onDetail(item.id, item.apiType, item.sourceAddonBaseUrl.orEmpty()) },
                        potato = potato,
                        film = item,
                        modifier = back(REGE_KEY + item.id).stopAtEnds(index, regeCineClubSelection.lastIndex)
                            .onHold { onOptions(item, item.sourceAddonBaseUrl.orEmpty()) }
                    )
                }
            }
        }
    }
    }

    resumeOptions?.let { item ->
        ContinueWatchingOptionsDialog(
            item = item,
            onDismiss = { resumeOptions = null },
            onRemove = {
                resumeOptions = null
                onResumeRemove(item)
                // The focused tile is about to disappear.
                focusHero()
            },
            onDetails = {
                resumeOptions = null
                leftFrom = CONTINUE_KEY + item.contentId()
                onDetail(item.contentId(), item.contentType(), "")
            },
            onStartFromBeginning = {
                resumeOptions = null
                onResumeFromStart(item)
            }
        )
    }
}
private const val HOME_ROWS = 6
private const val CONTINUE_KEY = "continue-watching"
private const val HERO_KEY = "hero"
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

/** Holding OK, or the Menu key. The release that follows must not count as a click. */
private fun Modifier.onHold(action: () -> Unit): Modifier = composed {
    val held = remember { mutableStateOf(false) }
    onPreviewKeyEvent {
        val native = it.nativeKeyEvent
        val select = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
        when {
            it.type == KeyEventType.KeyDown && native.repeatCount == 0 && it.key != Key.Menu -> {
                held.value = false
                false
            }
            it.type == KeyEventType.KeyDown && (select || it.key == Key.Menu) -> {
                if (!held.value) {
                    held.value = true
                    action()
                }
                true
            }
            it.type == KeyEventType.KeyUp && held.value && (select || it.key == Key.Menu) -> {
                held.value = false
                true
            }
            else -> false
        }
    }
}

/** "Popular" alone is ambiguous when movies and series both have one: add the content type. */
private fun shelfTitle(name: String, apiType: String): String = when (apiType) {
    "movie" -> "$name · Films"
    "series" -> "$name · Séries"
    else -> name
}

private const val BECAUSE = "Parce que tu as regardé "

/** Only the words that matter are bright: the film a row comes from, not "Because you watched". */
private fun quietTitle(title: String): AnnotatedString = buildAnnotatedString {
    val quiet = SpanStyle(color = Color.White.copy(alpha = .5f), fontWeight = FontWeight.Normal)
    if (title.startsWith(BECAUSE)) {
        withStyle(quiet) { append(BECAUSE) }
        append(title.removePrefix(BECAUSE))
    } else {
        append(title.substringBefore(" · "))
        if (" · " in title) withStyle(quiet) { append("  " + title.substringAfter(" · ")) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.shelf(key: String, title: String, rowState: LazyListState? = null, content: LazyListScope.() -> Unit) {
    item(key = key) {
        Column {
            Text(
                if (Glass.old) AnnotatedString(title) else quietTitle(title),
                color = Color.White,
                fontSize = if (Glass.old) 19.sp else 20.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = if (Glass.old) TextUnit.Unspecified else (-.2).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = SideMargin, end = SideMargin, bottom = if (Glass.old) 9.dp else 11.dp)
            )
            // Focus ring and scale need room: the row is padded instead of clipped.
            LazyRow(
                state = rowState ?: rememberLazyListState(cacheWindow = TilesAhead),
                horizontalArrangement = Arrangement.spacedBy(if (Glass.old) 14.dp else 16.dp),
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
    logos: List<String>?,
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
            if (Glass.old) Text(
                hero.name,
                color = Color.White,
                fontWeight = FontWeight.Light,
                fontSize = 46.sp,
                lineHeight = 52.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            ) else HeroTitle(hero, logos)
            val metadata = listOfNotNull(
                hero.releaseInfo,
                hero.runtime,
                hero.genres.take(2).joinToString(", ")
            ).filter(String::isNotBlank)
            if (metadata.isNotEmpty()) {
                Spacer(Modifier.height(if (Glass.old) 4.dp else 12.dp))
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
                HeroAction("▶  Regarder", keys(Key.DirectionLeft, onPrevious).focusRequester(heroEntry)) {
                    onDetail(hero.id, hero.apiType, hero.sourceAddonBaseUrl.orEmpty())
                }
                HeroAction("＋  Ma liste", keys(Key.DirectionRight, onNext)) { onLibrary(hero) }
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

/** The logo of the film, as on its poster; its name in letters only when nobody drew one. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeroTitle(hero: MetaPreview, logos: List<String>?) {
    // Always the same height, so that nothing moves from one film to the next.
    Box(Modifier.width(430.dp).height(112.dp), contentAlignment = Alignment.BottomCenter) {
        // Still being looked up: better nothing than letters that turn into a logo.
        if (logos == null) return@Box
        var failed by remember(hero.id) { mutableIntStateOf(0) }
        val logo = logos.getOrNull(failed)
        if (logo != null) {
            AsyncImage(
                model = logo,
                contentDescription = hero.name,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomCenter,
                onError = { failed++ },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                hero.name,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 40.sp,
                lineHeight = 44.sp,
                letterSpacing = (-.8).sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Names the film the arrow leads to, so it is obvious that there are others. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NeighbourHint(arrow: String, name: String, side: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier.width(130.dp), horizontalAlignment = side) {
        Text(arrow, color = Color.White, fontFamily = InterFamily, fontSize = 34.sp, lineHeight = 36.sp)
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

/** White means focused, and nothing else: at rest every action is a quiet translucent block. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeroAction(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val family = LocalTextStyle.current.fontFamily
    val accentRing = NuvioTheme.colors.Secondary.copy(alpha = .4f)
    Button(
        onClick = onClick,
        modifier = modifier.liquidGlass(12.dp, LocalGlassBackdrop.current),
        colors = ButtonDefaults.colors(
            containerColor = if (Glass.on) Color.Transparent else Color.White.copy(alpha = .16f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111216)
        ),
        border = ButtonDefaults.border(focusedBorder = Border(BorderStroke(3.dp, accentRing))),
        shape = ButtonDefaults.shape(shape = PrimaryButtonShape),
        scale = ButtonDefaults.scale(focusedScale = 1f)
    ) {
        // The signs of DM Sans are tiny: they are drawn with Inter.
        val sign = label.takeWhile { !it.isLetter() }
        val text = buildAnnotatedString {
            withStyle(SpanStyle(fontFamily = InterFamily)) { append(sign) }
            append(label.drop(sign.length))
        }
        if (Glass.old) Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        else Text(text, fontFamily = family, letterSpacing = 0.sp, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * A poster and its title. The focus is only read while drawing: moving it repaints two tiles,
 * without recomposing or measuring anything.
 */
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
    film: MetaPreview? = null,
    modifier: Modifier = Modifier
) {
    val place = rememberPosterPlace()
    val focused = remember { mutableStateOf(false) }
    val accent = NuvioTheme.colors.Secondary
    val square = NawflixPerformance.extreme
    val zoom = if (potato) null else animateFloatAsState(if (focused.value) 1.05f else 1f, NuvioMotion.focusTween(), label = "tile-zoom")
    Column(Modifier.width(TileWidth)) {
        Box(
            modifier
                .fillMaxWidth()
                .height(TileHeight)
                .onFocusChanged {
                    if (it.isFocused && !focused.value) onFocus()
                    focused.value = it.isFocused
                }
                .then(if (zoom == null) Modifier else Modifier.graphicsLayer { scaleX = zoom.value; scaleY = zoom.value })
                .drawWithContent {
                    drawContent()
                    if (focused.value) {
                        val ring = 2.5.dp.toPx()
                        val topLeft = Offset(ring / 2f, ring / 2f)
                        val area = Size(size.width - ring, size.height - ring)
                        if (square) drawRect(accent, topLeft, area, style = Stroke(ring))
                        else drawRoundRect(accent, topLeft, area, CornerRadius(TileRadius.toPx() - ring / 2f), Stroke(ring))
                    }
                }
                .then(if (film == null) Modifier else Modifier.posterPlace(place))
                .then(if (square) Modifier else Modifier.clip(TileShape))
                .background(TileColor)
                .clickable(interactionSource = null, indication = null) {
                    if (film != null) FilmOpening.press(place.coordinates, film, url)
                    onClick()
                }
        ) {
            AsyncImage(url, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (progress != null) {
                val ratio = progress.coerceIn(0f, 1f)
                Spacer(
                    Modifier.fillMaxSize().drawBehind {
                        if (!square) {
                            val shade = 36.dp.toPx()
                            drawRect(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = .75f)),
                                    startY = size.height - shade,
                                    endY = size.height
                                ),
                                Offset(0f, size.height - shade),
                                Size(size.width, shade)
                            )
                        }
                        val side = 9.dp.toPx()
                        val thickness = 3.dp.toPx()
                        val top = size.height - 8.dp.toPx() - thickness
                        val width = size.width - side * 2f
                        drawRect(Color.White.copy(alpha = .35f), Offset(side, top), Size(width, thickness))
                        drawRect(accent, Offset(side, top), Size(width * ratio, thickness))
                    }
                )
            }
        }
        val textStyle = LocalTextStyle.current
        BasicText(
            title,
            style = remember(textStyle, Glass.old) {
                textStyle.merge(if (Glass.old) TextStyle(fontSize = 12.5.sp) else TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium))
            },
            color = { if (focused.value) Color.White else Color.White.copy(alpha = if (Glass.old) .62f else .55f) },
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
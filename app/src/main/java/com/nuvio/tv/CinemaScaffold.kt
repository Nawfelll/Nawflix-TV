package com.nuvio.tv

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.ui.components.FilmOpeningLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import com.nuvio.tv.ui.components.rememberGlassBackdrop
import com.nuvio.tv.ui.components.liquidGlass
import com.nuvio.tv.ui.components.LocalGlassBackdrop
import com.nuvio.tv.ui.components.Glass
import androidx.compose.runtime.getValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.tv.material3.*
import com.nuvio.tv.core.perf.NawflixPerformance
import com.nuvio.tv.core.sound.UiSounds
import com.nuvio.tv.ui.components.BrandColors
import com.nuvio.tv.ui.components.NawflixWordmark
import com.nuvio.tv.ui.navigation.NuvioNavHost
import com.nuvio.tv.ui.theme.NuvioTheme

private val TabShape = RoundedCornerShape(30.dp)

/** Native TV navigation: persistent on root screens, hidden during playback/details. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CinemaScaffold(
    navController: NavHostController,
    startDestination: String,
    currentRoute: String?,
    onExit: () -> Unit
) {
    // Watching together stays in the settings.
    val tabs = remember(Glass.old) {
        listOfNotNull(
            "Accueil" to "home", "Bibliothèque" to "library", "Playlists" to "playlists", "Recherche" to "search",
            if (Glass.old) null else "Découvrir" to "discover",
            "Réglages" to "settings"
        )
    }
    val potato = NawflixPerformance.potato
    val accent = NuvioTheme.colors.Secondary
    val routeBase = currentRoute?.substringBefore("?")?.substringBefore("/")
    val root = tabs.any { it.second == routeBase }
    val first = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var pageFocused by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    BackHandler(enabled = root) {
        if (routeBase != "home") navController.navigate("home") { popUpTo("home"); launchSingleTop = true }
        else onExit()
    }
    val context = LocalContext.current
    val onAccent = NuvioTheme.colors.OnSecondary
    LaunchedEffect(accent, onAccent) { BrandColors.save(context, accent, onAccent) }
    // UI sounds stay silent while the player owns the screen.
    LaunchedEffect(currentRoute) { UiSounds.suspended = currentRoute?.startsWith("player/") == true }
    DisposableEffect(Unit) { onDispose { UiSounds.suspended = false; UiSounds.inTopBar = false } }

    // No extra background here: the root Surface already paints the page colour (one less full-screen layer).
    val barBackdrop = rememberGlassBackdrop()
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalSidebarExpanded provides false,
            LocalContentFocusRequester provides content,
            LocalGlassBackdrop provides barBackdrop
        ) {
            Box(Modifier.fillMaxSize()
                .padding(top = if (root && routeBase != "home") 66.dp else 0.dp)
                .onFocusChanged { pageFocused = it.hasFocus }
                .focusRequester(content)
                .focusGroup()) {
                NuvioNavHost(navController = navController, startDestination = startDestination, hideBuiltInHeaders = true)
            }
        }
        if (root) {
            NawflixWordmark(
                if (Glass.old) Modifier.align(Alignment.TopStart).padding(start = 56.dp, top = 20.dp).height(30.dp)
                else Modifier.align(Alignment.TopStart).padding(start = 52.dp, top = 19.dp).height(26.dp)
            )
            // Where each tab lies in the bar, for the drop that slides from one to the other.
            val places = remember(tabs) { mutableStateMapOf<Int, Rect>() }
            var focusedTab by remember { mutableIntStateOf(-1) }
            val target = places[if (focusedTab >= 0) focusedTab else tabs.indexOfFirst { it.second == routeBase }]
            val left = remember { Animatable(0f) }
            val right = remember { Animatable(0f) }
            LaunchedEffect(target) {
                if (target == null) return@LaunchedEffect
                if (right.value == 0f || potato) {
                    left.snapTo(target.left)
                    right.snapTo(target.right)
                    return@LaunchedEffect
                }
                // The side that leads goes faster: the drop stretches, then gathers.
                val forward = target.left > left.value
                launch { left.animateTo(target.left, spring(.8f, if (forward) 320f else 900f)) }
                launch { right.animateTo(target.right, spring(.8f, if (forward) 900f else 320f)) }
            }
            Row(Modifier.align(Alignment.TopCenter).padding(top = if (Glass.old) 14.dp else 13.dp)
                .liquidGlass(20.dp, barBackdrop.takeIf { routeBase == "home" })
                .padding(if (Glass.old) 0.dp else 4.dp)
                .drawBehind {
                    val at = target ?: return@drawBehind
                    if (Glass.on) drawRoundRect(
                        accent.copy(alpha = if (focusedTab >= 0) .42f else .20f),
                        topLeft = Offset(left.value, at.top),
                        size = Size(right.value - left.value, at.height),
                        cornerRadius = CornerRadius(at.height / 2)
                    )
                }
                .onFocusChanged {
                    UiSounds.inTopBar = it.hasFocus
                    if (!it.hasFocus) focusedTab = -1
                }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        runCatching { content.requestFocus() }.getOrDefault(false)
                    } else false
                },
                horizontalArrangement = Arrangement.spacedBy(if (Glass.old) 3.dp else 1.dp)) {
                tabs.forEachIndexed { index, (title, route) ->
                    val selected = routeBase == route
                    Button(onClick = {
                        navController.navigate(route) { popUpTo("home"); launchSingleTop = true }
                    }, modifier = (if (index == 0) Modifier.focusRequester(first) else Modifier)
                        .onPlaced { places[index] = it.boundsInParent() }
                        .onFocusChanged { if (it.isFocused) focusedTab = index },
                        colors = ButtonDefaults.colors(
                            containerColor = Color.Transparent,
                            contentColor = Color.White,
                            focusedContainerColor = if (Glass.on) Color.Transparent else accent.copy(alpha = .18f),
                            focusedContentColor = Color.White),
                        shape = ButtonDefaults.shape(shape = TabShape),
                        contentPadding = if (Glass.old) ButtonDefaults.ContentPadding else PaddingValues(horizontal = 13.dp, vertical = 6.dp),
                        scale = ButtonDefaults.scale(scale = 1f, focusedScale = if (potato) 1f else 1.04f)) {
                        // The selected section follows the accent chosen in Appearance.
                        Box(Modifier.drawBehind {
                            if (selected && !Glass.on) drawRect(
                                accent,
                                topLeft = Offset(size.width * .3f, size.height + 3.dp.toPx()),
                                size = Size(size.width * .4f, 2.dp.toPx())
                            )
                        }) { if (Glass.old) Text(title, fontSize = 13.sp) else Text(title, fontSize = 12.sp, lineHeight = 16.sp) }
                    }
                }
            }
            LaunchedEffect(Unit) {
                if (Glass.old || !started) {
                    started = true
                    first.requestFocus()
                } else {
                    // Back from a film: the page gives the focus to the poster it had. Only help when it does not.
                    delay(900)
                    if (!pageFocused && focusedTab < 0) runCatching { content.requestFocus() }
                }
            }
        }
        FilmOpeningLayer(currentRoute)
    }
}

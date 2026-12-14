@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
)

package com.red.music

import dev.chengeeker.refresh.ReadingRefresh

import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.json.JSONArray
import org.json.JSONObject

data class Route(
    val type: String,
    val title: String = "",
    val id: Long = 0,
    val raw: String = "",
    val loadBatch: (suspend () -> List<Song>)? = null,
)

internal data class MiniAnchor(val layer: GraphicsLayer, val top: Float)

val LocalMusic = staticCompositionLocalOf<MusicStore> { error("MusicStore not provided") }
val LocalNavigate = staticCompositionLocalOf<(Route) -> Unit> { error("Navigation not provided") }
val LocalSharedTransition = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalPlayerVisibility = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
val LocalPlayerOpen = staticCompositionLocalOf { false }
val LocalPlayerTransitionActive = staticCompositionLocalOf { false }
val LocalTopSpace = staticCompositionLocalOf { 0.dp }
val LocalBottomSpace = staticCompositionLocalOf { 24.dp }
val LocalMiniBounds = staticCompositionLocalOf<(Rect) -> Unit> { {} }
val LocalPlayerReveal = staticCompositionLocalOf { 1f }
val LocalBack = staticCompositionLocalOf<() -> Unit> { {} }
val LocalTopTitle = staticCompositionLocalOf<(String?) -> Unit> { {} }
val LocalTopAction = staticCompositionLocalOf<((@Composable () -> Unit)?) -> Unit> { {} }
val LocalPageActive = staticCompositionLocalOf { true }

@Composable
fun RedMusic(store: MusicStore) {
    val systemDark = isSystemInDarkTheme()
    val dark =
        when (store.int("themeMode")) {
            1 -> false
            2 -> true
            else -> systemDark
        }
    val context = LocalContext.current
    val view = LocalView.current
    SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        }
    }
    val original =
        remember(store.int("colorIndex"), dark) {
            originalColors(context, store.int("colorIndex"), dark)
        }
    var colors =
        if (store.bool("dynamicColor", true) && Build.VERSION.SDK_INT >= 31) {
            remember(context, dark, LocalConfiguration.current, original) {
                runCatching { originalDynamicColors(context, dark) }.getOrDefault(original)
            }
        } else original
    if (dark && store.bool("pureBlack"))
        colors =
            colors.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainer = Color(0xFF121212),
                surfaceContainerHigh = Color(0xFF181818),
                surfaceContainerHighest = Color(0xFF222222),
            )
    val configuration = LocalConfiguration.current
    val weight =
        if (store.bool("customFontWeight")) store.int("fontWeightDelta")
        else if (Build.VERSION.SDK_INT >= 31)
            configuration.fontWeightAdjustment.takeIf { it != Int.MAX_VALUE } ?: 0
        else 0
    val typography = originalTypography(weight)
    val density = LocalDensity.current
    val appDensity =
        remember(density, store.appTextScale) { OriginalDensity(density, store.appTextScale) }
    val stack = remember { mutableStateListOf<Route>() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    val playerVisibility = remember { MutableTransitionState(false) }
    playerVisibility.targetState = playerOpen && store.player != null
    var miniPlayerDismissed by rememberSaveable { mutableStateOf(false) }
    val currentSongId=store.player?.current?.id
    val currentPlaying=store.player?.playing==true
    val recovery=store.string("miniPlayerRecovery","manual")
    var previousTrack by remember { mutableStateOf(currentSongId) }
    var previousPlaying by remember { mutableStateOf(currentPlaying) }
    LaunchedEffect(currentSongId,currentPlaying,recovery) {
        val changedTrack=currentSongId!=previousTrack
        val resumed=currentPlaying&&!previousPlaying
        if(miniPlayerDismissed && (recovery=="track"&&changedTrack || recovery=="resume"&&(changedTrack||resumed)))miniPlayerDismissed=false
        previousTrack=currentSongId
        previousPlaying=currentPlaying
    }
    var miniBounds by remember { mutableStateOf(Rect.Zero) }
    var moving by remember { mutableStateOf(false) }
    var returning by remember { mutableStateOf(false) }
    val miniAnchors = remember { mutableStateMapOf<Int, MiniAnchor>() }
    var routeOrigin by remember { mutableFloatStateOf(0f) }
    val progress = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var motionJob by remember { mutableStateOf<Job?>(null) }
    val motion = motionAllowed()
    val navigate: (Route) -> Unit = { route ->
        playerOpen = false
        motionJob?.cancel()
        returning = false
        moving = true
        stack.add(route)
        motionJob =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                progress.snapTo(0f)
                progress.animateTo(
                    1f,
                    tween(
                        if (motion) 320 else 0,
                        easing = CubicBezierEasing(.215f, .61f, .355f, 1f),
                    ),
                )
                moving = false
            }
    }
    val back: () -> Unit = {
        if (stack.isNotEmpty()) {
            motionJob?.cancel()
            returning = true
            moving = true
            val route = stack.last()
            if (route.type in listOf("login", "webLogin")) store.cancelLogin(store.authEpoch)
            motionJob =
                scope.launch {
                    progress.animateTo(
                        0f,
                        tween(
                            if (motion) (220 * progress.value).toInt() else 0,
                            easing = CubicBezierEasing(.55f, .055f, .675f, .19f),
                        ),
                    )
                    if (stack.lastOrNull() === route) stack.removeAt(stack.lastIndex)
                    progress.snapTo(1f)
                    moving = false
                }
        }
    }
    LaunchedEffect(store.session?.id) {
        if (store.session != null && stack.lastOrNull()?.type in listOf("login", "webLogin")) {
            motionJob?.cancel()
            while (stack.lastOrNull()?.type in listOf("login", "webLogin")) stack.removeAt(
                stack.lastIndex
            )
            progress.snapTo(1f)
            moving = false
        }
    }
    PredictiveBackHandler(stack.isNotEmpty() && !playerOpen) { events ->
        motionJob?.cancel()
        returning = true
        moving = true
        try {
            events.collect { progress.snapTo(1f - it.progress) }
            back()
        } catch (e: CancellationException) {
            scope.launch {
                progress.animateTo(1f, tween(if (motion) 220 else 0))
                moving = false
            }
        }
    }
    val menuHost = remember { MusicMenuHost() }
    CompositionLocalProvider(
        LocalMusicMenuHost provides menuHost,
        LocalMusic provides store,
        LocalNavigate provides navigate,
        LocalBack provides back,
        LocalMiniBounds provides { miniBounds = it },
        LocalRippleConfiguration provides null,
        LocalDensity provides appDensity,
    ) {
        MaterialTheme(colorScheme = colors, typography = typography) {
            SharedTransitionLayout {
                CompositionLocalProvider(
                    LocalSharedTransition provides this,
                    LocalPlayerOpen provides playerOpen,
                    LocalPlayerTransitionActive provides (playerVisibility.currentState || playerVisibility.targetState || !playerVisibility.isIdle),
                    LocalTextStyle provides typography.bodyMedium,
                ) {
                    val upperMini =
                        if (motion && moving && !playerOpen && stack.isNotEmpty())
                            miniAnchors[stack.lastIndex]
                        else null
                    val lowerMini =
                        if (upperMini != null) miniAnchors[stack.lastIndex - 1] else null
                    val miniInFlight = lowerMini != null
                    Box(
                        Modifier.fillMaxSize().then(menuHost.capture).background(colors.background).onGloballyPositioned {
                            routeOrigin = it.positionInRoot().y
                        }
                    ) {
                        PlacedPage(
                            stack.isEmpty() || moving && stack.size == 1,
                            stack.isEmpty() && !playerOpen,
                        ) {
                            MusicPage(
                                null,
                                tab,
                                { tab = it },
                                { miniPlayerDismissed=false;playerOpen = true },
                                miniDismissed=miniPlayerDismissed,
                                onDismissMini={miniPlayerDismissed=true},
                                onRestoreMini={miniPlayerDismissed=false},
                                hideMini = miniInFlight && stack.size == 1,
                                reportMini = { anchor ->
                                    if (anchor == null) miniAnchors.remove(-1)
                                    else miniAnchors[-1] = anchor
                                },
                            ) {
                                HomePages(tab)
                            }
                        }
                        stack.forEachIndexed { index, route ->
                            key(index, route) {
                                val current = index == stack.lastIndex
                                Box(
                                    Modifier.fillMaxSize().graphicsLayer {
                                        translationX =
                                            if (current) size.width * (1 - progress.value) else 0f
                                    }
                                ) {
                                    PlacedPage(
                                        current || moving && index == stack.lastIndex - 1,
                                        current && !playerOpen,
                                    ) {
                                        MusicPage(
                                            route,
                                            tab,
                                            { tab = it },
                                            { miniPlayerDismissed=false;playerOpen = true },
                                            miniDismissed=miniPlayerDismissed,
                                            onDismissMini={miniPlayerDismissed=true},
                                            onRestoreMini={miniPlayerDismissed=false},
                                            hideMini = miniInFlight && index >= stack.lastIndex - 1,
                                            reportMini = { anchor ->
                                                if (anchor == null) miniAnchors.remove(index)
                                                else miniAnchors[index] = anchor
                                            },
                                        ) {
                                            when (route.type) {
                                                "playlist",
                                                "album",
                                                "artist",
                                                "artistAlbums",
                                                "liked",
                                                "likedAlbums",
                                                "history",
                                                "daily",
                                                "fm",
                                                "charts",
                                                "recommended",
                                                "owned",
                                                "saved" -> Collection(route)
                                                "login" -> LoginScreen()
                                                "webLogin" -> WebLogin()
                                                "settings" -> SettingsHome()
                                                "themeSettings",
                                                "playbackSettings",
                                                "notificationSettings",
                                                "storageSettings",
                                                "downloadSettings",
                                                "lyricsSettings",
                                                "cacheSettings",
                                                "refreshSettings" -> SettingsScreen(route.type)
                                                "downloads" -> DownloadsScreen()
                                                "batchDownload" ->
                                                    route.loadBatch?.let {
                                                        BatchDownload(route.title, it)
                                                    }
                                                "webdav" -> WebDavScreen()
                                                "comments" -> CommentsScreen(route.id)
                                                "licenses" -> LicenseScreen()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (upperMini != null && lowerMini != null) {
                            Canvas(Modifier.matchParentSize()) {
                                val source = if (returning) upperMini else lowerMini
                                val top =
                                    lowerMini.top + (upperMini.top - lowerMini.top) * progress.value
                                translate(
                                    left = (size.width - source.layer.size.width) / 2f,
                                    top = top - routeOrigin,
                                ) {
                                    drawLayer(source.layer)
                                }
                            }
                        }
                        AnimatedVisibility(
                            visibleState = playerVisibility,
                            enter = fadeIn(tween(if (motion) 360 else 0)),
                            exit = fadeOut(tween(if (motion) 320 else 0)),
                        ) {
                            val expansion by
                                transition.animateFloat(
                                    transitionSpec = {
                                        tween(
                                            if (!motion) 0
                                            else if (targetState == EnterExitState.Visible) 360
                                            else 320,
                                            easing = CubicBezierEasing(.645f, .045f, .355f, 1f),
                                        )
                                    },
                                    label = "player surface",
                                ) {
                                    if (it == EnterExitState.Visible) 1f else 0f
                                }
                            val radius = with(LocalDensity.current) { 24.dp.toPx() }
                            val surface =
                                Modifier.graphicsLayer {
                                    val bounds =
                                        miniBounds.takeIf { it.width > 0 }
                                            ?: Rect(0f, size.height, size.width, size.height)
                                    translationY = bounds.top * (1 - expansion)
                                    alpha = (expansion / .3f).coerceIn(0f, 1f)
                                    clip = true
                                    shape = GenericShape { full, _ ->
                                        val w =
                                            bounds.width + (full.width - bounds.width) * expansion
                                        val h =
                                            bounds.height +
                                                (full.height - bounds.height) * expansion
                                        addRoundRect(
                                            RoundRect(
                                                Rect(
                                                    (full.width - w) / 2,
                                                    0f,
                                                    (full.width + w) / 2,
                                                    h,
                                                ),
                                                CornerRadius(radius * (1 - expansion)),
                                            )
                                        )
                                    }
                                }
                            CompositionLocalProvider(
                                LocalPlayerVisibility provides this,
                                LocalPlayerReveal provides expansion,
                            ) {
                                Box(surface) {
                                    store.player?.let {
                                        PlayerScreen(it, onClose = { playerOpen = false })
                                    }
                                }
                            }
                        }
                        if (playerVisibility.currentState && !playerVisibility.targetState && !playerVisibility.isIdle && miniBounds.width > 0f) {
                            val density=LocalDensity.current
                            Box(
                                Modifier.offset(
                                    with(density){miniBounds.left.toDp()},
                                    with(density){(miniBounds.top-routeOrigin).toDp()},
                                ).size(with(density){miniBounds.width.toDp()},with(density){miniBounds.height.toDp()})
                                    .pointerInput(Unit){awaitEachGesture {
                                        val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                                        down.consume();miniPlayerDismissed=false;playerOpen=true
                                        do {val event=awaitPointerEvent(PointerEventPass.Initial);event.changes.forEach { it.consume() }} while(event.changes.any { it.pressed })
                                    }}
                                    .semantics {
                                        role=Role.Button
                                        contentDescription="立即重新打开播放器"
                                        onClick { miniPlayerDismissed=false;playerOpen=true;true }
                                    }
                            )
                        }
                        OriginalToast(store)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlacedPage(visible: Boolean, active: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPageActive provides active) {
        Box(
            Modifier.fillMaxSize()
                .then(if (active) Modifier else Modifier.clearAndSetSemantics {})
                .layout { measurable, constraints ->
                    val child = measurable.measure(constraints)
                    layout(child.width, child.height) { if (visible) child.place(0, 0) }
                }
        ) {
            content()
        }
    }
}

@Composable
internal fun MusicPage(
    route: Route?,
    tab: Int,
    onTab: (Int) -> Unit,
    onPlayer: () -> Unit,
    miniDismissed: Boolean,
    onDismissMini: () -> Unit,
    onRestoreMini: () -> Unit,
    hideMini: Boolean = false,
    reportMini: ((MiniAnchor?) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val store = LocalMusic.current
    val back = LocalBack.current
    val colors = MaterialTheme.colorScheme
    val active = LocalPageActive.current
    var topAction by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    var title by remember { mutableStateOf<String?>(null) }
    val backdropLayer = rememberGraphicsLayer()
    val backdrop = remember { GlassBackdrop(backdropLayer) }
    val mini =
        store.player?.takeIf {
            it.current != null &&
                (route == null ||
                    route.type in
                        listOf(
                            "playlist",
                            "album",
                            "artist",
                            "artistAlbums",
                            "liked",
                            "likedAlbums",
                            "history",
                            "daily",
                            "fm",
                            "charts",
                            "recommended",
                            "downloads",
                            "comments",
                            "owned",
                            "saved",
                            "batchDownload",
                        ))
        }
    val miniLayer = rememberGraphicsLayer()
    val report by rememberUpdatedState(reportMini)
    DisposableEffect(mini) {
        if (mini == null) report?.invoke(null)
        onDispose { report?.invoke(null) }
    }
    CompositionLocalProvider(
        LocalTopAction provides { topAction = it },
        LocalTopTitle provides { title = it },
        LocalGlassBackdrop provides backdrop,
    ) {
        Scaffold(
            containerColor = colors.background,
            topBar = {
                Box {
                    FrostedHeader()
                    TopAppBar(
                        title = {
                            Text(
                                title ?: route?.title ?: listOf("发现", "搜索", "我的")[tab],
                                modifier =
                                    Modifier.padding(start = if (route != null) 16.dp else 0.dp),
                                fontSize = 18.sp,
                                lineHeight = TextUnit.Unspecified,
                                fontWeight = MaterialTheme.typography.titleLarge.fontWeight,
                            )
                        },
                        navigationIcon = {
                            if (route != null)
                                ActionIcon("返回", Icons.Rounded.ArrowBack, onClick = back)
                        },
                        actions = { topAction?.invoke() },
                        expandedHeight = 56.dp,
                        colors =
                            TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    )
                }
            },
            bottomBar = {
                Column(if (route != null) Modifier.navigationBarsPadding() else Modifier) {
                    if (mini != null) {
                        Box(
                            Modifier.fillMaxWidth()
                                .onGloballyPositioned {
                                    report?.invoke(MiniAnchor(miniLayer, it.positionInRoot().y))
                                }
                                .drawWithContent {
                                    miniLayer.record { this@drawWithContent.drawContent() }
                                    if (!hideMini) drawLayer(miniLayer)
                                }
                                .then(if (hideMini) Modifier.clearAndSetSemantics {} else Modifier)
                        ) {
                            MiniPlayer(mini, onPlayer, miniDismissed, onDismissMini, onRestoreMini)
                        }
                    }
                    if (route == null)
                        Box(
                            Modifier.graphicsLayer { alpha = if (hideMini) 0f else 1f }
                                .then(if (hideMini) Modifier.clearAndSetSemantics {} else Modifier)
                        ) {
                            AppNavigation(tab, onTab)
                        }
                }
            },
        ) { padding ->
            val floating = if (route == null) store.bool("floatingNav", true) else mini != null
            CompositionLocalProvider(
                LocalTopSpace provides padding.calculateTopPadding(),
                LocalBottomSpace provides
                    if (floating) padding.calculateBottomPadding() + 16.dp else 24.dp,
            ) {
                Box(
                    Modifier.padding(
                            bottom = if (floating) 0.dp else padding.calculateBottomPadding()
                        )
                        .fillMaxSize()
                        .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
                        .drawWithContent {
                            backdrop.layer.record {
                                drawRect(colors.background)
                                this@drawWithContent.drawContent()
                            }
                            backdrop.recorded()
                            drawLayer(backdrop.layer)
                        }
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
fun PageActions(title: String? = null, content: @Composable () -> Unit) {
    val register = LocalTopAction.current
    val registerTitle = LocalTopTitle.current
    val active = LocalPageActive.current
    val latest by rememberUpdatedState(content)
    DisposableEffect(active, title) {
        if (active) {
            register { latest() }
            registerTitle(title)
        }
        onDispose {
            if (active) {
                register(null)
                registerTitle(null)
            }
        }
    }
}

@Composable
fun KeptPage(active: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPageActive provides (active && LocalPageActive.current)) {
        Box(
            Modifier.fillMaxSize().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { if (active) placeable.place(0, 0) }
            }
        ) {
            content()
        }
    }
}

@Composable
fun HomePages(selected: Int) {
    val visited = remember { mutableStateListOf(0) }
    LaunchedEffect(selected) { if (selected !in visited) visited.add(selected) }
    var previous by remember { mutableIntStateOf(selected) }
    val transition = remember { Animatable(1f) }
    var outgoing by remember { mutableIntStateOf(selected) }
    var outgoingStart by remember { mutableFloatStateOf(0f) }
    var direction by remember { mutableIntStateOf(1) }
    val motion = motionAllowed()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val focus = LocalFocusManager.current
    LaunchedEffect(selected) {
        if (selected == previous) return@LaunchedEffect
        focus.clearFocus()
        outgoingStart = direction * (1 - transition.value)
        direction = (if (selected > previous) 1 else -1) * (if (rtl) -1 else 1)
        outgoing = previous
        previous = selected
        transition.snapTo(0f)
        transition.animateTo(
            1f,
            tween(if (motion) 260 else 0, easing = CubicBezierEasing(.215f, .61f, .355f, 1f)),
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = with(LocalDensity.current) { maxWidth.toPx() }
        visited.forEach { page ->
            key(page) {
                val active = page == selected || page == outgoing && transition.value < 1f
                Box(
                    Modifier.fillMaxSize().zIndex(if (page == selected) 1f else 0f).graphicsLayer {
                        translationX =
                            when (page) {
                                selected -> direction * width * (1 - transition.value)
                                outgoing ->
                                    width *
                                        (outgoingStart * (1 - transition.value) -
                                            direction * transition.value)
                                else -> 0f
                            }
                    }
                ) {
                    KeptPage(active) {
                        when (page) {
                            0 -> Discover()
                            1 -> Search()
                            else -> Library()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ActionIcon(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    size: Dp = 24.dp,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    IconButton(
        enabled = enabled,
        onClick = musicClick(onClick),
        colors =
            IconButtonDefaults.iconButtonColors(
                containerColor =
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else Color.Transparent,
                contentColor =
                    if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            ),
    ) {
        Icon(icon, label, Modifier.size(size))
    }
}

@Composable
fun PlayerTitle(song: Song, expanded: Boolean) {
    val shared = LocalSharedTransition.current
    val visibility = LocalPlayerVisibility.current
    val open = LocalPlayerOpen.current
    val hero =
        if (shared != null && visibility != null)
            with(shared) {
                Modifier.sharedBounds(
                    rememberSharedContentState("title-${song.id}"),
                    visibility,
                    boundsTransform = { _, _ -> tween(if (open) 360 else 320) },
                )
            }
        else Modifier
    Text(
        song.name,
        modifier = hero,
        style =
            if (expanded)
                MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    lineHeight = 28.8.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            else
                MaterialTheme.typography.titleSmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
        color =
            if (expanded) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded && (open || LocalPlayerReveal.current > .67f)) 2 else 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun Cover(
    url: String,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
    heroKey: Long? = null,
    radius: Dp = 12.dp,
) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }.coerceIn(48, 1024)
    val shared = LocalSharedTransition.current
    val visibility = LocalPlayerVisibility.current
    val open = LocalPlayerOpen.current
    val hero =
        if (heroKey != null && shared != null && visibility != null)
            with(shared) {
                Modifier.sharedElement(
                    rememberSharedContentState("cover-$heroKey"),
                    visibility,
                    boundsTransform = { _, _ -> tween(if (open) 360 else 320) },
                )
            }
        else Modifier
    Box(
        modifier
            .then(hero)
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote,
            null,
            Modifier.size(size * .4f),
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (url.isNotEmpty())
            AsyncImage(
                ImageRequest.Builder(context).data(url).size(px).crossfade(false).build(),
                null,
                Modifier.fillMaxSize(),
            )
    }
}

@Composable
fun AppNavigation(selected: Int, onSelect: (Int) -> Unit) {
    val store = LocalMusic.current
    if (store.bool("floatingNav", true)) {
        OriginalFloatingNavigation(selected, onSelect)
        return
    }
    val colors = MaterialTheme.colorScheme
    val dark = colors.background == Color.Black || colors.background == Color(0xFF111215)
    val height = maxOf(68.dp, with(LocalDensity.current) { 12.sp.toDp() * 1.6f + 48.dp })
    NavigationBar(
        modifier =
            Modifier.height(
                height + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            ),
        windowInsets = WindowInsets.navigationBars,
        tonalElevation = 0.dp,
        containerColor =
            if (dark) {
                if (colors.background == Color.Black) Color.Black else Color(0xFF16171B)
            } else colors.surfaceContainer,
    ) {
        listOf(
                "发现" to Icons.Rounded.Explore,
                "搜索" to Icons.Rounded.Search,
                "我的" to Icons.Rounded.LibraryMusic,
            )
            .forEachIndexed { i, (label, icon) ->
                NavigationBarItem(
                    selected = selected == i,
                    onClick = musicClick { onSelect(i) },
                    icon = {
                        Icon(
                            if (selected == i) icon
                            else
                                listOf(
                                    Icons.Outlined.Explore,
                                    Icons.Outlined.Search,
                                    Icons.Outlined.LibraryMusic,
                                )[i],
                            null,
                        )
                    },
                    label = {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight =
                                if (selected == i) MaterialTheme.typography.titleLarge.fontWeight
                                else MaterialTheme.typography.labelMedium.fontWeight,
                        )
                    },
                    colors =
                        NavigationBarItemDefaults.colors(
                            selectedIconColor = colors.onPrimaryContainer,
                            unselectedIconColor = colors.onSurfaceVariant,
                            selectedTextColor = colors.primary,
                            unselectedTextColor = colors.onSurfaceVariant,
                            indicatorColor = colors.primaryContainer,
                        ),
                )
            }
    }
}

@Composable
fun ErrorOrEmpty(error: String, emptyMessage: String = "暂无内容", onRetry: () -> Unit) {
    if (error.isEmpty()) {
        EmptyPanel(emptyMessage)
        return
    }
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.CloudOff,
            null,
            Modifier.size(36.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Text(error, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        FeedbackOutlinedButton(
            onClick = onRetry,
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 24.dp, bottom = 8.dp),
        ) {
            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("重试")
        }
    }
}

@Composable
fun Section(title: String) {
    Text(
        title,
        Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
fun Entry(
    title: String,
    subtitle: String = "",
    icon: ImageVector = Icons.Rounded.ChevronRight,
    onClick: () -> Unit,
) {
    OriginalListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
        leadingContent = { Icon(icon, null) },
        modifier =
            Modifier.musicClickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            ),
    )
}

@Composable
fun EntityRow(row: JSONObject, kind: String, showArrow: Boolean = false) {
    val navigate = LocalNavigate.current
    OriginalListItem(
        headlineContent = { Text(row.str("name"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent =
            if (kind == "playlist") {
                { Text("${row.optInt("trackCount")} 首") }
            } else null,
        trailingContent =
            if (showArrow) {
                { Icon(Icons.Rounded.ChevronRight, null) }
            } else null,
        leadingContent = {
            Cover(
                coverUrl(row.str("coverImgUrl", "picUrl", "albumPic", "img1v1Url")),
                radius = if (kind == "artist") 24.dp else 12.dp,
            )
        },
        modifier =
            Modifier.musicClickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) {
                navigate(Route(kind, row.str("name"), row.optLong("id"), row.toString()))
            },
    )
}

@Composable
fun SongRow(
    song: Song,
    queue: List<Song>,
    index: Int,
    playlist: Long? = null,
    onChanged: () -> Unit = {},
) {
    val store = LocalMusic.current
    var actions by remember { mutableStateOf(false) }
    OriginalListItem(
        headlineContent = { Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                "${song.artist} · ${song.album.str("name")}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { Cover(song.cover) },
        trailingContent = {
            ActionIcon("${song.name}的更多操作", Icons.Rounded.MoreHoriz) { actions = true }
        },
        modifier = Modifier.musicClickable { store.player?.play(queue, index) },
    )
    if (actions) SongActions(song, playlist, onChanged = onChanged) { actions = false }
}

private suspend fun loadCollection(store: MusicStore, route: Route, offset: Int): Page {
    var next = offset
    var hasMore = false
    val rows =
        when (route.type) {
            "playlist" ->
                store.api
                    .playlistPage(route.id, offset)
                    .also {
                        next = it.next
                        hasMore = it.more
                    }
                    .entries
            "album" -> store.api.album(route.id).map { it.raw }
            "artist" -> store.api.artist(route.id).map { it.raw }
            "artistAlbums" ->
                store.api.artistAlbums(route.id, offset).also {
                    next = offset + it.size
                    hasMore = it.size == 30
                }
            "liked" -> {
                val ids = store.api.likedIds()
                next = minOf(offset + 100, ids.size)
                hasMore = next < ids.size
                store.api.details(ids.drop(offset).take(100)).map { it.raw }
            }
            "likedAlbums" ->
                store.api
                    .likedAlbums(offset)
                    .also {
                        next = it.next
                        hasMore = it.more
                    }
                    .entries
            "history" -> JSONArray(store.string("history", "[]")).objects()
            "daily" -> store.api.daily().map { it.raw }
            "fm" -> store.api.radio().map { it.raw }
            "charts" -> store.api.charts()
            "recommended" -> store.api.recommended()
            "owned" ->
                store.api.userPlaylists().filter {
                    it.obj("creator").optLong("userId") == store.session?.id
                }
            "saved" ->
                store.api.userPlaylists().filter {
                    it.optBoolean("subscribed") &&
                        it.obj("creator").optLong("userId") != store.session?.id
                }
            else -> emptyList()
        }
    return Page(rows, next, hasMore)
}

@Composable
fun Collection(route: Route) {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    val back = LocalBack.current
    var nextOffset by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf(emptyList<JSONObject>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var offset by remember { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var nameDialog by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf(route.title) }
    val original =
        remember(route.raw) { runCatching { JSONObject(route.raw) }.getOrDefault(JSONObject()) }
    var subscribed by remember { mutableStateOf(original.optBoolean("subscribed")) }
    val owned = original.obj("creator").optLong("userId") == store.session?.id
    val editable = owned && original.optInt("specialType") != 5
    val songsType =
        route.type in listOf("playlist", "album", "artist", "liked", "history", "daily", "fm")
    fun refresh() {
        offset = 0
        retry++
    }
    LaunchedEffect(route, offset, retry, store.session?.id) {
        loading = true
        error = ""
        try {
            val (rows, next, hasMore) = loadCollection(store, route, offset)
            val merged =
                ((if (offset == 0) emptyList() else entries) + rows).distinctBy { it.optLong("id") }
            more = hasMore && next > offset
            if (offset > 0 && more && merged.size == entries.size) {
                more = false
                error = "服务端分页未前进，请下拉刷新"
            }
            entries = merged
            nextOffset = next
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = errorText(e)
        }
        loading = false
    }
    val songs = entries.map(::Song).filter { it.valid }
    val uiScope = rememberCoroutineScope()
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        uiScope.launch {
            try {
                block()
                store.message = "操作完成"
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                store.showError(e)
            } finally {
                busy = false
            }
        }
    }
    PageActions(title) {
        if (route.type == "album" || route.type == "playlist" && (editable || !owned))
            ActionIcon("歌单操作", Icons.Rounded.MoreHoriz, !busy) { menu = true }
    }
    val active = LocalPageActive.current
    val playlistGrid = when (route.type) {
        "charts", "recommended", "owned", "saved" -> true
        else -> false
    }
    val state = if (playlistGrid) rememberLucentListState() else rememberLazyListState()
    val nearEnd by remember(state) {
        derivedStateOf {
            (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                state.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(active, nearEnd, loading, more, nextOffset) {
        if (active && nearEnd && !loading && more && error.isEmpty()) offset = nextOffset
    }
    ReadingRefresh(
        isRefreshing = loading && offset == 0,
        onRefresh = musicClick { refresh() },
        modifier = Modifier.fillMaxSize(),
        topInset = LocalTopSpace.current,
        failed = error.isNotEmpty(),
        enabled = active && !loading && !busy,
        resetKey = Triple(active, route, store.session?.id),
    ) {
        BoxWithConstraints {
            val columns = ((maxWidth.value - 32) / 170).toInt().coerceIn(2, 6)
            val size = (maxWidth - 32.dp - 12.dp * (columns - 1)) / columns
            LazyColumn(
                modifier = if (playlistGrid) Modifier.smoothFeedTail(state) else Modifier,
                state = state,
                contentPadding =
                    PaddingValues(top = LocalTopSpace.current, bottom = LocalBottomSpace.current),
            ) {
                if (songsType)
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Cover(
                                    coverUrl(
                                        original.str(
                                            "coverImgUrl",
                                            "picUrl",
                                            "albumPic",
                                            "img1v1Url",
                                        )
                                    ),
                                    104.dp,
                                    radius = 22.dp,
                                )
                                Spacer(Modifier.width(20.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.titleLarge)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "${songs.size} 首${if(more) " · 可继续加载" else ""}",
                                        style =
                                            MaterialTheme.typography.bodySmall.copy(
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            ),
                                    )
                                }
                            }
                            original
                                .str("description")
                                .takeIf { it.isNotEmpty() }
                                ?.let {
                                    Text(
                                        android.text.Html.fromHtml(
                                                it,
                                                android.text.Html.FROM_HTML_MODE_LEGACY,
                                            )
                                            .toString(),
                                        Modifier.padding(top = 16.dp),
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            Spacer(Modifier.height(20.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FeedbackButton(
                                    contentPadding =
                                        PaddingValues(
                                            start = 16.dp,
                                            top = 8.dp,
                                            end = 24.dp,
                                            bottom = 8.dp,
                                        ),
                                    enabled = songs.isNotEmpty(),
                                    onClick = { store.player?.play(songs) },
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("播放全部")
                                }
                                FeedbackOutlinedButton(
                                    onClick = {
                                        val sourceEpoch = store.authEpoch
                                        navigate(
                                            Route(
                                                "batchDownload",
                                                title,
                                                loadBatch = batchLoad@{
                                                        if (sourceEpoch != store.authEpoch)
                                                            throw MusicError("账号已切换，请重新打开歌单")
                                                        val epoch = store.authEpoch
                                                        if (route.type == "playlist")
                                                            return@batchLoad store.api
                                                                .allPlaylistSongs(route.id)
                                                        if (route.type == "liked")
                                                            return@batchLoad store.api.details(
                                                                store.api.likedIds()
                                                            )
                                                        val all =
                                                            songs.associateByTo(
                                                                linkedMapOf(),
                                                                Song::id,
                                                            )
                                                        var next = nextOffset
                                                        var pending = more
                                                        while (pending) {
                                                            val page =
                                                                loadCollection(store, route, next)
                                                            if (epoch != store.authEpoch)
                                                                throw CancellationException()
                                                            if (page.next <= next)
                                                                throw MusicError(
                                                                    "服务端分页未前进，无法完整读取歌曲"
                                                                )
                                                            val previousSize = all.size
                                                            page.entries
                                                                .map(::Song)
                                                                .filter(Song::valid)
                                                                .forEach {
                                                                    all.putIfAbsent(it.id, it)
                                                                }
                                                            if (
                                                                page.more &&
                                                                    all.size == previousSize
                                                            )
                                                                throw MusicError("服务端分页重复，无法完整读取歌曲")
                                                            next = page.next
                                                            pending = page.more
                                                        }
                                                        all.values.toList()
                                                    },
                                            )
                                        )
                                    },
                                    enabled = songs.isNotEmpty() && !loading && error.isEmpty(),
                                ) {
                                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("批量下载")
                                }
                            }
                            if (route.type == "artist") {
                                Spacer(Modifier.height(12.dp))
                                FeedbackOutlinedButton(
                                    contentPadding =
                                        PaddingValues(
                                            start = 16.dp,
                                            top = 8.dp,
                                            end = 24.dp,
                                            bottom = 8.dp,
                                        ),
                                    onClick = {
                                        navigate(
                                            Route("artistAlbums", "${route.title}的专辑", route.id)
                                        )
                                    },
                                ) {
                                    Icon(Icons.Rounded.Album, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("查看专辑")
                                }
                            }
                        }
                    }
                if (songsType)
                    itemsIndexed(songs, key = { _, song -> song.id }) { i, song ->
                        SongRow(
                            song,
                            songs,
                            i,
                            route.id.takeIf { route.type == "playlist" && editable },
                            onChanged = { refresh() },
                        )
                    }
                else if (playlistGrid)
                    itemsIndexed(entries.chunked(columns)) { index, row ->
                        if (index == 0) Spacer(Modifier.height(16.dp))
                        PlaylistGridRow(
                            row,
                            columns,
                            size,
                            if (index == (entries.size - 1) / columns) 0.dp else 16.dp,
                        )
                    }
                else
                    items(entries, key = { it.optLong("id") }) {
                        EntityRow(it, "album", showArrow = true)
                    }
                if (loading)
                    item {
                        Box(
                            Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                if (error.isNotEmpty() || entries.isEmpty() && !loading)
                    item {
                        ErrorOrEmpty(
                            error,
                            if (songsType) "这里还没有歌曲"
                            else if (playlistGrid)
                                "暂时没有歌单"
                            else "这里还没有专辑",
                        ) {
                            retry++
                        }
                    }
                if (more && !loading)
                    item {
                        FeedbackOutlinedButton(
                            onClick = { offset = nextOffset },
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) {
                            Text("加载更多")
                        }
                    }
            }
        }
    }
    if (menu)
        OriginalBottomSheet(onDismissRequest = { menu = false }, musicMenu = true) {
            Column(Modifier.navigationBarsPadding()) {
                if (editable) {
                    Entry("重命名歌单", icon = Icons.Rounded.Edit) {
                        menu = false
                        nameDialog = title
                    }
                    Entry("删除歌单", icon = Icons.Rounded.DeleteOutline) {
                        menu = false
                        confirm = "delete"
                    }
                }
                if (route.type == "playlist" && !owned)
                    Entry(if (subscribed) "取消收藏歌单" else "收藏歌单", icon = Icons.Rounded.BookmarkAdd) {
                        menu = false
                        if (subscribed) confirm = "unsubscribe"
                        else
                            action {
                                store.api.savePlaylist(route.id, true)
                                subscribed = true
                            }
                    }
                if (route.type == "album")
                    Entry("收藏 / 取消收藏专辑", icon = Icons.Rounded.FavoriteBorder) {
                        menu = false
                        action { store.api.saveAlbum(route.id, !store.api.albumLiked(route.id)) }
                    }
            }
        }
    nameDialog?.let { initial ->
        TextInputDialog("重命名歌单", initial, onClose = { nameDialog = null }) { name ->
            nameDialog = null
            action {
                store.api.rename(route.id, name)
                title = name
            }
        }
    }
    if (confirm.isNotEmpty())
        ConfirmDialog(
            if (confirm == "delete") "删除歌单" else "取消收藏",
            "${if(confirm=="delete") "删除" else "取消收藏"}“$title”？",
            { confirm = "" },
        ) {
            val type = confirm
            confirm = ""
            action {
                if (type == "delete") store.api.delete(route.id)
                else store.api.savePlaylist(route.id, false)
                back()
            }
        }
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String = "",
    secret: Boolean = false,
    onClose: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    OriginalAlertDialog(
        onDismissRequest = onClose,
        preferredWidth = if (secret) null else 280.dp,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (secret) {
                    Text("从已登录的官网请求复制 Cookie，需包含 MUSIC_U。导入后会向官网验证账号。请勿分享给他人。")
                    Spacer(Modifier.height(16.dp))
                }
                if (!secret) {
                    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    val interaction = remember { MutableInteractionSource() }
                    val fieldColors =
                        TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                        )
                    androidx.compose.foundation.text.BasicTextField(
                        value,
                        { if (it.codePointCount(0, it.length) <= 20) value = it },
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRequester(focus),
                        singleLine = true,
                        interactionSource = interaction,
                        textStyle =
                            MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                        cursorBrush =
                            androidx.compose.ui.graphics.SolidColor(
                                MaterialTheme.colorScheme.primary
                            ),
                        keyboardOptions =
                            androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = androidx.compose.ui.text.input.ImeAction.Done
                            ),
                        keyboardActions =
                            androidx.compose.foundation.text.KeyboardActions(
                                onDone = { if (value.isNotBlank()) onConfirm(value.trim()) }
                            ),
                        decorationBox = { inner ->
                            TextFieldDefaults.DecorationBox(
                                value,
                                inner,
                                true,
                                true,
                                androidx.compose.ui.text.input.VisualTransformation.None,
                                interaction,
                                label = { Text("歌单名称") },
                                colors = fieldColors,
                                contentPadding = PaddingValues(top = 16.dp, bottom = 8.dp),
                            )
                        },
                    )
                    Text(
                        "${value.codePointCount(0,value.length)}/20",
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    )
                } else
                    OutlinedTextField(
                        value,
                        { if (secret || it.codePointCount(0, it.length) <= 20) value = it },
                        Modifier.fillMaxWidth(),
                        label = { Text(if (secret) "Cookie" else "歌单名称") },
                        placeholder =
                            if (secret) {
                                { Text("MUSIC_U=…; __csrf=…") }
                            } else null,
                        minLines = if (secret) 3 else 1,
                        maxLines = if (secret) 6 else 1,
                        keyboardOptions =
                            androidx.compose.foundation.text.KeyboardOptions(
                                autoCorrectEnabled = false
                            ),
                    )
            }
        },
        confirmButton = {
            FeedbackButton(enabled = value.isNotBlank(), onClick = { onConfirm(value.trim()) }) {
                Text(if (secret) "验证并导入" else "保存")
            }
        },
        dismissButton = { FeedbackTextButton(onClick = onClose) { Text("取消") } },
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, onClose: () -> Unit, onConfirm: () -> Unit) {
    OriginalAlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { FeedbackButton(onClick = onConfirm) { Text("确认") } },
        dismissButton = { FeedbackTextButton(onClick = onClose) { Text("取消") } },
    )
}

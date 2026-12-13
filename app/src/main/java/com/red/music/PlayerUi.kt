@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.red.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun SongActions(
    song: Song,
    playlist: Long? = null,
    onQuality: (() -> Unit)? = null,
    onSpeed: (() -> Unit)? = null,
    onChanged: () -> Unit = {},
    onClose: () -> Unit,
) {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    var chooseArtist by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(false) }
    var choosePlaylist by remember { mutableStateOf(false) }
    var lists by remember { mutableStateOf(emptyList<JSONObject>()) }
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
                store.message = "操作完成"
                onClose()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                store.showError(e)
            } finally {
                busy = false
            }
        }
    }
    if (!quality && !choosePlaylist && !chooseArtist && !confirmRemove)
        OriginalBottomSheet(onDismissRequest = onClose, maxHeightFraction = 1.0f, musicMenu = true) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                OriginalListItem(
                    headlineContent = { Text(song.name) },
                    supportingContent = { Text(song.artist) },
                    leadingContent = { Cover(song.cover) },
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (onQuality != null)
                    Entry("播放音质", icon = Icons.Outlined.HighQuality) { onQuality() }
                if (onSpeed != null)
                    Entry("播放速度", icon = Icons.Rounded.Speed) { onSpeed() }
                Entry("加入播放队列", icon = Icons.Rounded.PlaylistAdd) {
                    store.player?.enqueue(song)
                    onClose()
                }
                Entry("下载歌曲", icon = Icons.Outlined.Download) { quality = true }
                Entry("喜欢 / 取消喜欢", icon = Icons.Rounded.FavoriteBorder) {
                    action {
                        val liked = song.id in store.api.likedIds()
                        store.api.likeSong(song.id, !liked)
                    }
                }
                Entry("添加到歌单", icon = Icons.Outlined.LibraryAdd) {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                lists =
                                    store.api.userPlaylists().filter {
                                        it.obj("creator").optLong("userId") == store.session?.id &&
                                            it.optInt("specialType") != 5
                                    }
                                choosePlaylist = true
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                store.showError(e)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
                if (song.album.optLong("id") > 0)
                    Entry("查看专辑", icon = Icons.Outlined.Album) {
                        onClose()
                        navigate(
                            Route(
                                "album",
                                song.album.str("name"),
                                song.album.optLong("id"),
                                song.album.toString(),
                            )
                        )
                    }
                if (song.artists.isNotEmpty())
                    Entry("查看歌手", icon = Icons.Rounded.PersonOutline) {
                        if (song.artists.size == 1) {
                            val artist = song.artists.first()
                            onClose()
                            navigate(
                                Route(
                                    "artist",
                                    artist.str("name"),
                                    artist.optLong("id"),
                                    artist.toString(),
                                )
                            )
                        } else chooseArtist = true
                    }
                if (playlist != null)
                    Entry("从歌单移除", icon = Icons.Rounded.PlaylistRemove) { confirmRemove = true }
            }
        }
    if (quality)
        QualityDialog(
            song,
            {
                quality = false
                onClose()
            },
        ) { value ->
            quality = false
            store.downloads.save(song, value)
            onClose()
        }
    if (choosePlaylist)
        OriginalBottomSheet(
            onDismissRequest = {
                choosePlaylist = false
                onClose()
            }
        ) {
            LazyColumn {
                if (lists.isEmpty()) item { EmptyPanel("请先在“我的”中创建歌单") }
                items(lists) { p ->
                    OriginalListItem(
                        headlineContent = { Text(p.str("name")) },
                        leadingContent = { Cover(coverUrl(p.str("coverImgUrl"))) },
                        modifier =
                            Modifier.musicClickable(enabled = !busy) {
                                choosePlaylist = false
                                action {
                                    store.api.editSongs(p.optLong("id"), listOf(song.id), true)
                                }
                            },
                    )
                }
            }
        }
    if (chooseArtist)
        OriginalBottomSheet(
            onDismissRequest = {
                chooseArtist = false
                onClose()
            }
        ) {
            LazyColumn {
                items(song.artists) { artist ->
                    Entry(artist.str("name"), icon = Icons.Rounded.PersonOutline) {
                        chooseArtist = false
                        onClose()
                        navigate(
                            Route(
                                "artist",
                                artist.str("name"),
                                artist.optLong("id"),
                                artist.toString(),
                            )
                        )
                    }
                }
            }
        }
    if (confirmRemove)
        ConfirmDialog(
            "移除歌曲？",
            song.name,
            {
                confirmRemove = false
                onClose()
            },
        ) {
            confirmRemove = false
            action {
                store.api.editSongs(playlist!!, listOf(song.id), false)
                onChanged()
            }
        }
}

@Composable
fun QualityDialog(song: Song? = null, onClose: () -> Unit, onSelect: (String) -> Unit) {
    val store = LocalMusic.current
    var enriched by remember(song?.id) { mutableStateOf(song) }
    var reading by remember(song?.id) { mutableStateOf(song != null) }
    LaunchedEffect(song?.id) {
        if (song != null && qualities.any { song.bytes(it) <= 0 })
            try {
                val detail = store.api.details(listOf(song.id)).firstOrNull()
                if (detail != null) {
                    val raw = JSONObject(song.raw.toString())
                    listOf("l", "m", "h", "sq", "hr").forEach {
                        if (detail.raw.has(it)) raw.put(it, detail.raw.get(it))
                    }
                    enriched = Song(raw)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        reading = false
    }
    val preferred =
        store.string(
            if (song == null) "quality" else "downloadQuality",
            store.string("quality", "standard"),
        )
    OriginalBottomSheet(onDismissRequest = onClose, maxHeightFraction = 0.75f) {
        Column(
            Modifier.heightIn(
                    max =
                        with(LocalDensity.current) {
                            androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
                                .height
                                .toDp() * .75f
                        }
                )
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(top = 8.dp, bottom = 16.dp)
        ) {
            Text(
                if (song == null) "播放音质" else "下载音质",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            qualities.forEachIndexed { i, q ->
                if (song == null)
                    ChoiceRow(qualityNames[i], selected = q == preferred) { onSelect(q) }
                else
                    OriginalListItem(
                        verticalPadding = if (song != null) 0.dp else 3.dp,
                        headlineContent = {
                            Text(
                                qualityNames[i],
                                style =
                                    if (song != null) MaterialTheme.typography.titleMedium
                                    else LocalTextStyle.current,
                            )
                        },
                        supportingContent =
                            if (song != null && q == preferred) {
                                { Text("默认下载音质", style = MaterialTheme.typography.bodyMedium) }
                            } else null,
                        leadingContent = {
                            Icon(
                                if (q == preferred) Icons.Rounded.RadioButtonChecked
                                else Icons.Rounded.RadioButtonUnchecked,
                                null,
                            )
                        },
                        trailingContent =
                            if (song != null) {
                                {
                                    Text(
                                        enriched
                                            ?.bytes(q)
                                            ?.takeIf { it > 0 }
                                            ?.let { downloadSize(it) }
                                            ?: if (reading) "读取中…" else "大小未知"
                                    )
                                }
                            } else null,
                        modifier = Modifier.musicClickable { onSelect(q) },
                    )
            }
            Text(
                if (song == null) "从下次加载生效；当前歌曲保留现有音质，权限不足时自动降级。"
                else "本次选择不会更改默认设置。大小为接口提供的版本信息，实际可下载音质由账号权限决定。",
                Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
            )
        }
    }
}

@Composable
fun MiniPlayer(
    player: PlaybackService,
    onOpen: () -> Unit,
    dismissed: Boolean,
    onDismiss: () -> Unit,
    onRestore: () -> Unit,
) {
    val song = player.current ?: return
    val musicStore=LocalMusic.current
    val dark=MaterialTheme.colorScheme.background.luminance()<.5f
    val glassEnabled=musicStore.bool("liquidGlass")&&!LocalPlayerOpen.current
    val glassText=if(glassEnabled)miniPlayerGlassTextColor(dark)else MaterialTheme.colorScheme.onSurface
    val glassSecondary=if(glassEnabled)glassText.copy(alpha=.9f)else MaterialTheme.colorScheme.onSurfaceVariant
    val reportBounds = LocalMiniBounds.current
    val active = LocalPageActive.current
    val screenHeight=LocalConfiguration.current.screenHeightDp.dp
    var showInlineQueue by remember { mutableStateOf(false) }
    BackHandler(showInlineQueue) { showInlineQueue=false }
    var target by remember(song.id, player.index) { mutableIntStateOf(-1) }
    val scope=rememberCoroutineScope()
    var dismissDrag by remember { mutableFloatStateOf(0f) }
    var restoreJob by remember { mutableStateOf<Job?>(null) }
    fun springBack(){restoreJob?.cancel();restoreJob=scope.launch{Animatable(dismissDrag).animateTo(0f,tween(160)){dismissDrag=value}}}
    val dismissGesture=Modifier.pointerInput(Unit){
        val touchSlop=7.dp.toPx();val threshold=14.dp.toPx();val minimumFling=550.dp.toPx();val barHeight=74.dp.toPx()
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            if(down.position.y<size.height-barHeight){do{val event=awaitPointerEvent(PointerEventPass.Initial)}while(event.changes.any{it.pressed});return@awaitEachGesture}
            val tracker=VelocityTracker().apply{addPosition(down.uptimeMillis,down.position)}
            var vertical=false;var horizontal=false;var completed=false
            do{
                val event=awaitPointerEvent(PointerEventPass.Initial);val change=event.changes.firstOrNull{it.id==down.id}?:break
                tracker.addPosition(change.uptimeMillis,change.position)
                val dx=change.position.x-down.position.x;val dy=change.position.y-down.position.y
                if(!vertical&&!horizontal)when{
                    dy>touchSlop&&dy>kotlin.math.abs(dx)*1.05f->{vertical=true;restoreJob?.cancel()}
                    kotlin.math.abs(dx)>touchSlop&&kotlin.math.abs(dx)>kotlin.math.abs(dy)*1.45f->horizontal=true
                }
                if(vertical){dismissDrag=(dy.coerceAtLeast(0f)*.65f).coerceAtMost(44.dp.toPx());change.consume()}
                if(!change.pressed){completed=true
                    val dismiss=vertical&&dy>0&&dy>kotlin.math.abs(dx)*1.05f&&(dy>=threshold||dy>=threshold*.55f&&tracker.calculateVelocity().y>=minimumFling)
                    if(dismiss){showInlineQueue=false;dismissDrag=0f;onDismiss()}else if(dismissDrag>0f)springBack()
                    break
                }
            }while(true)
            if(!completed&&vertical&&dismissDrag>0f)springBack()
        }
    }
    Box(Modifier.fillMaxWidth().then(dismissGesture)) { Surface(
        color = if(glassEnabled)Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = glassText,
        shadowElevation = if(glassEnabled)5.dp else 0.dp,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 6.dp)
                .graphicsLayer { translationY=dismissDrag }
                .onGloballyPositioned { if (active) reportBounds(it.boundsInRoot()) },
    ) {
        Box {
        if(glassEnabled)MiniPlayerGlassBackground(Modifier.matchParentSize(),musicStore.bool("translucentNavigationGlass",false))
        Column {
            AnimatedVisibility(showInlineQueue) {
                val height=minOf(42.dp+52.dp*player.queue.size.coerceIn(0,50),(screenHeight*.5f-86.dp).coerceAtLeast(42.dp))
                Column(Modifier.fillMaxWidth().height(height)) {
                    Row(Modifier.fillMaxWidth().height(42.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
                        Text("播放队列 · ${player.queue.size}首",style=MaterialTheme.typography.labelMedium,color=glassSecondary)
                        Spacer(Modifier.weight(1f));IconButton(onClick={showInlineQueue=false},modifier=Modifier.size(36.dp)){Icon(Icons.Rounded.Close,"收起播放队列",Modifier.size(18.dp))}
                    }
                    HorizontalDivider(thickness=.5.dp,color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.35f))
                    LazyColumn(Modifier.fillMaxWidth().weight(1f),state=rememberLazyListState(player.index.coerceAtLeast(0))) {
                        itemsIndexed(player.queue,key={index,item->"${item.id}-$index"}){index,item->
                            Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(13.dp))
                                .background(if(index==player.index)MaterialTheme.colorScheme.primary.copy(alpha=.08f) else Color.Transparent)
                                .musicClickable { showInlineQueue=false;player.select(index) }.padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
                                Cover(item.cover,34.dp);Spacer(Modifier.width(9.dp));Column(Modifier.weight(1f)){
                                    Text(item.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall,fontWeight=if(index==player.index)FontWeight.SemiBold else FontWeight.Medium)
                                    Text(item.artist,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall,color=glassSecondary)
                                }
                                if(index==player.index)Icon(Icons.Rounded.GraphicEq,"正在播放",Modifier.size(17.dp),tint=MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            if(dismissed){
                Row(Modifier.fillMaxWidth().height(66.dp).musicClickable(onClick=onRestore).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
                    Icon(Icons.Rounded.MusicNote,"恢复播放器",Modifier.size(24.dp),tint=MaterialTheme.colorScheme.primary);Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)){Text("音乐仍在播放",style=MaterialTheme.typography.titleSmall,maxLines=1);Text("点按恢复迷你播放器",style=MaterialTheme.typography.bodySmall,color=glassSecondary,maxLines=1)}
                    Icon(Icons.Rounded.KeyboardArrowUp,"恢复播放器")
                }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                SwipePanels(
                    key = Pair(song.id, player.index),
                    neighbor = { step ->
                        if (player.queue.size < 2) false
                        else {
                            target =
                                if (step == 1) player.targetNext()
                                else (player.index - 1 + player.queue.size) % player.queue.size
                            true
                        }
                    },
                    onCommit = { if (target in player.queue.indices) player.select(target) },
                    modifier = Modifier.weight(1f).height(66.dp),
                ) { step ->
                    val value = if (step == 0) song else player.queue.getOrNull(target) ?: song
                    Row(
                        Modifier.fillMaxSize().musicClickable(onClick = onOpen).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (step == 0)
                            AnimatedVisibility(
                                !LocalPlayerOpen.current,
                                enter = EnterTransition.None,
                                exit = ExitTransition.None,
                            ) {
                                CompositionLocalProvider(LocalPlayerVisibility provides this) {
                                    Cover(value.cover, 42.dp, heroKey = value.id)
                                }
                            }
                        else Cover(value.cover, 42.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            if (step == 0)
                                AnimatedVisibility(
                                    !LocalPlayerOpen.current,
                                    enter = EnterTransition.None,
                                    exit = ExitTransition.None,
                                ) {
                                    CompositionLocalProvider(LocalPlayerVisibility provides this) {
                                        PlayerTitle(value, false)
                                    }
                                }
                            else
                                Text(
                                    value.name,
                                    style =
                                        MaterialTheme.typography.titleSmall.copy(
                                            color = glassSecondary
                                        ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            if (step == 0) MiniLyric(player, value)
                            else
                                Text(
                                    "前奏",
                                    style =
                                        MaterialTheme.typography.bodySmall.copy(
                                        color = glassSecondary
                                        ),
                                    maxLines = 1,
                                )
                        }
                    }
                }
                ActionIcon(
                    if (player.playing) "暂停" else "播放",
                    if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                ) {
                    player.toggle()
                }
                ActionIcon("播放队列", Icons.Rounded.QueueMusic) { showInlineQueue = !showInlineQueue }
                Spacer(Modifier.width(4.dp))
            }
        }
        }
    }
    }
}

@Composable
fun MiniLyric(player: PlaybackService, song: Song) {
    LyricWheel(player, song, true)
}

@Composable
fun PlayerScreen(player: PlaybackService, onClose: () -> Unit) {
    val store = LocalMusic.current
    val song = player.current
    var lyricsOpen by remember { mutableStateOf(false) }
    var actions by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(false) }
    BackHandler { if (lyricsOpen) lyricsOpen = false else onClose() }
    val scheme = artworkColors(song?.cover.orEmpty())
    val pureBlack = scheme.surface == androidx.compose.ui.graphics.Color.Black
    val top =
        if (pureBlack) scheme.surface
        else scheme.primaryContainer.copy(alpha = .42f).compositeOver(scheme.surface)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalContentColor provides scheme.onSurfaceVariant,
            LocalTextStyle provides MaterialTheme.typography.bodyMedium,
        ) {
            Box(
                Modifier.fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(top, scheme.surface)
                        )
                    )
            ) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (song == null) {
                        Box(
                            Modifier.fillMaxSize(),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            EmptyPanel("选择一首歌曲开始聆听")
                        }
                        return@Column
                    }
                    val reveal = LocalPlayerReveal.current
                    val detailsAlpha =
                        if (LocalPlayerOpen.current) ((reveal - .55f) / .45f).coerceIn(0f, 1f)
                        else ((reveal - .67f) / .33f).coerceIn(0f, 1f)
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(start = 24.dp, top = 28.dp, end = 24.dp, bottom = 12.dp)
                    ) {
                        PlayerTitle(song, true)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            song.artist,
                            modifier = Modifier.graphicsLayer { alpha = detailsAlpha },
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BoxWithConstraints(Modifier.weight(1f).padding(horizontal = 24.dp)) {
                        val controlHeight = maxHeight * .55f
                        val controls: @Composable () -> Unit = {
                            Box(Modifier.graphicsLayer { alpha = detailsAlpha }) {
                                PlayerControls(
                                    player,
                                    lyricsOpen,
                                    { queue = true },
                                    { lyricsOpen = !lyricsOpen },
                                    { actions = true },
                                )
                            }
                        }
                        if (maxWidth + 48.dp >= 600.dp)
                            Row(
                                Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.spacedBy(32.dp),
                            ) {
                                Box(Modifier.weight(.44f).fillMaxHeight()) {
                                    PlayerArtwork(player, lyricsOpen, { lyricsOpen = it })
                                }
                                Column(
                                    Modifier.weight(.56f).fillMaxHeight(),
                                    verticalArrangement = Arrangement.Bottom,
                                ) {
                                    Column(
                                        Modifier.verticalScroll(rememberScrollState())
                                            .padding(bottom = 12.dp)
                                    ) {
                                        controls()
                                    }
                                }
                            }
                        else
                            Column(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f)) {
                                    PlayerArtwork(player, lyricsOpen, { lyricsOpen = it })
                                }
                                Spacer(Modifier.height(12.dp))
                                Column(
                                    Modifier.heightIn(max = controlHeight)
                                        .verticalScroll(rememberScrollState())
                                        .padding(bottom = 12.dp)
                                ) {
                                    controls()
                                }
                            }
                    }
                }
                if (actions && song != null)
                    SongActions(
                        song,
                        onQuality = {
                            actions = false
                            quality = true
                        },
                        onSpeed = {
                            actions = false
                            speed = true
                        },
                    ) {
                        actions = false
                    }
                if (quality)
                    QualityDialog(onClose = { quality = false }) { q ->
                        store.set("quality", q)
                        quality = false
                    }
                if (speed) PlaybackSpeedSheet(player) { speed=false }
                if (queue) QueueSheet(player) { queue = false }
            }
        }
    }
}

@Composable
private fun PlaybackSpeedSheet(player: PlaybackService, onClose: () -> Unit) {
    OriginalBottomSheet(onDismissRequest=onClose,maxHeightFraction=.5f) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Text("播放速度",Modifier.padding(start=20.dp,top=14.dp,bottom=8.dp),style=MaterialTheme.typography.titleLarge)
            listOf(.5f,.75f,1f,1.25f,1.5f,2f).forEach { value ->
                ChoiceRow("${value}×",selected=player.speed==value){player.updateSpeed(value);onClose()}
            }
        }
    }
}

@Composable
fun QueueSheet(player: PlaybackService, onClose: () -> Unit) {
    OriginalBottomSheet(onDismissRequest = onClose, maxHeightFraction = 0.65f) {
        Column(
            Modifier.height(
                    with(LocalDensity.current) {
                        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
                            .toDp() * .65f
                    }
                )
                .navigationBarsPadding()
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("播放队列 · ${player.queue.size}", style = MaterialTheme.typography.titleLarge)
                ActionIcon("停止播放", Icons.Rounded.Stop) { player.stopPlayback() }
            }
            LazyColumn {
                itemsIndexed(player.queue, key = { i, s -> "${s.id}-$i" }) { i, s ->
                    OriginalListItem(
                        headlineContent = {
                            Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        leadingContent = { Cover(s.cover) },
                        trailingContent = {
                            ActionIcon("移出队列", Icons.Rounded.Close) { player.remove(i) }
                        },
                        colors =
                            ListItemDefaults.colors(
                                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                                headlineColor =
                                    if (i == player.index) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                supportingColor =
                                    if (i == player.index) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        modifier = Modifier.musicClickable { player.select(i) },
                    )
                }
            }
        }
    }
}

@Composable
fun PlayerArtwork(player: PlaybackService, lyricsOpen: Boolean, onLyrics: (Boolean) -> Unit) {
    val song = player.current ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelHeight = maxHeight
        val lyricHeight = with(LocalDensity.current) { 16.sp.toDp() * 6 }
        val coverSize =
            minOf(maxWidth, (maxHeight - lyricHeight - 32.dp).coerceAtLeast(100.dp))
                .coerceIn(100.dp, 400.dp)
        RetainedPlayerPanes(
            value = Pair(song.id, lyricsOpen),
            neighbor = { step -> step == if (lyricsOpen) -1 else 1 },
            change = { onLyrics(!lyricsOpen) },
            modifier = Modifier.fillMaxSize(),
            retainedPane = if (lyricsOpen) 1 else 0,
        ) { step ->
            val showLyrics = if (step == 0) lyricsOpen else !lyricsOpen
            if (showLyrics) FullLyrics(player, song, preview = step != 0)
            else
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.fillMaxWidth()
                            .heightIn(max = panelHeight)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Cover(
                            song.cover,
                            coverSize,
                            Modifier.musicClickable { onLyrics(true) },
                            heroKey = if (step == 0) song.id else null,
                            radius = 28.dp,
                        )
                        Spacer(Modifier.height(20.dp))
                        Box(
                            Modifier.fillMaxWidth().height(lyricHeight).musicClickable {
                                onLyrics(true)
                            }
                        ) {
                            ThreeLyrics(player, song)
                        }
                    }
                }
        }
    }
}

@Composable
fun ThreeLyrics(player: PlaybackService, song: Song) {
    LyricWheel(player, song, false)
}

@Composable
fun FullLyrics(player: PlaybackService, song: Song, preview: Boolean = false) {
    val store = LocalMusic.current
    var retry by remember(song.id) { mutableIntStateOf(0) }
    val request = remember(song.id, retry) { store.lyrics(song, retry > 0) }
    var lines by remember(request) { mutableStateOf(store.cachedLyrics(song.id).orEmpty()) }
    var error by remember(request) { mutableStateOf("") }
    LaunchedEffect(request) {
        try {
            lines = request.await()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = errorText(e)
        }
    }
    if (lines.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!request.isCompleted) CircularProgressIndicator()
            else if (error.isNotEmpty()) ErrorOrEmpty(error) { retry++ }
            else EmptyPanel("这首歌暂时没有同步歌词", Icons.Outlined.Lyrics)
        }
        return
    }
    key(song.id, lines) { LyricRows(player, lines, store.lyricsSettings(), preview) }
}

@Composable
fun PlayerControls(
    player: PlaybackService,
    lyricsOpen: Boolean,
    onQueue: () -> Unit,
    onLyrics: () -> Unit,
    onActions: () -> Unit,
) {
    val store = LocalMusic.current
    val song = player.current
    Column(Modifier.fillMaxWidth()) {
        if (player.error.isNotEmpty())
            Surface(
                modifier = Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    Modifier.padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        player.error,
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    FeedbackTextButton(onClick = { player.select(player.index, player.position) }) {
                        Text("重试")
                    }
                }
            }
        PlaybackProgress(player)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionIcon(
                if (player.shuffle) "关闭随机播放" else "随机播放",
                Icons.Rounded.Shuffle,
                selected = player.shuffle,
            ) {
                player.updateShuffle(!player.shuffle)
            }
            ActionIcon("上一首", Icons.Rounded.SkipPrevious, size = 32.dp) { player.previous() }
            FeedbackFilledIconButton(
                onClick = { player.toggle() },
                modifier = Modifier.size(64.dp),
                shape = RoundedCornerShape(20.dp),
            ) {
                if (player.loading)
                    CircularProgressIndicator(
                        Modifier.size(28.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                else
                    Icon(
                        if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (player.playing) "暂停" else "播放",
                        Modifier.size(36.dp),
                    )
            }
            ActionIcon("下一首", Icons.Rounded.SkipNext, size = 32.dp) { player.next() }
            ActionIcon(
                listOf("顺序播放", "单曲循环", "列表循环")[player.repeat],
                if (player.repeat == 1) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                selected = player.repeat != 0,
            ) {
                player.updateRepeat(
                    when (player.repeat) {
                        0 -> 2
                        2 -> 1
                        else -> 0
                    }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                ActionIcon(
                    if (lyricsOpen) "显示封面" else "同步歌词",
                    if (lyricsOpen) Icons.Rounded.Lyrics else Icons.Outlined.Lyrics,
                    song != null,
                    selected = lyricsOpen,
                    onClick = onLyrics,
                )
            }
            val navigate = LocalNavigate.current
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                ActionIcon("歌曲评论", Icons.Rounded.ChatBubbleOutline, song != null) {
                    if (song != null) navigate(Route("comments", "歌曲评论", song.id))
                }
            }
            var download by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                DownloadButton(player) { download = true }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                ActionIcon("播放队列", Icons.Rounded.QueueMusic, onClick = onQueue)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                ActionIcon("歌曲操作", Icons.Rounded.MoreHoriz, song != null, onClick = onActions)
            }
            if (download && song != null)
                QualityDialog(song, { download = false }) {
                    download = false
                    store.downloads.save(song, it)
                }
        }
    }
}

fun timeLabel(value: Long) =
    "%d:%02d".format(value.coerceAtLeast(0) / 60000, value.coerceAtLeast(0) / 1000 % 60)

fun downloadSize(bytes: Long) = "%.1f MB".format(bytes / 1048576.0)

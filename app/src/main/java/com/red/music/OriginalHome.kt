@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.red.music

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import dev.chengeeker.refresh.ReadingRefresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun SectionCard(
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(24.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(shape = shape, color = MaterialTheme.colorScheme.settingsCardColor()) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun SectionHeading(title: String) {
    Text(
        title,
        Modifier.padding(start = 16.dp, bottom = 12.dp),
        style =
            MaterialTheme.typography.titleSmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun PreferenceRow(title: String, subtitle: String = "", icon: ImageVector, onClick: () -> Unit) {
    OriginalListItem(
        verticalPadding = 0.dp,
        minLeadingWidth = 24.dp,
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        supportingContent =
            subtitle
                .takeIf { it.isNotEmpty() }
                ?.let {
                    {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
        leadingContent = { Icon(icon, null) },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
        colors =
            ListItemDefaults.colors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent
            ),
        modifier = Modifier.musicClickable(onClick = onClick),
    )
}

@Composable
fun SectionDivider(
    start: androidx.compose.ui.unit.Dp = 56.dp,
    end: androidx.compose.ui.unit.Dp = 0.dp,
) {
    HorizontalDivider(
        Modifier.padding(start = start, end = end).height(1.dp),
        thickness = .5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .3f),
    )
}

@Composable
fun Discover() {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var personal by remember { mutableStateOf(emptyList<JSONObject>()) }
    var daily by remember { mutableStateOf(emptyList<Song>()) }
    var error by remember { mutableStateOf("") }
    var personalError by remember { mutableStateOf("") }
    var dailyError by remember { mutableStateOf("") }
    var dailyLoading by remember { mutableStateOf(false) }
    var personalLoading by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) {
        loading = true
        error = ""
        try {
            rows = store.api.featured()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = errorText(e)
        }
        loading = false
    }
    LaunchedEffect(retry, store.session?.id) {
        personal = emptyList()
        personalError = ""
        personalLoading = store.session != null
        if (store.session != null)
            try {
                personal = store.api.recommended()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                personalError = errorText(e)
            }
        personalLoading = false
    }
    LaunchedEffect(retry, store.session?.id) {
        daily = emptyList()
        dailyError = ""
        dailyLoading = store.session != null
        if (store.session != null)
            try {
                daily = store.api.daily()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                dailyError = errorText(e)
            }
        dailyLoading = false
    }
    val listState = rememberLucentListState()
    val refreshing = loading || personalLoading || dailyLoading
    val active = LocalPageActive.current
    ReadingRefresh(
        isRefreshing = refreshing,
        onRefresh = musicClick { retry++ },
        modifier = Modifier.fillMaxSize(),
        topInset = LocalTopSpace.current,
        failed = error.isNotEmpty() || personalError.isNotEmpty() || dailyError.isNotEmpty(),
        enabled = active && !refreshing,
        resetKey = active to store.session?.id,
    ) {
        BoxWithConstraints {
            val columns = ((maxWidth.value - 32) / 170).toInt().coerceIn(2, 6)
            val coverSize = (maxWidth - 32.dp - 12.dp * (columns - 1)) / columns
            LazyColumn(
                modifier = Modifier.smoothFeedTail(listState),
                state = listState,
                contentPadding =
                    PaddingValues(top = LocalTopSpace.current, bottom = LocalBottomSpace.current),
            ) {
                item {
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp)
                    ) {
                        Text(
                            "今天，听点什么",
                            style = MaterialTheme.typography.headlineMedium,
                            color =
                                if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color.White
                                else Color.Black,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            store.session?.let { "${it.name}，欢迎回来" } ?: "发现喜欢的旋律",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(24.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            listOf(
                                    Triple("每日推荐", "daily", Icons.Rounded.Today),
                                    Triple("个性电台", "fm", Icons.Rounded.Radio),
                                    Triple("排行榜", "charts", Icons.Rounded.BarChart),
                                )
                                .forEach { (label, type, icon) ->
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor =
                                            MaterialTheme.colorScheme.onSecondaryContainer,
                                        onClick =
                                            musicClick {
                                                navigate(
                                                    if (type != "charts" && store.session == null)
                                                        Route("login", "登录")
                                                    else Route(type, label)
                                                )
                                            },
                                    ) {
                                        Column(
                                            Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Icon(icon, null, Modifier.size(24.dp))
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                        }
                        if (store.session == null) {
                            Spacer(Modifier.height(20.dp))
                            FeedbackTextButton(onClick = { navigate(Route("login", "登录")) }) {
                                Icon(Icons.Rounded.PersonOutline, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("登录，找回你的音乐")
                            }
                        }
                    }
                }
                if (store.session != null) {
                    if (dailyLoading)
                        item {
                            Box(
                                Modifier.fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    else if (dailyError.isNotEmpty()) item { ErrorOrEmpty(dailyError) { retry++ } }
                    else {
                        item {
                            Row(
                                Modifier.padding(
                                    start = 20.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = 8.dp,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "为你推荐",
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                ActionIcon("播放为你推荐", Icons.Rounded.PlayCircleOutline) {
                                    store.player?.play(daily)
                                }
                            }
                        }
                        itemsIndexed(daily.take(5), key = { _, s -> s.id }) { i, s ->
                            SongRow(s, daily, i)
                        }
                        item {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                FeedbackTextButton(onClick = { navigate(Route("daily", "为你推荐")) }) {
                                    Text("查看全部")
                                }
                            }
                        }
                    }
                    run {
                        item {
                            Text(
                                "为你推荐",
                                Modifier.padding(start = 20.dp, top = 20.dp, bottom = 16.dp),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        if (personalLoading)
                            item {
                                Box(
                                    Modifier.fillMaxWidth().padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator()
                                }
                            }
                        else if (personalError.isNotEmpty())
                            item { ErrorOrEmpty(personalError) { retry++ } }
                        else if (personal.isEmpty()) item { EmptyPanel("云音乐暂未返回个性化歌单") }
                        else
                            itemsIndexed(personal.chunked(columns)) { i, row ->
                                PlaylistGridRow(
                                    row,
                                    columns,
                                    coverSize,
                                    if (i == (personal.size - 1) / columns) 0.dp else 16.dp,
                                )
                            }
                    }
                }
                item {
                    Text(
                        "推荐歌单",
                        Modifier.padding(start = 20.dp, top = 24.dp, bottom = 16.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                if (loading && rows.isEmpty())
                    item {
                        Box(
                            Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                if (!loading && rows.isEmpty()) item { ErrorOrEmpty(error, "暂时没有推荐歌单") { retry++ } }
                itemsIndexed(rows.chunked(columns)) { i, row ->
                    PlaylistGridRow(
                        row,
                        columns,
                        coverSize,
                        if (i == (rows.size - 1) / columns) 0.dp else 16.dp,
                    )
                }
                item { Spacer(Modifier.height(32.dp)) }
            }
        }
    }
}

@Composable
fun PlaylistGridRow(
    row: List<JSONObject>,
    columns: Int,
    size: androidx.compose.ui.unit.Dp,
    bottomPadding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val navigate = LocalNavigate.current
    Row(
        Modifier.padding(horizontal = 16.dp).padding(bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        row.forEach { entry ->
            Column(
                Modifier.width(size)
                    .height(
                        size +
                            with(androidx.compose.ui.platform.LocalDensity.current) {
                                16.sp.toDp() * 3
                            } +
                            8.dp
                    )
                    .musicClickable {
                        navigate(
                            Route(
                                "playlist",
                                entry.str("name"),
                                entry.optLong("id"),
                                entry.toString(),
                            )
                        )
                    }
            ) {
                Cover(coverUrl(entry.str("picUrl", "coverImgUrl")), size, radius = 18.dp)
                Text(
                    entry.str("name"),
                    Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp),
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun Library() {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    var rows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var saved by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var create by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val active = LocalPageActive.current
    LaunchedEffect(store.session?.id, retry, active) {
        if (!active) return@LaunchedEffect
        if (store.session == null) {
            rows = emptyList()
            return@LaunchedEffect
        }
        loading = true
        error = ""
        try {
            rows = store.api.userPlaylists()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = errorText(e)
        }
        loading = false
    }
    ReadingRefresh(
        isRefreshing = loading,
        onRefresh = musicClick { retry++ },
        modifier = Modifier.fillMaxSize(),
        topInset = LocalTopSpace.current,
        failed = error.isNotEmpty(),
        enabled = active && store.session != null && !loading && !creating,
        resetKey = Triple(active, store.session?.id, saved),
    ) {
        LazyColumn(
            contentPadding =
                PaddingValues(top = LocalTopSpace.current, bottom = LocalBottomSpace.current)
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                    SectionCard {
                        OriginalListItem(
                            verticalPadding = 0.dp,
                            headlineContent = {
                                Text(
                                    store.session?.name ?: "登录 云音乐",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            },
                            supportingContent = {
                                Text(
                                    store.session?.let { "账号 · ${it.id}" } ?: "同步歌单与收藏",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            leadingContent = {
                                val avatar = store.session?.raw?.str("avatarUrl").orEmpty()
                                if (avatar.isNotEmpty()) Cover(avatar, 48.dp, radius = 24.dp)
                                else Icon(Icons.Outlined.AccountCircle, null, Modifier.size(40.dp))
                            },
                            trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
                            colors =
                                ListItemDefaults.colors(
                                    containerColor = androidx.compose.ui.graphics.Color.Transparent
                                ),
                            modifier =
                                Modifier.musicClickable {
                                    if (store.session == null) navigate(Route("login", "登录"))
                                    else
                                        store.launch {
                                            store.refreshSession()
                                            store.message = "账号状态已更新"
                                        }
                                },
                        )
                    }
                    if (store.restoreError.isNotEmpty())
                        Text(
                            store.restoreError,
                            Modifier.padding(top = 12.dp),
                            color = MaterialTheme.colorScheme.error,
                        )
                    Spacer(Modifier.height(24.dp))
                    SectionCard {
                        PreferenceRow("下载歌曲", icon = Icons.Outlined.Download) {
                            navigate(Route("downloads", "下载歌曲"))
                        }
                        SectionDivider()
                        PreferenceRow("最近播放", icon = Icons.Rounded.History) {
                            navigate(Route("history", "最近播放"))
                        }
                        SectionDivider()
                        if (store.session != null) {
                            PreferenceRow("我喜欢的音乐", icon = Icons.Rounded.FavoriteBorder) {
                                navigate(Route("liked", "我喜欢的音乐"))
                            }
                            SectionDivider()
                            PreferenceRow("收藏专辑", icon = Icons.Outlined.Album) {
                                navigate(Route("likedAlbums", "收藏专辑"))
                            }
                            SectionDivider()
                        }
                        PreferenceRow("设置", icon = Icons.Outlined.Settings) {
                            navigate(Route("settings", "设置"))
                        }
                    }
                    if (store.session != null) {
                        Spacer(Modifier.height(28.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FlowRow(
                                Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OriginalChoiceChip(
                                    !saved,
                                    { saved = false },
                                    label = { Text("自建歌单") },
                                )
                                OriginalChoiceChip(
                                    saved,
                                    { saved = true },
                                    label = { Text("收藏歌单") },
                                )
                            }
                            ActionIcon("创建歌单", Icons.Rounded.Add, !creating) { create = true }
                        }
                    }
                }
            }
            val visible =
                rows.filter {
                    if (saved)
                        it.optBoolean("subscribed") &&
                            it.obj("creator").optLong("userId") != store.session?.id
                    else it.obj("creator").optLong("userId") == store.session?.id
                }
            items(visible, key = { it.optLong("id") }) { EntityRow(it, "playlist") }
            if (store.session != null && (error.isNotEmpty() || visible.isEmpty() && !loading))
                item { ErrorOrEmpty(error, "这里还没有歌单") { retry++ } }
        }
    }
    if (create)
        TextInputDialog("创建歌单", onClose = { create = false }) { name ->
            create = false
            creating = true
            scope.launch {
                try {
                    store.api.create(name)
                    saved = false
                    retry++
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    store.showError(e)
                } finally {
                    creating = false
                }
            }
        }
}

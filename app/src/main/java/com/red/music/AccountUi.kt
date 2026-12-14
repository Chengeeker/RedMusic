@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.red.music

import dev.chengeeker.refresh.ReadingRefresh

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun LoginScreen() {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    var refresh by remember { mutableIntStateOf(0) }
    val active = LocalPageActive.current
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = LocalTopSpace.current)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                androidx.compose.ui.res.painterResource(R.drawable.ic_launcher),
                null,
                Modifier.size(88.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "让喜欢的音乐继续",
                style = MaterialTheme.typography.headlineSmall,
                color =
                    if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color.White
                    else Color.Black,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "登录后同步歌单、喜欢与每日推荐",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            FeedbackFilledTonalButton(
                contentPadding =
                    PaddingValues(start = 16.dp, top = 8.dp, end = 24.dp, bottom = 8.dp),
                onClick = { navigate(Route("webLogin", "官网登录")) },
            ) {
                Icon(Icons.Rounded.Language, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("官网登录 / 导入 Cookie")
            }
            Spacer(Modifier.height(28.dp))
            if (active) key(refresh) { QrLogin(onRefresh = { refresh++ }) }
            Spacer(Modifier.height(12.dp))
            Text(
                "用官方应用扫描二维码并确认。同一台手机可以使用上方的官网登录。登录凭据加密保存在本机。",
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style =
                    MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
            )
        }
    }
}

@Composable
fun QrLogin(onRefresh: () -> Unit) {
    val store = LocalMusic.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val epoch = remember { store.beginLogin() }
    DisposableEffect(epoch) { onDispose { store.cancelLogin(epoch) } }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("正在获取二维码…") }
    var qrError by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(epoch) {
        try {
            val cookies = JSONObject()
            val key =
                store.api
                    .request(
                        "/api/login/qrcode/unikey",
                        json("type" to 3),
                        true,
                        loginCookies = cookies,
                    )
                    .str("unikey")
            if (key.isBlank()) throw MusicError("未能生成二维码，请刷新")
            bitmap =
                withContext(Dispatchers.Default) {
                    val matrix =
                        MultiFormatWriter()
                            .encode(
                                "https://music.163.com/login?codekey=${Uri.encode(key)}",
                                BarcodeFormat.QR_CODE,
                                640,
                                640,
                                mapOf(com.google.zxing.EncodeHintType.MARGIN to 0),
                            )
                    Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).apply {
                        setPixels(
                            IntArray(640 * 640) {
                                if (matrix[it % 640, it / 640]) android.graphics.Color.BLACK
                                else android.graphics.Color.WHITE
                            },
                            0,
                            640,
                            0,
                            0,
                            640,
                            640,
                        )
                    }
                }
            loading = false
            status = "请使用官方应用扫码"
            val deadline = System.currentTimeMillis() + 300000
            while (isActive && epoch == store.authEpoch && System.currentTimeMillis() < deadline) {
                delay(2000)
                if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                    continue
                when (
                    store.api
                        .request(
                            "/api/login/qrcode/client/login",
                            json("key" to key, "type" to 3),
                            true,
                            loginCookies = cookies,
                            check = false,
                        )
                        .optInt("code")
                ) {
                    800 -> {
                        status = "二维码已过期，请刷新"
                        return@LaunchedEffect
                    }
                    801 -> status = "请使用官方应用扫码"
                    802 -> status = "已扫码，请在官方应用确认"
                    803 -> {
                        store.commitLogin(store.api.profile(cookies), epoch)
                        return@LaunchedEffect
                    }
                    else -> throw MusicError("登录暂时不可用，请刷新或使用网页登录")
                }
            }
            status = "二维码已过期，请刷新"
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            qrError = errorText(e)
            if (bitmap == null) status = "二维码未加载"
        } finally {
            loading = false
        }
    }
    Box(
        Modifier.size(264.dp)
            .background(
                androidx.compose.ui.graphics.Color.White,
                androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) CircularProgressIndicator()
        else
            bitmap?.let { Image(it.asImageBitmap(), "账号登录二维码", Modifier.fillMaxSize()) }
                ?: Icon(
                    Icons.Rounded.QrCode2,
                    null,
                    Modifier.size(120.dp),
                    tint = androidx.compose.ui.graphics.Color.Black,
                )
    }
    Spacer(Modifier.height(20.dp))
    Text(
        status,
        Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
    Spacer(Modifier.height(12.dp))
    if (qrError.isNotEmpty()) {
        Text(
            qrError,
            color = MaterialTheme.colorScheme.error,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
    }
    FeedbackTextButton(enabled = !loading, onClick = onRefresh) {
        Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("刷新二维码")
    }
}

@Composable
fun WebLogin() {
    val store = LocalMusic.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val epoch = remember { store.beginLogin() }
    var busy by remember { mutableStateOf(false) }
    var cookieDialog by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(epoch) { onDispose { store.cancelLogin(epoch) } }
    val web =
        remember(attempt) {
            runCatching {
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = MusicApi.WEB_USER_AGENT
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        webViewClient =
                            object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ) = request.isForMainFrame && !trustedWeb(request.url.toString())

                                override fun onPageStarted(
                                    view: WebView,
                                    url: String,
                                    favicon: Bitmap?,
                                ) {
                                    loading = true
                                }

                                override fun onPageFinished(view: WebView, url: String) {
                                    loading = false
                                }

                                override fun onReceivedSslError(
                                    view: WebView,
                                    handler: SslErrorHandler,
                                    error: android.net.http.SslError,
                                ) {
                                    handler.cancel()
                                    loading = false
                                }
                            }
                        loadUrl("https://music.163.com/")
                    }
                }
                .getOrNull()
        }
    DisposableEffect(web) {
        onDispose {
            web?.stopLoading()
            web?.destroy()
        }
    }
    suspend fun check(raw: String, manual: Boolean) {
        if (busy) return
        busy = true
        try {
            store.importCookies(raw, epoch)
            error = ""
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (manual) error = errorText(e)
        } finally {
            busy = false
        }
    }
    LaunchedEffect(web) {
        var previous = ""
        while (isActive) {
            delay(2000)
            if (
                cookieDialog ||
                    busy ||
                    !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ||
                    !trustedWeb(web?.url.orEmpty())
            )
                continue
            val raw = CookieManager.getInstance().getCookie("https://music.163.com/").orEmpty()
            if (raw != previous && raw.contains("MUSIC_U=")) {
                previous = raw
                check(raw, false)
            }
        }
    }
    PageActions { ActionIcon("导入 Cookie", Icons.Rounded.Key, !busy) { cookieDialog = true } }
    Column(Modifier.fillMaxSize().padding(top = LocalTopSpace.current)) {
        if (loading && web != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (web == null)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Language, null, Modifier.size(64.dp))
            }
        else AndroidView(factory = { web }, Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(16.dp).imePadding()) {
            if (error.isNotEmpty())
                Text(
                    error,
                    Modifier.padding(bottom = 12.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FeedbackOutlinedButton(onClick = { if (web == null) attempt++ else web.reload() }) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("刷新")
                }
                FeedbackButton(
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            if (!trustedWeb(web?.url.orEmpty())) {
                                error = "请在官网完成登录，或导入 Cookie"
                                return@launch
                            }
                            check(
                                CookieManager.getInstance()
                                    .getCookie("https://music.163.com/")
                                    .orEmpty(),
                                true,
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (busy) "正在验证…" else "完成登录")
                }
            }
        }
    }
    if (cookieDialog)
        TextInputDialog("导入 Cookie", secret = true, onClose = { cookieDialog = false }) { raw ->
            cookieDialog = false
            scope.launch { check(raw, true) }
        }
}

@Composable
fun CommentsScreen(id: Long) {
    val store = LocalMusic.current
    var hot by remember { mutableStateOf(false) }
    var offset by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var page by remember { mutableStateOf(Page(emptyList(), 0, false)) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(id, hot, offset, retry) {
        loading = true
        error = ""
        try {
            val next = store.api.comments(id, offset, hot)
            val merged =
                ((if (offset == 0) emptyList() else page.entries) + next.entries).distinctBy {
                    it.optLong("commentId")
                }
            page =
                next.copy(
                    entries = merged,
                    more =
                        next.more &&
                            next.next > offset &&
                            (offset == 0 || merged.size > page.entries.size),
                )
            if (!hot) total = next.total
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            error = errorText(e)
        }
        loading = false
    }
    val active = LocalPageActive.current
    val state = rememberLucentListState()
    val nearEnd by remember {
        derivedStateOf {
            (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                state.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(active, nearEnd, loading, page.next) {
        if (active && nearEnd && !loading && page.more && error.isEmpty()) offset = page.next
    }
    LazyColumn(
        modifier = Modifier.smoothFeedTail(state),
        state = state,
        contentPadding =
            PaddingValues(top = LocalTopSpace.current, bottom = LocalBottomSpace.current),
    ) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text(
                    store.player?.queue?.firstOrNull { it.id == id }?.name.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    color =
                        if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color.White
                        else Color.Black,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OriginalChoiceChip(
                        !hot,
                        {
                            if (hot) {
                                hot = false
                                offset = 0
                                page = Page(emptyList(), 0, false)
                            }
                        },
                        label = { Text("最新评论 · $total") },
                    )
                    OriginalChoiceChip(
                        hot,
                        {
                            if (!hot) {
                                hot = true
                                offset = 0
                                page = Page(emptyList(), 0, false)
                            }
                        },
                        label = { Text("热门评论") },
                    )
                }
            }
        }
        items(page.entries, key = { it.optLong("commentId") }) { row ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Cover(coverUrl(row.obj("user").str("avatarUrl")), 36.dp, radius = 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        row.obj("user").str("nickname"),
                        style =
                            MaterialTheme.typography.titleSmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(row.str("content"))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${java.text.SimpleDateFormat("yyyy-M-d",java.util.Locale.getDefault()).format(java.util.Date(row.optLong("time")))} · ${row.optInt("likedCount")} 赞",
                        style =
                            MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                    )
                }
            }
        }
        if (loading)
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        if (error.isNotEmpty() || page.entries.isEmpty() && !loading)
            item { ErrorOrEmpty(error, "还没有评论") { retry++ } }
        if (page.more)
            item {
                FeedbackTextButton(
                    enabled = !loading,
                    onClick = { offset = page.next },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("加载更多评论")
                }
            }
    }
}

@Composable
fun DownloadsScreen() {
    val store = LocalMusic.current
    val navigate = LocalNavigate.current
    val account = store.session?.id?.toString() ?: "anonymous"
    var entries by remember { mutableStateOf(emptyList<Download>()) }
    var error by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<Download?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(account, store.downloads.revision, retry) {
        loading = true
        error = ""
        try {
            entries = withContext(Dispatchers.IO) { store.downloads.entries(account) }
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
        enabled = LocalPageActive.current && !loading && remove == null,
        resetKey = LocalPageActive.current to account,
    ) {
        LazyColumn(
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    top = LocalTopSpace.current + 16.dp,
                    end = 16.dp,
                    bottom = LocalBottomSpace.current,
                )
        ) {
            item {
                SectionCard {
                    PreferenceRow(
                        "${entries.size} 首 · ${downloadSize(entries.sumOf {it.bytes})}",
                        "仅当前账号可见，支持断网播放；文件位置以下载时设置为准。",
                        Icons.Rounded.DownloadDone,
                    ) {}
                    SectionDivider()
                    PreferenceRow("下载设置", "下载音质、保存位置与 LRC 歌词", Icons.Rounded.Tune) {
                        navigate(Route("downloadSettings", "下载设置"))
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            val taskIds = store.downloads.taskIds
            if (taskIds.any { store.downloads.task(it) != null }) {
                item { DownloadQueueSummary(store.downloads) }
                items(taskIds, key = { "task-$it" }) { id ->
                    store.downloads.task(id)?.let { DownloadTaskRow(store.downloads, it) }
                }
                item { Spacer(Modifier.height(16.dp)) }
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
            if (error.isNotEmpty()) item { ErrorOrEmpty(error) { retry++ } }
            else if (entries.isEmpty() && !loading)
                item {
                    EmptyPanel(
                        "还没有下载歌曲，可在歌曲操作菜单或播放页点击下载",
                        androidx.compose.material.icons.Icons.Outlined.Download,
                    )
                }
            items(entries, key = { it.metadata.path }) { entry ->
                OriginalListItem(
                    verticalPadding = 8.dp,
                    horizontalPadding = 8.dp,
                    headlineContent = {
                        Text(
                            entry.song.name,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = {
                        Text(
                            "${entry.song.artist}\n${qualityNames[qualities.indexOf(entry.quality)]} · ${downloadSize(entry.bytes)}"
                        )
                    },
                    leadingContent = { Cover(entry.song.cover, 44.dp) },
                    colors =
                        ListItemDefaults.colors(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent
                        ),
                    trailingContent = {
                        ActionIcon("删除${entry.song.name}的下载", Icons.Rounded.DeleteOutline) {
                            remove = entry
                        }
                    },
                    modifier = Modifier.musicClickable { store.player?.playDownloaded(entry) },
                )
            }
        }
    }
    remove?.let { entry ->
        ConfirmDialog(
            "删除下载",
            "删除《${entry.song.name}》的${qualityNames[qualities.indexOf(entry.quality)]}下载文件？",
            { remove = null },
        ) {
            remove = null
            store.launch { store.downloads.remove(account, entry) }
        }
    }
}

@Composable
fun LicenseScreen() {
    val context = LocalContext.current
    val text = remember {
        context.assets.open("THIRD_PARTY_NOTICES.md").bufferedReader().use { it.readText() } +
            "\n\n" +
            context.assets.open("LICENSE").bufferedReader().use { it.readText() } +
            "\n\n" +
            context.assets.open("MATERIAL_ICONS_LICENSE").bufferedReader().use { it.readText() } +
            "\n\n" +
            context.assets.open("REVIEW_LICENSE").bufferedReader().use { it.readText() } +
            "\n\n" +
            context.assets.open("LIQUID_GLASS_LICENSE").bufferedReader().use { it.readText() } +
            "\n\n" +
            context.assets.open("LIQUID_GLASS_THIRD_PARTY_NOTICES").bufferedReader().use {
                it.readText()
            }
    }
    androidx.compose.foundation.text.selection.SelectionContainer {
        Text(
            text,
            Modifier.verticalScroll(rememberScrollState())
                .padding(top = LocalTopSpace.current)
                .padding(20.dp),
        )
    }
}

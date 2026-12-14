@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.red.music

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import java.io.File
import kotlinx.coroutines.cancel
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = MusicApp::class,
    shadows = [AtomicRenameShadow::class],
    qualifiers = "zh-rCN-w390dp-h844dp-xhdpi",
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiParityTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun historyPullReloadsLocalSongsOnlyOnActivePage() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val app = activity.application as MusicApp
        app.store.scope.cancel()
        val store = MusicStore(activity, MusicApi("fixture"), MemorySecrets())
        app.store = store
        try {
            fun setSong(id: Int, title: String) {
                store.set("history", JSONArray().put(json("id" to id, "name" to title)).toString())
            }
            setSong(1, "第一首歌")
            var active by mutableStateOf(false)
            val route = Route("history", "最近播放")
            activity.setContent {
                MaterialTheme {
                    CompositionLocalProvider(
                        LocalMusic provides store,
                        LocalNavigate provides {},
                        LocalPageActive provides active,
                    ) { Collection(route) }
                }
            }
            fun pull() {
                compose.onNode(hasScrollToIndexAction()).performTouchInput {
                    swipeDown(startY = height * .25f, endY = height * .8f, durationMillis = 320)
                }
                compose.waitForIdle()
            }
            compose.onNodeWithText("第一首歌").assertIsDisplayed()
            compose.runOnIdle { setSong(2, "第二首歌") }
            pull()
            compose.onNodeWithText("第一首歌").assertIsDisplayed()
            compose.runOnIdle { active = true }
            compose.onNodeWithText("第一首歌").assertIsDisplayed()
            pull()
            compose.onNodeWithText("第二首歌").assertIsDisplayed()
            compose.onNodeWithText("第一首歌").assertDoesNotExist()
        } finally {
            store.scope.cancel()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun allPageSurfacesAndSharedControlsUseOriginalTokens() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val songs =
            JSONArray(
                (1..2).map {
                    json(
                        "id" to it,
                        "name" to "歌曲 $it",
                        "dt" to 180000,
                        "ar" to JSONArray(listOf(json("id" to 1, "name" to "歌手"))),
                        "al" to json("id" to 1, "name" to "测试专辑"),
                    )
                }
            )
        val client =
            publicHttp
                .newBuilder()
                .addInterceptor { chain ->
                    val body =
                        json(
                            "code" to 200,
                            "songs" to songs,
                            "result" to
                                JSONArray(
                                    listOf("午后漫游", "晚风与旋律", "安静时刻", "今日精选").mapIndexed { i, name ->
                                        json("id" to i + 1, "name" to name)
                                    }
                                ),
                            "data" to json("unikey" to "local-fixture"),
                        )
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toString().toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()
        val app = activity.application as MusicApp
        app.store.scope.cancel()
        val store = MusicStore(activity, MusicApi("fixture", client), MemorySecrets())
        app.store = store
        store.set("dynamicColor", false)
        var dark by mutableStateOf(false)
        var route by mutableStateOf(Route("settings", "设置"))
        val routes =
            listOf(
                Route("discover", "发现"),
                Route("search", "搜索"),
                Route("library", "我的"),
                Route("settings", "设置"),
                Route("themeSettings", "个性化"),
                Route("playbackSettings", "播放设置"),
                Route("notificationSettings", "播放通知"),
                Route("storageSettings", "存储设置"),
                Route("downloadSettings", "下载设置"),
                Route("downloads", "下载歌曲"),
                Route("cacheSettings", "缓存管理"),
                Route("refreshSettings", "屏幕帧率设置"),
                Route("webdav", "WebDAV 云端备份与恢复"),
                Route("album", "午后漫游", 1, json("description" to "慢下来，听听喜欢的旋律。").toString()),
                Route("login", "登录"),
                Route("comments", "歌曲评论", 1),
                Route("licenses", "开源许可"),
                Route("confirm", "确认操作"),
                Route("name", "新建歌单"),
                Route("quality", "播放音质"),
                Route("actions", "歌曲操作"),
            )
        activity.setContent {
            MaterialTheme(
                colorScheme = originalColors(activity, 0, dark),
                typography = originalTypography(0),
            ) {
                CompositionLocalProvider(
                    LocalMusic provides store,
                    LocalNavigate provides {},
                    LocalBack provides {},
                    LocalRippleConfiguration provides null,
                    LocalTextStyle provides MaterialTheme.typography.bodyMedium,
                ) {
                    key(route, dark) {
                        val tab = listOf("discover", "search", "library").indexOf(route.type)
                        MusicPage(if (tab >= 0) null else route, tab.coerceAtLeast(0), {}, {}, miniDismissed = false, onDismissMini = {}, onRestoreMini = {}) {
                            when (route.type) {
                                "discover" -> Discover()
                                "search" -> Search()
                                "library" -> Library()
                                "settings" -> SettingsHome()
                                "downloads" -> DownloadsScreen()
                                "webdav" -> WebDavScreen()
                                "album" -> Collection(route)
                                "login" -> LoginScreen()
                                "comments" -> CommentsScreen(1)
                                "licenses" -> LicenseScreen()
                                "confirm" -> ConfirmDialog("确认操作", "这是一段操作确认说明。", {}, {})
                                "name" -> TextInputDialog("新建歌单", onClose = {}) {}
                                "quality" -> QualityDialog(onClose = {}) {}
                                "actions" ->
                                    SongActions(
                                        Song(songs.getJSONObject(0)),
                                        onQuality = {},
                                        onClose = {},
                                    )
                                else -> SettingsScreen(route.type)
                            }
                        }
                    }
                }
            }
        }
        for (isDark in listOf(false, true)) {
            compose.runOnIdle {
                dark = isDark
                store.set("themeMode", if (isDark) 2 else 1)
            }
            val metrics = JSONObject()
            for (page in routes) {
                compose.runOnIdle { route = page }
                compose.waitForIdle()
                if (page.type == "discover")
                    compose.waitUntil(5000) {
                        compose.onAllNodesWithText("午后漫游").fetchSemanticsNodes().isNotEmpty()
                    }
                if (page.type == "downloads")
                    compose.waitUntil(5000) {
                        compose
                            .onAllNodesWithText("还没有下载歌曲，可在歌曲操作菜单或播放页点击下载")
                            .fetchSemanticsNodes()
                            .isNotEmpty()
                    }
                val nodes =
                    compose
                        .onAllNodes(
                            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
                            useUnmergedTree = true,
                        )
                        .fetchSemanticsNodes()
                val rows = JSONArray()
                nodes.forEach { node ->
                    val bounds = node.boundsInRoot
                    if (bounds.height > 0 && bounds.top in 0f..1688f) {
                        val layouts = mutableListOf<TextLayoutResult>()
                        node.config
                            .getOrNull(SemanticsActions.GetTextLayoutResult)
                            ?.action
                            ?.invoke(layouts)
                        val style = layouts.firstOrNull()?.layoutInput?.style
                        rows.put(
                            json(
                                "text" to
                                    node.config[SemanticsProperties.Text].joinToString { it.text },
                                "x" to bounds.left / 2,
                                "y" to bounds.top / 2,
                                "w" to bounds.width / 2,
                                "h" to bounds.height / 2,
                                "size" to style?.fontSize?.value,
                                "line" to style?.lineHeight?.value,
                                "platform" to style?.platformStyle.toString(),
                                "lineStyle" to style?.lineHeightStyle.toString(),
                                "color" to style?.color?.toArgb()?.toLong()?.and(0xffffffff),
                            )
                        )
                    }
                }
                if (page.type == "name") {
                    compose.onNodeWithText("0/20").assertExists()
                    val title = rows.objects().last { it.str("text") == "新建歌单" }
                    assertEquals(79.0, title.getDouble("x"), .5)
                }
                if (page.type == "search") {
                    val hint = rows.objects().single { it.str("text") == "歌曲、歌手、专辑、歌单" }
                    assertEquals(56.0, hint.getDouble("x"), .5)
                    assertEquals(88.0, hint.getDouble("y"), 1.0)
                    assertEquals(16.0, hint.getDouble("size"), 0.0)
                }
                if (page.type == "themeSettings") {
                    val choice = rows.objects().single { it.str("text") == "浅色模式" }
                    assertEquals(88.0, choice.getDouble("x"), .5)
                }
                metrics.put(page.type, rows)
                compose.runOnIdle {
                    val view =
                        if (page.type in listOf("confirm", "name", "quality", "actions"))
                            org.robolectric.shadows.ShadowDialog.getLatestDialog()
                                ?.window
                                ?.decorView ?: activity.window.decorView
                        else activity.window.decorView
                    val bitmap = renderNative(view.width, view.height) { view.draw(it) }
                    val dir = File("../../.local/compose-parity").apply { mkdirs() }
                    File(dir, "${page.type}-${if(isDark) "dark" else "light"}.png")
                        .outputStream()
                        .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    File(dir, "metrics-${if(isDark) "dark" else "light"}.json")
                        .writeText(metrics.toString(2))
                    if (page.type == "settings")
                        assertEquals(
                            "Page background must use the Flutter scaffold token",
                            originalColors(activity, 0, isDark).background.toArgb(),
                            bitmap.getPixel(1, view.height / 2),
                        )
                }
            }
        }
        store.scope.cancel()
        controller.pause().stop().destroy()
    }
}

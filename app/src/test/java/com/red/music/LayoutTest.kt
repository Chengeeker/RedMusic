package com.red.music

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import java.io.File
import kotlinx.coroutines.cancel
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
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
    shadows = [AtomicRenameShadow::class],
    application = MusicApp::class,
    qualifiers = "zh-rCN-w390dp-h844dp-xhdpi",
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var previewActivity: ComponentActivity

    @Test
    fun originalHomeAndSettingsLayout() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        previewActivity = activity
        val client =
            publicHttp
                .newBuilder()
                .addInterceptor { chain ->
                    val playlists =
                        JSONArray(
                            (1..4).map {
                                json(
                                    "id" to it,
                                    "name" to listOf("午后漫游", "晚风与旋律", "安静时刻", "今日精选")[it - 1],
                                )
                            }
                        )
                    val body = json("code" to 200, "result" to playlists)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toString().toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()
        val store = MusicStore(activity, MusicApi("test", client))
        store.set("dynamicColor", false)
        activity.setContent { RedMusic(store) }
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("午后漫游").fetchSemanticsNodes().isNotEmpty()
        }
        capture("discover-light")
        org.junit.Assert.assertTrue(
            androidx.core.view.WindowCompat.getInsetsController(
                    activity.window,
                    activity.window.decorView,
                )
                .isAppearanceLightStatusBars
        )
        compose.onNodeWithText("搜索", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        val settledX =
            compose
                .onNodeWithText("搜索你想听的音乐", useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot
                .left
        compose.onNodeWithText("发现", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithText("搜索", useUnmergedTree = true).performClick()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(96)
            compose.waitForIdle()
            val enteringX =
                compose
                    .onNodeWithText("搜索你想听的音乐", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .left
            compose.onNodeWithText("我的", useUnmergedTree = true).performClick()
            compose.waitForIdle()
            val leavingX =
                compose
                    .onNodeWithText("搜索你想听的音乐", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .left
            org.junit.Assert.assertTrue("Incoming tab is still displaced", enteringX > settledX)
            // The host may render the next frame while dispatching the second click.
            // Resetting the outgoing page to zero puts it at/before settledX instead.
            org.junit.Assert.assertTrue(
                "Interrupted tab must retain its remaining displacement",
                leavingX > settledX && leavingX <= enteringX,
            )
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        compose.onNodeWithText("搜索", useUnmergedTree = true).performClick()
        compose.onNodeWithText("歌曲").assertExists()
        compose.onNode(hasSetTextAction()).performClick().assertIsFocused()
        compose.onNodeWithText("搜索你想听的音乐", useUnmergedTree = true).performTouchInput { swipeUp() }
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        capture("search-light")
        compose.onNodeWithText("我的", useUnmergedTree = true).performClick()
        compose.onNodeWithText("同步歌单与收藏").assertExists()
        capture("library-light")
        compose.onNodeWithText("设置").performClick()
        compose.onNodeWithText("外观与交互").assertExists()
        compose.onNodeWithText("个性化").assertExists()
        capture("settings-light")
        store.set("themeMode", 2)
        compose.waitForIdle()
        org.junit.Assert.assertFalse(
            androidx.core.view.WindowCompat.getInsetsController(
                    activity.window,
                    activity.window.decorView,
                )
                .isAppearanceLightStatusBars
        )
        capture("settings-dark")
        compose.onNodeWithText("个性化").performClick()
        compose.onNodeWithText("纯黑深色模式").performScrollTo().performClick()
        compose.runOnIdle { org.junit.Assert.assertTrue(store.bool("pureBlack")) }
        compose.onNodeWithContentDescription("字体粗细").performScrollTo()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(200f) }
        compose.runOnIdle { org.junit.Assert.assertEquals(200, store.int("fontWeightDelta")); org.junit.Assert.assertTrue(store.bool("customFontWeight")) }
        compose.onNodeWithText("重置").performClick()
        compose.runOnIdle { org.junit.Assert.assertFalse(store.bool("customFontWeight")) }
        store.scope.cancel()
        controller.pause().stop().destroy()
    }

    @Test fun restoredPlayerLyricsQualityAndBackNavigation() = renderPlayer("player", 1f)

    @Test
    @Config(qualifiers = "zh-rCN-w800dp-h400dp-land-xhdpi")
    fun widePlayerWithLargeTextKeepsControlsReachable() = renderPlayer("player-wide-large", 2f)

    private fun renderPlayer(name: String, fontScale: Float) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        previewActivity = activity
        val config =
            android.content.res.Configuration(activity.resources.configuration).apply {
                this.fontScale = fontScale
            }
        activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
        val song =
            json(
                "id" to 7,
                "name" to "漫步晴空",
                "dt" to 240000,
                "ar" to JSONArray(listOf(json("id" to 9, "name" to "RedMusic 演示歌手"))),
            )
        val client =
            publicHttp
                .newBuilder()
                .addInterceptor { chain ->
                    val body =
                        if (chain.request().url.encodedPath.contains("lyric"))
                            json(
                                "code" to 200,
                                "lrc" to
                                    json(
                                        "lyric" to
                                            "[00:00.00]清晨的风轻轻吹过\n[00:30.00]阳光铺满熟悉街道\n[01:00.00]我们沿着旋律向前\n[01:30.00]把这一刻留在心间"
                                    ),
                            )
                        else json("code" to 200, "result" to JSONArray())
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
        val store = MusicStore(activity, MusicApi("test", client), MemorySecrets())
        app.store = store
        store.set("dynamicColor", false)
        store.set("queue", JSONArray(listOf(song)).toString())
        store.set("queueIndex", 0)
        store.set("position", 65000L)
        val service = Robolectric.buildService(PlaybackService::class.java).create()
        activity.setContent { RedMusic(store) }
        compose.onNodeWithText("漫步晴空").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("播放队列").assertExists()
        compose.onNodeWithContentDescription("上一首").assertExists()
        capture("$name-light")
        compose.onNodeWithContentDescription("歌曲操作").performScrollTo().performClick()
        compose.onNodeWithText("播放音质").performClick()
        compose.onNodeWithText("Hi-Res FLAC").performScrollTo().performClick()
        compose.runOnIdle {
            org.junit.Assert.assertEquals("hires", store.string("quality"))
            org.junit.Assert.assertEquals(65000L, store.player!!.position)
        }
        compose.onNodeWithContentDescription("同步歌词").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("我们沿着旋律向前").fetchSemanticsNodes().isNotEmpty()
        }
        capture("$name-lyrics-light")
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithContentDescription("同步歌词").assertExists()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithText("发现", useUnmergedTree = true).assertCountEquals(2)
        if (fontScale == 1f) {
            compose.onNodeWithText("排行榜").performClick()
            compose.onNodeWithText("漫步晴空").assertExists()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("漫步晴空").assertExists()
        }
        service.destroy()
        store.scope.cancel()
        controller.pause().stop().destroy()
    }

    @Test
    @Config(sdk = [28, 35])
    fun glassNavigationKeepsPressedLensAndSwitching() {
        // The legacy capture host and held lens await frames; this test controls their clock explicitly.
        compose.mainClock.autoAdvance = false
        fun pumpGlassFrames(milliseconds: Long) {
            repeat(((milliseconds + 15) / 16).toInt()) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }
        }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        previewActivity = activity
        val client =
            publicHttp
                .newBuilder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            json("code" to 200, "result" to JSONArray())
                                .toString()
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
                .build()
        val store = MusicStore(activity, MusicApi("test", client), MemorySecrets())
        store.set("dynamicColor", false)
        store.set("liquidGlass", true)
        activity.setContent { RedMusic(store) }
        capture("glass-rest-light-${android.os.Build.VERSION.SDK_INT}")
        compose.onNode(hasContentDescription("搜索") and hasClickAction()).performTouchInput {
            down(center)
            advanceEventTime(120)
        }
        capture("glass-pressed-${android.os.Build.VERSION.SDK_INT}")
        compose.onNode(hasContentDescription("搜索") and hasClickAction()).performTouchInput { up() }
        pumpGlassFrames(600)
        compose.onNodeWithText("歌曲").assertExists()
        compose.onNode(hasContentDescription("发现") and hasClickAction()).performClick()
        pumpGlassFrames(500)
        compose.onNode(hasContentDescription("发现") and hasClickAction()).assertIsSelected()
        compose.mainClock.autoAdvance = false
        val bar = compose.onNodeWithTag("liquid-navigation")
        bar.performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 6f, height / 2f)) }
        org.robolectric.shadows.ShadowLooper.idleMainLooper(
            300,
            java.util.concurrent.TimeUnit.MILLISECONDS,
        )
        pumpGlassFrames(400)
        capture("glass-expanded-light-${android.os.Build.VERSION.SDK_INT}")
        bar.performTouchInput {
            moveTo(androidx.compose.ui.geometry.Offset(width / 2f, height / 2f), 300)
        }
        pumpGlassFrames(64)
        capture("glass-drag-light-${android.os.Build.VERSION.SDK_INT}")
        bar.performTouchInput { cancel() }
        org.robolectric.shadows.ShadowLooper.idleMainLooper(
            300,
            java.util.concurrent.TimeUnit.MILLISECONDS,
        )
        pumpGlassFrames(700)
        compose.mainClock.autoAdvance = false
        compose.onNode(hasContentDescription("发现") and hasClickAction()).assertIsSelected()
        store.set("themeMode", 2)
        capture("glass-rest-dark-${android.os.Build.VERSION.SDK_INT}")
        bar.performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width / 6f, height / 2f))
            moveTo(androidx.compose.ui.geometry.Offset(width * 5 / 6f, height / 2f), 600)
        }
        pumpGlassFrames(120)
        capture("glass-drag-dark-${android.os.Build.VERSION.SDK_INT}")
        bar.performTouchInput {
            advanceEventTime(200)
            up()
        }
        pumpGlassFrames(600)
        compose.onNodeWithText("同步歌单与收藏").assertExists()
        compose.onNode(hasContentDescription("我的") and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("设置").performClick()
        pumpGlassFrames(400)
        compose.onNodeWithText("个性化").performClick()
        pumpGlassFrames(400)
        compose.onNode(hasText("跟随系统") and androidx.compose.ui.test.SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)).assertExists()
        compose.onNodeWithText("自动匹配系统深色/浅色设置").assertDoesNotExist()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        pumpGlassFrames(400)
        compose.onNodeWithText("外观与交互").assertExists()
        store.scope.cancel()
        controller.pause().stop().destroy()
    }

    private fun capture(name: String) {
        if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeBy(32)
        compose.waitForIdle()
        val file = File("../../.local/compose-preview/$name.png").apply { parentFile?.mkdirs() }
        compose.runOnIdle {
            val view = previewActivity.window.decorView
            val bitmap =
                if (android.os.Build.VERSION.SDK_INT >= 29)
                    renderNative(view.width, view.height) { view.draw(it) }
                else
                    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                        view.draw(android.graphics.Canvas(it))
                    }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

package com.red.music

import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28, 35], application = Application::class, qualifiers = "w360dp-h800dp-mdpi")
class RedMusicFrostedHeaderTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    private val register = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
                org.robolectric.Shadows.shadowOf(context.packageManager)
                    .addActivityIfNotPresent(android.content.ComponentName(context, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(register).around(compose)

    @Test fun commentEdgesBlurAndTheHeaderFollowsContentChanges() {
        val scene = mutableStateOf(Color.White)
        compose.setContent {
            val fill = scene.value
            val layer = rememberGraphicsLayer()
            val backdrop = remember(layer) { GlassBackdrop(layer) }
            MaterialTheme(colorScheme = lightColorScheme(background = Color.White)) {
                CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        Canvas(Modifier.fillMaxSize().drawWithContent {
                            layer.record { this@drawWithContent.drawContent() }
                            backdrop.recorded()
                            drawLayer(layer)
                        }) {
                            drawRect(fill)
                            for (x in 12..size.width.toInt() step 12) {
                                drawRect(Color.Black, Offset(x.toFloat(), 0f), Size(3f, 160.dp.toPx()))
                            }
                        }
                        BackdropGlass(Modifier.fillMaxWidth().height(80.dp), Color.Transparent, blur = 20f)
                    }
                }
            }
        }

        fun measure(): Triple<Float, Float, Float> = compose.runOnUiThread {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            val frame = if (Build.VERSION.SDK_INT >= 29) renderNative(view.width, view.height, view::draw)
                else renderLegacy(view)
            val bitmap = checkNotNull(frame.copy(Bitmap.Config.ARGB_8888, false))
            frame.recycle()
            try {
                fun red(x: Int, y: Int) = android.graphics.Color.red(bitmap.getPixel(x, y)) / 255f
                Triple(red(121, 64), red(127, 64), red(127, 112))
            } finally {
                bitmap.recycle()
            }
        }
        compose.waitForIdle()
        compose.waitUntil(10_000) {
            val (stripe, gap, outside) = measure()
            stripe in .55f..0.92f && abs(stripe - gap) < .06f && outside > .95f
        }
        compose.runOnIdle { scene.value = Color(0xFF999999) }
        compose.waitForIdle()
        var latest = measure()
        try {
            compose.waitUntil(10_000) {
                latest = measure()
                val (stripe, gap, outside) = latest
                stripe in .31f..0.56f && abs(stripe - gap) < .06f && outside in .58f..0.62f
            }
        } catch (failure: ComposeTimeoutException) {
            throw AssertionError("Header did not update to the new backdrop: $latest", failure)
        }
    }

    private fun renderLegacy(view: View): Bitmap {
        val nodeType = Class.forName("android.view.RenderNode")
        val int = Int::class.javaPrimitiveType
        val node = nodeType.getMethod("create", String::class.java, View::class.java)
            .invoke(null, "header regression", view)
        nodeType.getMethod("setLeftTopRightBottom", int, int, int, int)
            .invoke(node, 0, 0, view.width, view.height)
        val canvas = nodeType.getMethod("start", int, int)
            .invoke(node, view.width, view.height) as android.graphics.Canvas
        view.draw(canvas)
        nodeType.getMethod("end", Class.forName("android.view.DisplayListCanvas")).invoke(node, canvas)
        return Class.forName("android.view.ThreadedRenderer")
            .getMethod("createHardwareBitmap", nodeType, int, int)
            .invoke(null, node, view.width, view.height) as Bitmap
    }
}

package com.red.music

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.*
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Robolectric's native renderer exercises RenderEffect; decorView.draw on a bitmap does not.
internal fun renderNative(width: Int, height: Int, draw: (Canvas) -> Unit): Bitmap {
    val node = android.graphics.RenderNode("visual regression")
    node.setPosition(0, 0, width, height)
    draw(node.beginRecording())
    node.endRecording()
    val method =
        android.graphics.HardwareRenderer::class
            .java
            .getDeclaredMethod(
                "createHardwareBitmap",
                android.graphics.RenderNode::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
    method.isAccessible = true
    return method.invoke(null, node, width, height) as Bitmap
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = MusicApp::class, shadows = [AtomicRenameShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualRegressionTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun appFontSizeIsAppliedBeforeThePlatformCurveAndRoundTrips() {
        val nonlinear =
            object : Density {
                override val density = 2f
                override val fontScale = 2f

                override fun TextUnit.toDp() = (value * value / 16f).dp

                override fun Dp.toSp() = kotlin.math.sqrt(value * 16f).sp
            }
        for (scale in listOf(.8f, 1f, 1.4f)) {
            val app = OriginalDensity(nonlinear, scale)
            for (size in listOf(11.5f, 12f, 16f, 22f, 28f)) {
                val expected = with(nonlinear) { (size * scale).sp.toDp() }
                val actual = with(app) { size.sp.toDp() }
                assertEquals(expected, actual)
                assertEquals(
                    expected.value * nonlinear.density,
                    with(app) { size.sp.toPx() },
                    .0001f,
                )
                assertEquals(size, with(app) { actual.toSp().value }, .0001f)
            }
        }
    }

    @Test
    fun pureBlackSurfacesAndUncommittedFontPreviewKeepTheirOwnRoles() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val app = activity.application as MusicApp
        val store = app.store
        store.scope.cancel()
        for (index in 0..7) {
            for (dark in listOf(false, true)) {
                val colors = originalColors(activity, index, dark)
                assertEquals(colors.surfaceContainerLow, originalSheetColor(colors))
                assertEquals(colors.surfaceContainerHigh, originalSearchColor(colors))
                val black = colors.copy(surface = Color.Black)
                assertEquals(Color(0xFF141414), originalSheetColor(black))
                assertEquals(Color(0xFF1C1C1E), originalSearchColor(black))
            }
        }
        store.set("appTextScale", 1.0)
        store.textScalePreview = 1.25f
        assertEquals(1.25f, store.appTextScale)
        assertEquals(1.0, store.prefs.optDouble("appTextScale"), 0.0)
        store.textScalePreview = null
        assertEquals(1f, store.appTextScale)
        store.textScalePreview = 1.35f
        store.set("appTextScale", store.appTextScale.toDouble())
        store.textScalePreview = null
        assertEquals(1.35f, store.appTextScale)
        controller.pause().stop().destroy()
    }

    @Test
    fun textUsesTheCurrentSurfaceInDarkLightAndNestedThemes() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var scheme by mutableStateOf(originalColors(activity, 0, true))
        val resolved = mutableMapOf<String, Pair<Color, Color>>()
        @Composable
        fun Probe(
            name: String,
            expected: Color,
            style: androidx.compose.ui.text.TextStyle = LocalTextStyle.current,
        ) {
            Text(
                name,
                style = style,
                onTextLayout = { resolved[name] = it.layoutInput.style.color to expected },
            )
        }
        activity.setContent {
            MaterialTheme(colorScheme = scheme, typography = originalTypography(0)) {
                key(scheme) {
                    Column {
                        Surface(contentColor = scheme.onSurface) {
                            Probe("surface", scheme.onSurface, MaterialTheme.typography.bodyMedium)
                        }
                        Snackbar { Probe("inverse", scheme.inverseOnSurface) }
                        Button(onClick = {}) { Probe("filled", scheme.onPrimary) }
                        Button(onClick = {}, enabled = false) {
                            // Material 3 1.4 uses OnSurfaceVariant for disabled filled-button labels.
                            Probe("disabled", scheme.onSurfaceVariant.copy(alpha = .38f))
                        }
                        val nested =
                            artworkScheme(0xFF00897B.toInt(), scheme.surface.luminance() < .5f)
                        MaterialTheme(colorScheme = nested) {
                            Surface(contentColor = nested.onSurface) {
                                Probe(
                                    "artwork",
                                    nested.onSurface,
                                    MaterialTheme.typography.titleLarge,
                                )
                            }
                        }
                    }
                }
            }
        }
        val schemes =
            (0..7).flatMap {
                listOf(originalColors(activity, it, false), originalColors(activity, it, true))
            } +
                listOf(
                    originalColors(activity, 0, true).copy(surface = Color.Black),
                    dynamicDarkColorScheme(activity),
                    dynamicLightColorScheme(activity),
                )
        schemes.forEach { value ->
            compose.runOnIdle {
                resolved.clear()
                scheme = value
            }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(5, resolved.size)
                resolved.forEach { (name, pair) -> assertEquals(name, pair.second, pair.first) }
            }
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun capsuleShaderRefractsContentWithoutFillingItsOutside() {
        val input = Bitmap.createBitmap(360, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(input)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(android.graphics.Color.rgb(150, 180, 210))
        for (x in 0 until 360 step 12) {
            paint.color =
                if (x % 24 == 0) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            canvas.drawRect(x.toFloat(), 0f, x + 5f, 180f, paint)
        }
        val optics = GlassOptics(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val shader = optics.shader
        shader.setInputShader(
            "background",
            BitmapShader(input, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP),
        )
        val snapshots = mutableListOf<Bitmap>()
        for (dark in listOf(false, true)) {
            optics.configure(
                androidx.compose.ui.geometry.Size(360f, 180f),
                androidx.compose.ui.geometry.Rect(60f, 50f, 300f, 130f),
                density = 2f,
                dark = dark,
                lens = true,
                pressed = 1f,
                dragging = true,
            )
            val output =
                renderNative(360, 180) { it.drawPaint(Paint().apply { this.shader = shader }) }
            val file =
                File("../../.local/compose-preview/optics-${if(dark) "dark" else "light"}.png")
                    .apply { parentFile?.mkdirs() }
            file.outputStream().use { output.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertEquals(0, android.graphics.Color.alpha(output.getPixel(5, 5)))
            assertEquals(255, android.graphics.Color.alpha(output.getPixel(180, 90)))
            val colors = (65..295).map { output.getPixel(it, 90) }.toSet()
            assertTrue("Lens must transmit stripes and their background: $colors", colors.size >= 3)
            val edge =
                (72..112).count { x ->
                    val sampled = android.graphics.Color.red(output.getPixel(x, 90))
                    val original = android.graphics.Color.red(input.getPixel(x, 90))
                    kotlin.math.abs(sampled - original) > 100
                }
            assertTrue("Edge refraction must move the stripe boundaries", edge > 2)
            snapshots += output
        }
        assertNotEquals(snapshots[0].getPixel(180, 90), snapshots[1].getPixel(180, 90))
    }

    @Test
    fun glassGestureCancellationAndFastFlickPreserveOriginalSelectionRules() {
        assertNull(glassReleaseTarget(0, 2, 1400f, true))
        assertEquals(1, glassReleaseTarget(0, 2, 1400f, false))
        assertEquals(2, glassReleaseTarget(0, 2, 400f, false))
        assertEquals(1, glassReleaseTarget(2, 0, -1500f, false))
    }

    @Test
    fun toastCanRepeatWithoutBlockingUnderlyingButtons() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val app = activity.application as MusicApp
        app.store.scope.cancel()
        val store = MusicStore(activity, MusicApi("fixture"), MemorySecrets())
        var clicks = 0
        store.showError(MusicError("测试错误"))
        assertEquals(5000L, store.messageDuration)
        store.message = ""
        assertEquals(2600L, store.messageDuration)
        activity.setContent {
            MaterialTheme(typography = originalTypography(0)) {
                CompositionLocalProvider(LocalMusic provides store) {
                    Box(Modifier.fillMaxSize()) {
                        Button(
                            onClick = { clicks++ },
                            modifier =
                                Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                                    .padding(bottom = 84.dp),
                        ) {
                            Text("underneath")
                        }
                        OriginalToast(store)
                    }
                }
            }
        }
        repeat(2) {
            compose.runOnIdle { store.message = "重复提示" }
            compose.mainClock.advanceTimeBy(200)
            compose.onNodeWithText("重复提示").assertExists()
            compose.onNodeWithText("underneath").performTouchInput { click() }
            compose.runOnIdle {
                assertEquals(it + 1, clicks)
                assertEquals("", store.message)
            }
        }
        store.scope.cancel()
        controller.pause().stop().destroy()
    }
}

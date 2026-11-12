package com.red.music

import android.content.Context
import androidx.compose.material3.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import org.json.JSONObject

internal val themeSeeds =
    intArrayOf(
        0xFFFA2F3A.toInt(),
        0xFFFF8200.toInt(),
        0xFF1976D2.toInt(),
        0xFF2E7D32.toInt(),
        0xFF7B1FA2.toInt(),
        0xFFE91E63.toInt(),
        0xFF00897B.toInt(),
        0xFF455A64.toInt(),
    )

val themeNames = listOf("经典红", "活力橙", "极光蓝", "翡翠绿", "优雅紫", "樱花粉", "青碧色", "经典黑灰")

// Apply the app adjustment before the platform's nonlinear accessibility curve.
internal class OriginalDensity(private val platform: Density, private val scale: Float) : Density {
    override val density = platform.density
    override val fontScale = platform.fontScale * scale

    override fun TextUnit.toDp(): Dp {
        check(isSp)
        return with(platform) { (value * scale).sp.toDp() }
    }

    override fun Dp.toSp(): TextUnit {
        val original = this
        return (with(platform) { original.toSp().value } / scale).sp
    }
}

fun originalColors(context: Context, index: Int, dark: Boolean): ColorScheme {
    val palette =
        JSONObject(context.assets.open("flutter_theme.json").bufferedReader().use { it.readText() })
            .getJSONObject("${index.coerceIn(0,7)}-${if(dark) "dark" else "light"}")
    fun c(key: String) = Color(palette.getLong(key))
    val base = artworkScheme(themeSeeds[index.coerceIn(0, 7)], dark)
    return base.copy(
        primary = c("primary"),
        onPrimary = c("onPrimary"),
        primaryContainer = c("primaryContainer"),
        onPrimaryContainer = c("onPrimaryContainer"),
        secondary = c("secondary"),
        onSecondary = c("onSecondary"),
        secondaryContainer = c("secondaryContainer"),
        onSecondaryContainer = c("onSecondaryContainer"),
        tertiary = c("tertiary"),
        onTertiary = c("onTertiary"),
        tertiaryContainer = c("tertiaryContainer"),
        onTertiaryContainer = c("onTertiaryContainer"),
        surface = c("surface"),
        onSurface = c("onSurface"),
        onSurfaceVariant = c("onSurfaceVariant"),
        surfaceContainerLowest = c("surfaceContainerLowest"),
        surfaceContainerLow = c("surfaceContainerLow"),
        surfaceContainer = c("surfaceContainer"),
        surfaceContainerHigh = c("surfaceContainerHigh"),
        surfaceContainerHighest = c("surfaceContainerHighest"),
        surfaceDim = c("surfaceDim"),
        surfaceBright = c("surfaceBright"),
        error = c("error"),
        onError = c("onError"),
        errorContainer = c("errorContainer"),
        onErrorContainer = c("onErrorContainer"),
        outline = c("outline"),
        outlineVariant = c("outlineVariant"),
        inverseSurface = c("inverseSurface"),
        inverseOnSurface = c("inverseOnSurface"),
        inversePrimary = c("inversePrimary"),
        background = c("background"),
        onBackground = if (palette.has("onBackground")) c("onBackground") else base.onBackground,
        surfaceVariant =
            if (palette.has("surfaceVariant")) c("surfaceVariant") else base.surfaceVariant,
        surfaceTint = c("primary"),
    )
}

fun originalTypography(adjustment: Int): Typography {
    val base = Typography()
    fun weight(value: Int) =
        FontWeight(
            (value + (adjustment / 100.0).let { kotlin.math.round(it).toInt() } * 100).coerceIn(
                100,
                900,
            )
        )
    // Colors belong to the current surface, not to a reusable font role.
    fun style(value: androidx.compose.ui.text.TextStyle, weight: Int) =
        value.copy(
            fontWeight = weight(weight),
            letterSpacing = 0.sp,
            color = Color.Unspecified,
            platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle =
                androidx.compose.ui.text.style.LineHeightStyle(
                    androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                    androidx.compose.ui.text.style.LineHeightStyle.Trim.None,
                    androidx.compose.ui.text.style.LineHeightStyle.Mode.Fixed,
                ),
        )
    return base.copy(
        displayLarge = style(base.displayLarge, 400),
        displayMedium = style(base.displayMedium, 400),
        displaySmall = style(base.displaySmall, 400),
        headlineLarge = style(base.headlineLarge, 400),
        headlineMedium = style(base.headlineMedium, 400),
        headlineSmall = style(base.headlineSmall, 400),
        bodyLarge = style(base.bodyLarge, 400),
        bodyMedium = style(base.bodyMedium, 400),
        bodySmall = style(base.bodySmall, 400),
        titleLarge = style(base.titleLarge, 700),
        titleMedium = style(base.titleMedium, 600),
        titleSmall = style(base.titleSmall, 600),
        labelLarge = style(base.labelLarge, 600),
        labelMedium = style(base.labelMedium, 500),
        labelSmall = style(base.labelSmall, 500),
    )
}

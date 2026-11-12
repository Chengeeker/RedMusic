@file:android.annotation.SuppressLint("RestrictedApi")

// Pinned Material 1.14.0 utilities match Flutter; palette tests guard future upgrades.
package com.red.music

import android.content.Context
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.android.material.color.utilities.*
import kotlinx.coroutines.*

fun artworkScheme(seed: Int, dark: Boolean): ColorScheme {
    val scheme = SchemeTonalSpot(Hct.fromInt(seed), dark, 0.0)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(scheme.primary),
        onPrimary = Color(scheme.onPrimary),
        primaryContainer = Color(scheme.primaryContainer),
        onPrimaryContainer = Color(scheme.onPrimaryContainer),
        secondary = Color(scheme.secondary),
        onSecondary = Color(scheme.onSecondary),
        secondaryContainer = Color(scheme.secondaryContainer),
        onSecondaryContainer = Color(scheme.onSecondaryContainer),
        tertiary = Color(scheme.tertiary),
        onTertiary = Color(scheme.onTertiary),
        tertiaryContainer = Color(scheme.tertiaryContainer),
        onTertiaryContainer = Color(scheme.onTertiaryContainer),
        error = Color(scheme.error),
        onError = Color(scheme.onError),
        errorContainer = Color(scheme.errorContainer),
        onErrorContainer = Color(scheme.onErrorContainer),
        surface = Color(scheme.surface),
        onSurface = Color(scheme.onSurface),
        surfaceVariant = Color(scheme.surfaceVariant),
        onSurfaceVariant = Color(scheme.onSurfaceVariant),
        surfaceContainerLowest = Color(scheme.surfaceContainerLowest),
        surfaceContainerLow = Color(scheme.surfaceContainerLow),
        surfaceContainer = Color(scheme.surfaceContainer),
        surfaceContainerHigh = Color(scheme.surfaceContainerHigh),
        surfaceContainerHighest = Color(scheme.surfaceContainerHighest),
        surfaceDim = Color(scheme.surfaceDim),
        surfaceBright = Color(scheme.surfaceBright),
        outline = Color(scheme.outline),
        outlineVariant = Color(scheme.outlineVariant),
        inverseSurface = Color(scheme.inverseSurface),
        inverseOnSurface = Color(scheme.inverseOnSurface),
        inversePrimary = Color(scheme.inversePrimary),
        background = Color(scheme.background),
        onBackground = Color(scheme.onBackground),
        surfaceTint = Color(scheme.surfaceTint),
        scrim = Color(scheme.scrim),
    )
}

@Composable
fun artworkColors(url: String): ColorScheme {
    val base = MaterialTheme.colorScheme
    val context = LocalContext.current
    val dark = base.surface.luminance() < .5f
    var colors by remember(url, dark) { mutableStateOf<ColorScheme?>(null) }
    LaunchedEffect(url, dark) {
        if (url.isNotEmpty())
            try {
                val result =
                    Coil.imageLoader(context)
                        .execute(
                            ImageRequest.Builder(context)
                                .data(url)
                                .size(128)
                                .allowHardware(false)
                                .build()
                        ) as? SuccessResult
                if (result != null)
                    colors =
                        withContext(Dispatchers.Default) {
                            val bitmap = result.drawable.toBitmap(128, 128)
                            val pixels = IntArray(bitmap.width * bitmap.height)
                            bitmap.getPixels(
                                pixels,
                                0,
                                bitmap.width,
                                0,
                                0,
                                bitmap.width,
                                bitmap.height,
                            )
                            artworkScheme(
                                Score.score(QuantizerCelebi.quantize(pixels, 128)).first(),
                                dark,
                            )
                        }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
    }
    val selected = colors ?: base
    return if (base.surface == Color.Black)
        selected.copy(surface = Color.Black, background = Color.Black)
    else selected
}

// dynamic_color 1.9.0 uses OS legacy roles plus fromSeed(primary) for newer surface roles.
internal fun flutterDynamicScheme(dark: Boolean, tone: (String, Int) -> Color): ColorScheme {
    val primary = tone("accent1", if (dark) 80 else 40)
    fun e(t: Int) = Color(Hct.from(25.0, 84.0, t.toDouble()).toInt())
    val on = if (dark) 20 else 100
    val container = if (dark) 30 else 90
    val onContainer = if (dark) 90 else 10
    return artworkScheme(primary.toArgb(), dark)
        .copy(
            primary = primary,
            onPrimary = tone("accent1", on),
            primaryContainer = tone("accent1", container),
            onPrimaryContainer = tone("accent1", onContainer),
            secondary = tone("accent2", if (dark) 80 else 40),
            onSecondary = tone("accent2", on),
            secondaryContainer = tone("accent2", container),
            onSecondaryContainer = tone("accent2", onContainer),
            tertiary = tone("accent3", if (dark) 80 else 40),
            onTertiary = tone("accent3", on),
            tertiaryContainer = tone("accent3", container),
            onTertiaryContainer = tone("accent3", onContainer),
            error = e(if (dark) 80 else 40),
            onError = e(on),
            errorContainer = e(container),
            onErrorContainer = e(if (dark) 80 else 10),
            surface = tone("neutral1", if (dark) 10 else 99),
            onSurface = tone("neutral1", if (dark) 90 else 10),
            surfaceVariant = tone("neutral2", if (dark) 30 else 90),
            onSurfaceVariant = tone("neutral2", if (dark) 80 else 30),
            outline = tone("neutral2", if (dark) 60 else 50),
            outlineVariant = tone("neutral2", if (dark) 30 else 80),
            inverseSurface = tone("neutral1", if (dark) 90 else 20),
            inverseOnSurface = tone("neutral1", if (dark) 20 else 95),
            inversePrimary = tone("accent1", if (dark) 40 else 80),
            surfaceTint = primary,
            scrim = tone("neutral1", 0),
        )
}

@android.annotation.TargetApi(31)
internal fun originalDynamicColors(context: Context, dark: Boolean): ColorScheme {
    return flutterDynamicScheme(dark) { palette, tone ->
            val id =
                context.resources.getIdentifier(
                    "system_${palette}_${1000 - tone * 10}",
                    "color",
                    "android",
                )
            Color(context.resources.getColor(id, context.theme))
        }
        .let {
            if (dark) it.copy(background = Color(0xFF111215)) else it.copy(background = it.surface)
        }
}

@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.red.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter

@Composable
fun OriginalChoiceChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        FilterChip(
            selected,
            onClick = musicClick(onClick),
            modifier = Modifier.heightIn(min = 38.dp),
            label = { Box(Modifier.padding(horizontal = 1.dp)) { label() } },
            colors =
                FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
            border =
                FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
            leadingIcon =
                if (selected || leadingIcon != null) {
                    {
                        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                            leadingIcon?.invoke()
                            if (selected)
                                Box(
                                    Modifier.fillMaxSize()
                                        .then(
                                            if (leadingIcon != null)
                                                Modifier.background(
                                                    Color.Black.copy(alpha = .24f),
                                                    androidx.compose.foundation.shape.CircleShape,
                                                )
                                            else Modifier
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                }
                        }
                    }
                } else null,
        )
    }
}

@Composable
fun OriginalDenseField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    hint: String = "",
    secret: Boolean = false,
    error: String = "",
) {
    val interaction = remember { MutableInteractionSource() }
    val transformation =
        if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation()
        else VisualTransformation.None
    val colors = OutlinedTextFieldDefaults.colors()
    Column {
        BasicTextField(
            value,
            onValueChange,
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = enabled,
            singleLine = true,
            interactionSource = interaction,
            visualTransformation = transformation,
            textStyle =
                MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value,
                    inner,
                    enabled = enabled,
                    singleLine = true,
                    visualTransformation = transformation,
                    interactionSource = interaction,
                    isError = error.isNotEmpty(),
                    label = { Text(label) },
                    placeholder =
                        if (hint.isNotEmpty()) {
                            { Text(hint) }
                        } else null,
                    leadingIcon = { Icon(icon, null) },
                    colors = colors,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    container = {
                        OutlinedTextFieldDefaults.Container(
                            enabled,
                            error.isNotEmpty(),
                            interaction,
                            colors = colors,
                            shape = RoundedCornerShape(4.dp),
                        )
                    },
                )
            },
        )
        if (error.isNotEmpty())
            Text(
                error,
                Modifier.padding(start = 12.dp, top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
    }
}

@Composable
fun OriginalAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {},
    contentPadding: PaddingValues =
        PaddingValues(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 24.dp),
    preferredWidth: Dp? = null,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest,
        DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val window =
            (androidx.compose.ui.platform.LocalView.current.parent
                    as? androidx.compose.ui.window.DialogWindowProvider)
                ?.window
        val motion = motionAllowed()
        SideEffect {
            window?.setDimAmount(.5f)
            window?.setWindowAnimations(if (motion) R.style.RedMusicDialogAnimation else 0)
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                (if (preferredWidth != null) Modifier.width(minOf(preferredWidth, maxWidth))
                    else Modifier.width(IntrinsicSize.Min))
                    .widthIn(min = minOf(280.dp, maxWidth), max = minOf(560.dp, maxWidth)),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column {
                    Box(Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp)) {
                        ProvideTextStyle(
                            MaterialTheme.typography.titleLarge.copy(
                                fontSize = 18.sp,
                                lineHeight = TextUnit.Unspecified,
                            )
                        ) {
                            title()
                        }
                    }
                    Box(Modifier.weight(1f, fill = false).padding(contentPadding)) {
                        ProvideTextStyle(
                            MaterialTheme.typography.bodyMedium.copy(
                                lineHeight = TextUnit.Unspecified,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        ) {
                            text()
                        }
                    }
                    FlowRow(
                        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        dismissButton()
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Composable
fun OriginalBottomSheet(
    onDismissRequest: () -> Unit,
    maxHeightFraction: Float = .5625f,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = originalSheetColor(MaterialTheme.colorScheme),
        modifier =
            Modifier.heightIn(
                max =
                    (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp *
                            maxHeightFraction)
                        .dp
            ),
        scrimColor = Color.Black.copy(alpha = .54f),
        dragHandle = {
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(38.dp, 4.5.dp)
                        .background(
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f),
                            RoundedCornerShape(3.dp),
                        )
                )
            }
        },
        content = content,
    )
}

internal fun originalSheetColor(colors: ColorScheme): Color =
    if (colors.surface == Color.Black) Color(0xFF141414) else colors.surfaceContainerLow

internal fun originalSearchColor(colors: ColorScheme): Color =
    if (colors.surface == Color.Black) Color(0xFF1C1C1E) else colors.surfaceContainerHigh

@Composable
fun OriginalToast(store: MusicStore) {
    var shown by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val motion = motionAllowed()
    LaunchedEffect(store) {
        snapshotFlow { store.message }
            .filter { it.isNotEmpty() }
            .collectLatest { incoming ->
                shown = incoming
                val duration = store.messageDuration
                store.message = ""
                visible = true
                delay(duration)
                visible = false
                delay(if (motion) 100 else 0)
            }
    }
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    Box(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(start = 24.dp, end = 24.dp, bottom = 84.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible,
            enter = fadeIn(tween(if (motion) 100 else 0)),
            exit = fadeOut(tween(if (motion) 100 else 0)),
        ) {
            Box(
                Modifier.widthIn(max = 340.dp)
                    .dropShadow(
                        RoundedCornerShape(24.dp),
                        Shadow(16.dp, Color.Black.copy(alpha = .3f), offset = DpOffset(0.dp, 4.dp)),
                    )
                    .background(
                        if (dark) Color(0xFF2C2D35).copy(alpha = .96f)
                        else Color(0xFF1E1E24).copy(alpha = .94f),
                        RoundedCornerShape(24.dp),
                    )
                    .padding(horizontal = 18.dp, vertical = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Text(
                    shown,
                    color = Color.White,
                    fontSize = 13.5.sp,
                    lineHeight = 16.875.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

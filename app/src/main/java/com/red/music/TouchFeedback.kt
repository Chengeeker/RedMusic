package com.red.music

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role

@Composable
fun musicClick(action: () -> Unit): () -> Unit {
    val store = LocalMusic.current
    val feedback = LocalView.current
    return {
        if (store.bool("haptics", true))
            feedback.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        action()
    }
}

@Composable
fun musicChange(action: (Boolean) -> Unit): (Boolean) -> Unit {
    val store = LocalMusic.current
    val feedback = LocalView.current
    return { value ->
        if (store.bool("haptics", true))
            feedback.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        action(value)
    }
}

@Composable
fun Modifier.musicClickable(
    enabled: Boolean = true,
    role: Role? = null,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = null,
    onClick: () -> Unit,
): Modifier =
    clickable(
        interactionSource = interactionSource ?: remember { MutableInteractionSource() },
        indication = indication,
        enabled = enabled,
        role = role,
        onClick = musicClick(onClick),
    )

@Composable
fun FeedbackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = musicClick(onClick),
        modifier = modifier,
        enabled = enabled,
        contentPadding = contentPadding,
    ) {
        ProvideTextStyle(LocalTextStyle.current.copy(color = LocalContentColor.current)) {
            content()
        }
    }
}

@Composable
fun FeedbackTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(onClick = musicClick(onClick), modifier = modifier, enabled = enabled) {
        ProvideTextStyle(LocalTextStyle.current.copy(color = LocalContentColor.current)) {
            content()
        }
    }
}

@Composable
fun FeedbackOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = musicClick(onClick),
        modifier = modifier,
        enabled = enabled,
        contentPadding = contentPadding,
    ) {
        ProvideTextStyle(LocalTextStyle.current.copy(color = LocalContentColor.current)) {
            content()
        }
    }
}

@Composable
fun FeedbackFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick = musicClick(onClick),
        modifier = modifier,
        enabled = enabled,
        contentPadding = contentPadding,
    ) {
        ProvideTextStyle(LocalTextStyle.current.copy(color = LocalContentColor.current)) {
            content()
        }
    }
}

@Composable
fun FeedbackFilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.filledShape,
    content: @Composable () -> Unit,
) {
    FilledIconButton(
        onClick = musicClick(onClick),
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        content = content,
    )
}

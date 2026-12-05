package com.streakguard.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.DialogWindowProvider
import com.streakguard.app.R

internal const val ScreenMotionMillis = 240
internal const val ControlMotionMillis = 180

internal fun statusContentMotion(): ContentTransform =
    (fadeIn(tween(ControlMotionMillis)) + slideInVertically(tween(ControlMotionMillis)) { it / 5 })
        .togetherWith(fadeOut(tween(90)))

@Composable
internal fun Modifier.pressScale(interactions: MutableInteractionSource, pressedScale: Float = 0.97f): Modifier {
    val pressed by interactions.collectIsPressedAsState()
    val pressProgress = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = tween(if (pressed) 90 else ControlMotionMillis),
        label = "Button press",
    )
    // Keep the touch target fixed while the drawing reacts to the press.
    return drawWithContent { scale(pressProgress.value) { this@drawWithContent.drawContent() } }
}

@Composable
internal fun Modifier.animatedClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interactions = remember { MutableInteractionSource() }
    return pressScale(interactions).clickable(
        interactionSource = interactions,
        indication = ripple(),
        enabled = enabled,
        role = Role.Button,
        onClick = onClick,
    )
}

@Composable
internal fun ApplyDialogMotion() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        if (window != null && window.attributes.windowAnimations != R.style.Animation_StreakGuard_Dialog) {
            window.setWindowAnimations(R.style.Animation_StreakGuard_Dialog)
        }
    }
}

@Composable
internal fun DialogAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color = Color.Unspecified,
) {
    val interactions = remember { MutableInteractionSource() }
    TextButton(onClick, modifier = Modifier.pressScale(interactions), enabled = enabled, interactionSource = interactions) {
        AnimatedContent(label, transitionSpec = { statusContentMotion() }, label = "Dialog action") { text ->
            Text(text, color = color)
        }
    }
}

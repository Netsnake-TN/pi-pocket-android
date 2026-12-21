package dev.pocketpi.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset

/** One motion language for the Android shell: quick springs, no linear easing on large movement. */
object Motion {
    fun <T> expressive(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> spatial(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.9f,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    val enter: EnterTransition = fadeIn(animationSpec = expressive<Float>()) +
        slideInVertically(animationSpec = spatial<IntOffset>(), initialOffsetY = { it / 12 })
    val exit: ExitTransition = fadeOut(animationSpec = expressive<Float>()) +
        slideOutVertically(animationSpec = spatial<IntOffset>(), targetOffsetY = { it / 12 })
    val popEnter: EnterTransition = fadeIn(animationSpec = expressive<Float>()) +
        scaleIn(animationSpec = expressive<Float>(), initialScale = 0.94f)
    val popExit: ExitTransition = fadeOut(animationSpec = expressive<Float>()) +
        scaleOut(animationSpec = expressive<Float>(), targetScale = 0.96f)
}

/** Haptics for deliberate user actions only; passive progress never buzzes the phone. */
@Composable
fun actionHaptics(): HapticFeedback = LocalHapticFeedback.current

fun HapticFeedback.tap() = performHapticFeedback(HapticFeedbackType.TextHandleMove)

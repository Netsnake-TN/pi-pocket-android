package dev.pocketpi.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

@Composable
fun EdgeTabHandle(
    drawerOpen: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current

    // Awake = the full flared tab. Asleep = the slim edge line. Any touch wakes it again.
    var awake by remember { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    var wakeEpoch by remember { mutableIntStateOf(0) }
    var pull by remember { mutableStateOf(0f) }

    // Auto-hide after 5 s of no interaction, but never while the drawer is open or being dragged.
    LaunchedEffect(awake, dragging, drawerOpen, wakeEpoch) {
        if (drawerOpen) {
            awake = true
        } else if (awake && !dragging) {
            kotlinx.coroutines.delay(5_000L)
            if (!dragging && !drawerOpen) awake = false
        }
    }

    val awakeFraction by animateFloatAsState(
        targetValue = if (awake || dragging || drawerOpen) 1f else 0f,
        animationSpec = Motion.expressive(),
        label = "edgeTabAwake",
    )
    // Once the drawer is open the handle is in the way: fade it out, don't jump it away.
    val visibleFraction by animateFloatAsState(
        targetValue = if (drawerOpen) 0f else 1f,
        animationSpec = Motion.spatial(),
        label = "edgeTabVisible",
    )

    Canvas(
        modifier
            .width(22.dp)
            .height(88.dp)
            .graphicsLayer { translationX = pull }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    wakeEpoch++
                    var totalDrag = 0f
                    var moved = false
                    try {
                        dragging = true
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            totalDrag += change.positionChange().x
                            // Only a pull away from the left edge counts as opening.
                            if (!moved && totalDrag > viewConfiguration.touchSlop * 0.6f) {
                                moved = true
                                awake = true
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            if (moved) {
                                change.consume()
                                pull = totalDrag.coerceIn(0f, 24.dp.toPx())
                            }
                        }
                    } finally {
                        dragging = false
                        pull = 0f
                        wakeEpoch++
                    }
                    // A tap always opens. A pull opens only if it went outward; a drag back toward
                    // the edge is a cancel, not an open. This drawer has no partial state to settle
                    // into - M3 animates the rest of the travel.
                    val shouldOpen = !moved || totalDrag > viewConfiguration.touchSlop * 0.6f
                    if (shouldOpen) {
                        if (!moved) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        awake = true
                        onOpen()
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val awakeF = awakeFraction.coerceIn(0f, 1f)

        val maxTabW = 15.dp.toPx()
        val tabW = maxTabW * awakeF
        val bodyH = 58.dp.toPx()
        val outerR = 8.dp.toPx()
        val flareR = 9.dp.toPx()

        if (tabW > 0.5f) {
            val topY = (h - bodyH) / 2f
            val bottomY = topY + bodyH
            val or = outerR.coerceAtMost(bodyH / 2f).coerceAtMost(tabW / 2f)
            val fr = flareR.coerceAtMost((h - bodyH) / 2f).coerceAtMost((tabW - or).coerceAtLeast(0f))

            val path = Path().apply {
                val rightX = tabW
                moveTo(0f, topY - fr)
                if (fr > 0.5f) {
                    arcTo(Rect(0f, topY - 2f * fr, 2f * fr, topY), 180f, -90f, false)
                }
                lineTo(rightX - or, topY)
                if (or > 0.5f) {
                    arcTo(Rect(rightX - 2f * or, topY, rightX, topY + 2f * or), 270f, 90f, false)
                }
                lineTo(rightX, bottomY - or)
                if (or > 0.5f) {
                    arcTo(Rect(rightX - 2f * or, bottomY - 2f * or, rightX, bottomY), 0f, 90f, false)
                }
                lineTo(fr, bottomY)
                if (fr > 0.5f) {
                    arcTo(Rect(0f, bottomY, 2f * fr, bottomY + 2f * fr), 270f, -90f, false)
                }
                lineTo(0f, topY - fr)
                close()
            }
            drawPath(path, D.surface.copy(alpha = 0.96f * awakeF))
        }

        // The accent spine: centred in the tab when awake, retreating to a slim line on the edge
        // as it sleeps. This is the only thing left when the tab has retracted.
        val edgeInset = 1.8.dp.toPx()
        val awakeInset = maxTabW * 0.48f
        val inset = edgeInset + (awakeInset - edgeInset) * awakeF
        val halfLen = h * (0.22f - 0.05f * awakeF)
        drawLine(
            color = D.clay.copy(alpha = (0.54f + 0.38f * awakeF) * visibleFraction),
            start = androidx.compose.ui.geometry.Offset(inset, h * 0.5f - halfLen),
            end = androidx.compose.ui.geometry.Offset(inset, h * 0.5f + halfLen),
            strokeWidth = 2.2.dp.toPx() + 0.5.dp.toPx() * awakeF,
            cap = StrokeCap.Round,
        )
    }
}

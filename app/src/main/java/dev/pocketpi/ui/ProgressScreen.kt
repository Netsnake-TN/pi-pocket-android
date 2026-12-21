package dev.pocketpi.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One loading language for every waiting surface: the brand mark, one status line, one determinate
 * bar and one meta line. Dialogs use the compact form; full screens include the version footer.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UnifiedProgress(
    stage: String,
    fraction: Float,
    step: Int,
    total: Int,
    elapsedMs: Long,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    slow: Boolean = false,
    version: String? = null,
    failure: String? = null,
    onRetry: (() -> Unit)? = null,
    onLogs: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = Motion.expressive(),
        label = "unifiedProgress",
    )
    val logoSize = if (compact) 72.dp else 120.dp
    val titleSize = if (compact) 20.sp else 34.sp
    val stageSize = if (compact) 14.sp else 16.sp
    val stableStage = stage.substringBefore(" · ")
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(if (compact) Alignment.Center else Alignment.Center)
                .offset(y = if (compact) 0.dp else (-24).dp)
                .widthIn(max = 360.dp)
                .padding(horizontal = if (compact) 8.dp else 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CookieLogo(size = logoSize, animating = failure == null && !reduceMotion)
            Spacer(Modifier.height(if (compact) 16.dp else 28.dp))
            Text(
                "Pi Pocket",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = titleSize, fontWeight = FontWeight.Bold),
                color = D.text,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
            AnimatedContent(
                targetState = failure ?: if (slow) "slow" else stableStage,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                label = "progressStatus",
            ) { key ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (failure != null) {
                        Text(
                            "Couldn't start: $stage",
                            style = MaterialTheme.typography.titleMedium,
                            color = D.text,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            failure,
                            style = MaterialTheme.typography.bodyMedium,
                            color = D.muted,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            onRetry?.let {
                                Button(onClick = it, colors = ButtonDefaults.buttonColors(containerColor = D.clay, contentColor = D.onClay)) {
                                    Text("Retry")
                                }
                            }
                            onLogs?.let { FilledTonalButton(onClick = it) { Text("View logs") } }
                        }
                    } else {
                        Text(
                            if (slow) "Taking longer than usual" else stage,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = stageSize),
                            color = D.text,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
                        LinearProgressIndicator(
                            progress = { animated },
                            modifier = Modifier.width(240.dp).height(8.dp),
                            color = D.clay,
                            trackColor = D.surface,
                            gapSize = 4.dp,
                            drawStopIndicator = {
                                ProgressIndicatorDefaults.drawStopIndicator(
                                    drawScope = this,
                                    stopSize = 4.dp,
                                    color = D.clay,
                                    strokeCap = StrokeCap.Round,
                                )
                            },
                        )
                        Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                        Text(
                            if (slow) "$stage · ${elapsedMs / 1000} s" else "Step $step of $total · ${elapsedMs / 1000} s",
                            style = MaterialTheme.typography.bodySmall,
                            color = D.muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        if (!compact && version != null) {
            Text(
                version,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = D.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 34.dp),
            )
        }
    }
}

@Composable
private fun CookieLogo(size: androidx.compose.ui.unit.Dp, animating: Boolean) {
    val transition = rememberInfiniteTransition(label = "cookie")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing)),
        label = "cookieRotation",
    )
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1_800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "cookiePulse",
    )
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Image(
            painterResource(dev.pocketpi.R.drawable.startup_badge),
            contentDescription = null,
            colorFilter = ColorFilter.tint(D.clay),
            modifier = Modifier.matchParentSize().graphicsLayer {
                if (animating) {
                    rotationZ = angle
                    scaleX = pulse
                    scaleY = pulse
                }
            },
        )
        Icon(
            painterResource(dev.pocketpi.R.drawable.ic_pi_glyph),
            contentDescription = null,
            tint = D.onClay,
            modifier = Modifier.size(size * 1.14f),
        )
    }
}

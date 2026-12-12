package com.thatboringcoder.twosync.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

internal enum class RouteState { Idle, InFlight, Paused, Failed, Setup }

@Composable
internal fun TransferRoute(state: RouteState, accent: Color) {
    val illustration = remember { PaperRoute() }
    val pulse = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(state) }
    LaunchedEffect(state) {
        val completed = previous == RouteState.InFlight && state == RouteState.Idle
        previous = state
        pulse.snapTo(0f)
        if (completed) {
            pulse.animateTo(0f, keyframes {
                durationMillis = 1120
                0f at 0
                1f at 155
                .66f at 310
                .8f at 435
                .77f at 900
            })
        }
    }
    // Remove the infinite animation entirely at rest. Read frame values only during draw.
    val flight = if (state == RouteState.InFlight) {
        rememberInfiniteTransition(label = "Paper route").animateFloat(
            initialValue = .25f, targetValue = 1.25f,
            animationSpec = infiniteRepeatable(tween(2350, easing = LinearEasing)),
            label = "Out and back"
        )
    } else null
    Canvas(Modifier.widthIn(max = 380.dp).fillMaxWidth().height(76.dp)) {
        drawIntoCanvas { canvas ->
            illustration.draw(
                canvas.nativeCanvas, size.width, size.height,
                (if (state == RouteState.Paused) SubtleText else accent).toArgb(),
                (flight?.value ?: 0f) % 1f, flight != null,
                state == RouteState.Paused, state == RouteState.Failed, pulse.value
            )
        }
    }
}

@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed) .968f else 1f,
        spring(dampingRatio = .68f, stiffness = 700f), label = "Row press"
    )
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

@Composable
internal fun Modifier.arrive(key: String): Modifier {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(230)) }
    return graphicsLayer {
        translationY = 14.dp.toPx() * (1 - progress.value)
        alpha = .25f + .75f * progress.value
    }
}

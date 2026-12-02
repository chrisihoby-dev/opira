package org.opira.mobile.components.text

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow.Companion.Clip
import androidx.compose.ui.unit.dp
import org.opira.mobile.theme.Dimens

private const val DEFAULT_SPEED = 1000

@Composable
fun MarqueeTextLine(
    items: List<String>,
    modifier: Modifier = Modifier,
    separator: String = "   •   ",
    speedDpPerSecond: Float = 40f,
) {
    if (items.isEmpty()) return

    val density = LocalDensity.current
    val speedPxPerSecond = with(density) { speedDpPerSecond.dp.toPx() }
    val text = items.joinToString(separator)
    val textStyle = MaterialTheme.typography.bodyMedium

    var textWidthPx by remember { mutableStateOf(0f) }

    val offset = remember { Animatable(0f) }

    // Animate horizontal scroll of the full, unconstrained text width plus spacer for a seamless loop
    LaunchedEffect(textWidthPx, speedPxPerSecond) {
        if (textWidthPx == 0f || speedPxPerSecond <= 0f) return@LaunchedEffect
        val spacerWidthPx = with(density) { Dimens.lg.toPx() }
        val travel = textWidthPx + spacerWidthPx
        while (true) {
            offset.snapTo(0f)
            val duration = ((travel / speedPxPerSecond) * DEFAULT_SPEED).toInt().coerceAtLeast(1)
            offset.animateTo(
                targetValue = travel,
                animationSpec = tween(
                    durationMillis = duration,
                    easing = LinearEasing
                )
            )
        }
    }

    // Use modulo of travel to avoid any chance of overshoot frames causing overlap
    val spacerWidthPx = with(density) { Dimens.lg.toPx() }
    val travelPx = textWidthPx + spacerWidthPx
    val effectiveOffset = if (travelPx > 0f) (offset.value % travelPx) else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.xxs)
            .graphicsLayer { clip = true }
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart
        ) {
            val x1 = -effectiveOffset
            val x2 = x1 + travelPx
            Text(
                text = text,
                style = textStyle,
                maxLines = 1,
                overflow = Clip,
                softWrap = false,
                modifier = Modifier
                    .wrapContentWidth(unbounded = true)
                    .graphicsLayer { translationX = x1 }
                    .onGloballyPositioned {
                        textWidthPx = it.size.width.toFloat()
                    }
            )
            if (textWidthPx > 0f) {
                Text(
                    text = text,
                    style = textStyle,
                    maxLines = 1,
                    overflow = Clip,
                    softWrap = false,
                    modifier = Modifier
                        .wrapContentWidth(unbounded = true)
                        .graphicsLayer { translationX = x2 }
                )
            }
        }
    }
}

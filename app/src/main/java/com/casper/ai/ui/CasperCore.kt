package com.casper.ai.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.casper.ai.core.CasperStatus

@Composable
fun CasperCore(status: CasperStatus, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "casper-commander")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(if (status == CasperStatus.THINKING) 2200 else 9000, easing = FastOutSlowInEasing)
        ),
        label = "rotation"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "pulse"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val min = size.minDimension
            val radius = min * 0.31f
            val activeColor = when (status) {
                CasperStatus.ERROR -> SignalPink
                CasperStatus.EXECUTING -> SignalAmber
                else -> CasperViolet
            }
            val energized = status != CasperStatus.IDLE

            // Soft status halo. The mark itself stays clean; state is communicated through light and motion.
            drawCircle(
                activeColor.copy(alpha = if (energized) 0.12f else 0.045f),
                radius = radius * 1.48f * if (energized) pulse else 1f,
                center = c
            )

            // The Commander: a deliberately broken C with rounded ends.
            drawArc(
                color = TextPrimary.copy(alpha = if (status == CasperStatus.ERROR) 0.78f else 0.96f),
                startAngle = 42f,
                sweepAngle = 276f,
                useCenter = false,
                topLeft = Offset(c.x - radius, c.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = radius * 0.31f, cap = StrokeCap.Round)
            )

            if (status == CasperStatus.THINKING || status == CasperStatus.EXECUTING) {
                drawArc(
                    color = activeColor.copy(alpha = 0.72f),
                    startAngle = rotation,
                    sweepAngle = 56f,
                    useCenter = false,
                    topLeft = Offset(c.x - radius * 1.28f, c.y - radius * 1.28f),
                    size = Size(radius * 2.56f, radius * 2.56f),
                    style = Stroke(width = radius * 0.035f, cap = StrokeCap.Round)
                )
            }

            // Four-point star: Casper's awake/active indicator.
            val starRadius = radius * 0.29f * if (energized) pulse else 0.92f
            val inner = starRadius * 0.23f
            val points = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x, c.y - starRadius)
                lineTo(c.x + inner, c.y - inner)
                lineTo(c.x + starRadius, c.y)
                lineTo(c.x + inner, c.y + inner)
                lineTo(c.x, c.y + starRadius)
                lineTo(c.x - inner, c.y + inner)
                lineTo(c.x - starRadius, c.y)
                lineTo(c.x - inner, c.y - inner)
                close()
            }
            drawPath(points, activeColor.copy(alpha = if (energized) 1f else 0.78f))
            drawCircle(activeColor.copy(alpha = if (energized) 0.16f else 0.07f), radius = starRadius * 1.7f, center = c)
        }
    }
}

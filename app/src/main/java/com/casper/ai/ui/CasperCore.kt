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
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun CasperCore(status: CasperStatus, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "casper-core")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(
                when (status) {
                    CasperStatus.THINKING -> 1900
                    CasperStatus.EXECUTING -> 1300
                    CasperStatus.LISTENING -> 4200
                    else -> 8000
                },
                easing = FastOutSlowInEasing,
            )
        ),
        label = "rotation",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(if (status == CasperStatus.LISTENING) 850 else 1500), RepeatMode.Reverse),
        label = "pulse",
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val min = size.minDimension
            val base = min * 0.34f
            val ringColor = when (status) {
                CasperStatus.ERROR -> SignalPink
                CasperStatus.EXECUTING -> SignalAmber
                CasperStatus.LISTENING -> CasperCyan
                CasperStatus.THINKING, CasperStatus.SPEAKING, CasperStatus.IDLE -> CasperPurple
            }
            val secondary = when (status) {
                CasperStatus.LISTENING -> CasperPurple
                CasperStatus.ERROR -> CasperPurple
                else -> CasperCyan
            }

            drawCircle(PanelEdge.copy(alpha = 0.58f), radius = base * 1.43f, center = c, style = Stroke(1.2f))
            drawCircle(ringColor.copy(alpha = 0.17f), radius = base * 1.23f * pulse, center = c, style = Stroke(5f))
            drawCircle(ringColor.copy(alpha = 0.90f), radius = base, center = c, style = Stroke(2.5f))
            drawCircle(secondary.copy(alpha = 0.34f), radius = base * 0.72f, center = c, style = Stroke(1.2f))
            drawCircle(secondary.copy(alpha = 0.90f), radius = base * 0.115f * pulse, center = c)
            drawCircle(SpaceBlack, radius = base * 0.065f, center = c)

            val arcs = listOf(0.16f to 0.18f, 0.41f to 0.10f, 0.66f to 0.15f, 0.87f to 0.07f)
            arcs.forEachIndexed { index, pair ->
                val start = rotation + pair.first * 360f + index * 11f
                val sweep = pair.second * 360f
                val r = base * (1.05f + index * 0.08f)
                drawArc(
                    color = if (index == 2) secondary.copy(alpha = 0.80f) else ringColor.copy(alpha = 0.82f),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(c.x - r, c.y - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(width = if (index == 2) 3.2f else 2f, cap = StrokeCap.Round),
                )
            }

            for (i in 0 until 24) {
                val angle = Math.toRadians((i * 15.0 + rotation * 0.15))
                val inner = base * 1.34f
                val outer = inner + if (i % 3 == 0) 11f else 6f
                drawLine(
                    color = if (i % 6 == 0) secondary.copy(alpha = 0.72f) else ringColor.copy(alpha = if (i % 3 == 0) 0.75f else 0.28f),
                    start = Offset(c.x + cos(angle).toFloat() * inner, c.y + sin(angle).toFloat() * inner),
                    end = Offset(c.x + cos(angle).toFloat() * outer, c.y + sin(angle).toFloat() * outer),
                    strokeWidth = 1.5f,
                )
            }
        }
    }
}

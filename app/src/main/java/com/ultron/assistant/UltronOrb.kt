package com.ultron.assistant

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

val Crimson = Color(0xFFFF2A3A)
val DeepRed = Color(0xFF6B0610)
val Ember = Color(0xFFFF7A6A)

@Composable
fun UltronOrb(active: Boolean, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "orb")
    val pulse by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(
            tween(if (active) 700 else 2200, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val spin by t.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(if (active) 2500 else 9000, easing = LinearEasing)),
        label = "spin"
    )

    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2f

        drawCircle(
            Brush.radialGradient(
                listOf(Crimson.copy(alpha = 0.40f + 0.25f * pulse), Color.Transparent),
                center = c, radius = r
            ),
            radius = r, center = c
        )
        rotate(spin, c) {
            drawCircle(
                Crimson, radius = r * 0.62f, center = c,
                style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(40f, 22f)))
            )
        }
        val arcR = r * 0.78f
        rotate(-spin * 1.6f, c) {
            for (start in listOf(0f, 180f)) {
                drawArc(
                    Ember, startAngle = start, sweepAngle = 90f, useCenter = false,
                    topLeft = Offset(c.x - arcR, c.y - arcR), size = Size(arcR * 2, arcR * 2),
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        val core = r * 0.30f * (1f + 0.12f * pulse)
        drawCircle(
            Brush.radialGradient(listOf(Color.White, Crimson, DeepRed), center = c, radius = core),
            radius = core, center = c
        )
    }
}

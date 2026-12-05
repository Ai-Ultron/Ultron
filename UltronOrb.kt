package com.ultron.assistant

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

val Bg = Color(0xFF05080F)
val Panel = Color(0xFF0B1624)
val Cyan = Color(0xFF3DE8FF)
val CyanDim = Color(0xFF1B8FA8)
val Gold = Color(0xFFFFC933)
val Amber = Color(0xFFFF8A00)
val Mint = Color(0xFF5CFFB0)
val Muted = Color(0xFF8AA0B4)

@Composable
fun visionFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Cyan,
    unfocusedBorderColor = Color(0xFF2A3B4D),
    cursorColor = Cyan,
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedLabelColor = Cyan,
    unfocusedLabelColor = Muted
)

/** Arc-reactor style HUD with a glowing Mind-Stone core. */
@Composable
fun UltronOrb(state: UState, modifier: Modifier = Modifier) {
    val active = state != UState.IDLE
    val t = rememberInfiniteTransition(label = "orb")
    val pulse by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (active) 650 else 2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    val spin by t.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(if (active) 6000 else 22000, easing = LinearEasing)),
        label = "spin"
    )
    val spin2 by t.animateFloat(
        360f, 0f,
        infiniteRepeatable(tween(if (active) 3500 else 12000, easing = LinearEasing)),
        label = "spin2"
    )
    val ring = when (state) {
        UState.THINKING -> Gold
        UState.SPEAKING -> Mint
        else -> Cyan
    }

    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2f

        drawCircle(
            Brush.radialGradient(listOf(ring.copy(alpha = 0.28f + 0.18f * pulse), Color.Transparent), center = c, radius = r),
            radius = r, center = c
        )

        rotate(spin, c) {
            for (i in 0 until 72) {
                val a = Math.toRadians(i * 5.0)
                val major = i % 6 == 0
                val r1 = r * 0.93f
                val r2 = r * (if (major) 0.85f else 0.89f)
                drawLine(
                    ring.copy(alpha = if (major) 0.95f else 0.45f),
                    Offset(c.x + (cos(a) * r1).toFloat(), c.y + (sin(a) * r1).toFloat()),
                    Offset(c.x + (cos(a) * r2).toFloat(), c.y + (sin(a) * r2).toFloat()),
                    strokeWidth = (if (major) 2.dp else 1.dp).toPx()
                )
            }
        }

        drawCircle(ring.copy(alpha = 0.35f), radius = r * 0.80f, center = c, style = Stroke(1.dp.toPx()))

        rotate(spin2, c) {
            drawCircle(
                ring, radius = r * 0.72f, center = c,
                style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(34f, 18f)))
            )
        }

        val arcR = r * 0.62f
        rotate(spin * 2f, c) {
            for (s in listOf(0f, 120f, 240f)) {
                drawArc(
                    color = Gold.copy(alpha = 0.9f), startAngle = s, sweepAngle = 50f, useCenter = false,
                    topLeft = Offset(c.x - arcR, c.y - arcR), size = Size(arcR * 2, arcR * 2),
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        val hr = r * 0.46f
        val hex = Path()
        for (i in 0 until 6) {
            val a = Math.toRadians(60.0 * i - 90.0)
            val x = c.x + (cos(a) * hr).toFloat()
            val y = c.y + (sin(a) * hr).toFloat()
            if (i == 0) hex.moveTo(x, y) else hex.lineTo(x, y)
        }
        hex.close()
        rotate(-spin * 0.5f, c) { drawPath(hex, ring.copy(alpha = 0.8f), style = Stroke(2.dp.toPx())) }

        val core = r * 0.24f * (1f + 0.10f * pulse)
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFFFFF6C8), Gold, Amber, Color.Transparent), center = c, radius = core * 1.7f),
            radius = core * 1.7f, center = c
        )
        drawCircle(
            Brush.radialGradient(listOf(Color.White, Color(0xFFFFE680), Gold), center = c, radius = core),
            radius = core, center = c
        )
    }
}

package com.lucio.guzzobot.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Il marchio animato di GUZZOBOT dentro l'app: una G aperta a 55° in un
 * esagono, con l'occhio terminale che ogni tanto sbatte, l'antenna che
 * emette un segnale e tre nodi che orbitano — l'agente che percepisce e agisce.
 *
 * È disegnato in vettoriale, non è un'immagine: resta nitido a qualunque
 * misura e non pesa niente. La geometria è quella del marchio generativo
 * «G-Bot» (variante emblema, palette Acido Lime): coordinate in unità del
 * disegno originale, centrate sull'origine, scalate alla misura richiesta.
 * La splash resta col marchio di sempre.
 */
@Composable
fun GBotMark(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    animated: Boolean = true,
    nodes: Int = 3,
    antenna: Boolean = true,
) {
    val transition = rememberInfiniteTransition(label = "gbot")
    val orbit by if (animated) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(ORBIT_MILLIS, easing = LinearEasing)),
            label = "orbit",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }
    val blink by if (animated) {
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                keyframes {
                    durationMillis = 5_400
                    1f at 4_914
                    0.06f at 5_076
                    1f at 5_400
                },
            ),
            label = "blink",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    }
    val look by if (animated) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                keyframes {
                    durationMillis = 7_000
                    0f at 1_400
                    1f at 3_150 using FastOutSlowInEasing
                    1f at 7_000
                },
                repeatMode = RepeatMode.Reverse,
            ),
            label = "look",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }
    val ping by if (animated) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2_600, easing = PingEasing)),
            label = "ping",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.4f) }
    }
    val ping2 by if (animated) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3_400, easing = PingEasing)),
            label = "ping2",
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.4f) }
    }

    val shapes = remember { MarkShapes() }
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "GUZZOBOT" },
    ) {
        val unit = this.size.minDimension / VIEW
        translate(left = this.size.width / 2f, top = this.size.height / 2f) {
            scale(scale = unit, pivot = Offset.Zero) {
                drawMark(shapes, orbit, blink, look, ping, ping2, nodes, antenna)
            }
        }
    }
}

private const val VIEW = 404f
private const val ORBIT_MILLIS = 26_000

private val Primary = Color(0xFFB6FF29)
private val Accent = Color(0xFF25E0FF)
private val Middle = Color(0xFF6EF094)
private val Pupil = Color(0xFF081009)

private val PingEasing = androidx.compose.animation.core.CubicBezierEasing(0f, 0.55f, 0.45f, 1f)

/** I tracciati, calcolati una volta: non cambiano con l'animazione. */
private class MarkShapes {
    val hex = roundedHex(175f, 34f)
    val innerHex = roundedHex(163f, 26f)
    val traceA = Path().apply {
        moveTo(-128f, 44f); lineTo(-96f, 44f); lineTo(-78f, 62f); lineTo(-78f, 96f)
    }
    val traceB = Path().apply {
        moveTo(128f, -44f); lineTo(96f, -44f); lineTo(78f, -62f); lineTo(78f, -96f)
    }

    /** La G: arco di 305° da -55° a 0°, poi il braccio verso l'occhio. */
    val g = Path().apply {
        moveTo(57.36f, -81.92f)
        arcTo(Rect(-100f, -100f, 100f, 100f), -55f, -305f, false)
        lineTo(30f, 0f)
    }

    /** L'arco luminoso che precede il nodo guida nell'orbita. */
    val orbitTrail = Path().apply {
        arcTo(Rect(-150f, -150f, 150f, 150f), -36f, 30f, true)
    }

    private fun roundedHex(radius: Float, corner: Float): Path {
        val vertices = (0 until 6).map { index ->
            val angle = Math.toRadians((-90.0 + 60.0 * index))
            Offset((radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat())
        }
        fun toward(from: Offset, to: Offset): Offset {
            val dx = to.x - from.x
            val dy = to.y - from.y
            val length = hypot(dx, dy)
            return Offset(from.x + dx / length * corner, from.y + dy / length * corner)
        }
        return Path().apply {
            val first = toward(vertices[0], vertices[1])
            moveTo(first.x, first.y)
            for (step in 1..6) {
                val vertex = vertices[step % 6]
                val before = toward(vertex, vertices[(step + 5) % 6])
                val after = toward(vertex, vertices[(step + 1) % 6])
                lineTo(before.x, before.y)
                quadraticBezierTo(vertex.x, vertex.y, after.x, after.y)
            }
            close()
        }
    }
}

private fun DrawScope.drawMark(
    shapes: MarkShapes,
    orbit: Float,
    blink: Float,
    look: Float,
    ping: Float,
    ping2: Float,
    nodes: Int,
    antenna: Boolean,
) {
    val gradient = Brush.linearGradient(
        colors = listOf(Primary, Middle, Accent),
        start = Offset(-120f, -140f),
        end = Offset(140f, 140f),
    )
    // La piastra: esagono scuro con un riflesso in alto a sinistra.
    drawPath(
        shapes.hex,
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color(0xFF18261D),
                0.55f to Color(0xFF0D1511),
                1f to Color(0xFF080D0B),
            ),
            center = Offset(-45f, -77f),
            radius = 320f,
        ),
    )
    // Il bagliore, fatto a strati: niente sfocature, che costano su ogni fotogramma.
    drawPath(shapes.hex, brush = gradient, style = Stroke(width = 12f), alpha = 0.08f)
    drawPath(shapes.hex, brush = gradient, style = Stroke(width = 3f))
    drawPath(shapes.innerHex, color = Color.White, style = Stroke(width = 1.4f), alpha = 0.05f)

    // Le piste del circuito.
    val trace = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(shapes.traceA, color = Primary, style = trace, alpha = 0.3f)
    drawPath(shapes.traceB, color = Primary, style = trace, alpha = 0.3f)
    drawCircle(Primary, radius = 3f, center = Offset(-78f, 96f), alpha = 0.5f)
    drawCircle(Primary, radius = 3f, center = Offset(78f, -96f), alpha = 0.5f)

    // I nodi in orbita.
    if (nodes > 0) {
        rotate(degrees = orbit, pivot = Offset.Zero) {
            drawPath(
                shapes.orbitTrail,
                color = Primary,
                style = Stroke(width = 6.2f, cap = StrokeCap.Round),
                alpha = 0.38f,
            )
            val colors = listOf(Primary, Accent, Middle)
            for (index in 0 until nodes) {
                val angle = Math.toRadians(index * 360.0 / nodes)
                val center = Offset((150 * cos(angle)).toFloat(), (150 * sin(angle)).toFloat())
                val color = colors[index % 3]
                val lead = index == 0
                if (lead) {
                    val grow = 0.55f + 1.5f * ping2
                    // Come il «ping» del marchio: si allarga e svanisce nei primi tre quarti.
                    val fade = (1f - ping2 / 0.75f).coerceIn(0f, 1f)
                    drawCircle(color, radius = 15f * grow, center = center, alpha = 0.8f * fade)
                    drawCircle(color, radius = 14f, center = center, style = Stroke(width = 1.5f), alpha = 0.5f)
                } else {
                    drawCircle(color, radius = 12f, center = center, alpha = 0.16f)
                }
                drawCircle(color, radius = if (lead) 9f else 6.5f, center = center)
            }
        }
    }

    // L'antenna, col suo segnale.
    if (antenna) {
        drawLine(
            Primary,
            start = Offset(0f, -109f),
            end = Offset(0f, -136f),
            strokeWidth = 12.1f,
            cap = StrokeCap.Round,
        )
        val grow = 0.55f + 1.5f * ping
        val fade = (0.85f * (1f - ping / 0.75f)).coerceIn(0f, 0.85f)
        drawCircle(Primary, radius = 9f * grow, center = Offset(0f, -146f), style = Stroke(width = 2f), alpha = 0.4f * fade / 0.85f)
        drawCircle(Primary, radius = 8.5f, center = Offset(0f, -146f))
    }

    // La G.
    drawPath(shapes.g, brush = gradient, style = Stroke(width = 36f, cap = StrokeCap.Round, join = StrokeJoin.Round), alpha = 0.10f)
    drawPath(shapes.g, brush = gradient, style = Stroke(width = 22f, cap = StrokeCap.Round, join = StrokeJoin.Round))

    // L'occhio terminale: sbatte, e ogni tanto guarda di lato.
    scale(scaleX = 1f, scaleY = blink, pivot = Offset(30f, 0f)) {
        drawCircle(Accent, radius = 21.2f, center = Offset(30f, 0f), style = Stroke(width = 1.5f), alpha = 0.3f)
        drawCircle(Accent, radius = 17.2f, center = Offset(30f, 0f))
        drawCircle(Pupil, radius = 7.2f, center = Offset(30f + 2.6f * look, -1.4f * look))
        drawCircle(Color.White, radius = 3.4f, center = Offset(24.9f, -5.5f), alpha = 0.92f)
    }
}

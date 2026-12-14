package com.example.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.theme.HudGridCyan
import com.example.ui.theme.HudRedEye
import com.example.ui.theme.HudRedEyeCore
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun HudGridBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val containerGlow = MaterialTheme.colorScheme.primaryContainer
    val gridColor = HudGridCyan

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = bg)

            // Subtle holographic radial depth matching the blue HUD reference
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        containerGlow.copy(alpha = 0.34f),
                        bg.copy(alpha = 0.0f)
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.36f),
                    radius = size.maxDimension * 0.65f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        gridColor.copy(alpha = 0.09f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.78f),
                    radius = size.maxDimension * 0.52f
                )
            )

            // Precision square HUD grid lines
            val stepPx = 34.dp.toPx()
            val strokePx = 0.7.dp.toPx()
            var x = 0f
            while (x <= size.width) {
                drawLine(
                    color = gridColor.copy(alpha = 0.075f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = strokePx
                )
                x += stepPx
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(
                    color = gridColor.copy(alpha = 0.075f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = strokePx
                )
                y += stepPx
            }
        }
        content()
    }
}

@Composable
fun JarvisIronManHud(
    modifier: Modifier = Modifier,
    animateHud: Boolean = true
) {
    val cyan = MaterialTheme.colorScheme.primary
    val secondaryCyan = MaterialTheme.colorScheme.secondary
    val bgTint = MaterialTheme.colorScheme.background

    val outerRotation: Float
    val innerRotation: Float
    val eyePulseAlpha: Float

    if (animateHud) {
        val transition = rememberInfiniteTransition(label = "jarvis_hud_transition")
        outerRotation = transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 22_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "hud_outer_ring_rotation"
        ).value
        innerRotation = transition.animateFloat(
            initialValue = 360f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 32_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "hud_inner_arc_rotation"
        ).value
        eyePulseAlpha = transition.animateFloat(
            initialValue = 0.14f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ironman_red_eye_pulse"
        ).value
    } else {
        outerRotation = 0f
        innerRotation = 0f
        eyePulseAlpha = 0.92f
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Jarvis Iron Man HUD emblem"
        }
    ) {
        val radius = size.minDimension * 0.48f
        val center = Offset(size.width / 2f, size.height / 2f)

        // Soft cyan ambient aura behind the HUD rings
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    cyan.copy(alpha = 0.18f),
                    secondaryCyan.copy(alpha = 0.06f),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.15f
            ),
            radius = radius * 1.15f,
            center = center
        )

        // Slowly rotating outer HUD rings ("chakkar")
        rotate(degrees = outerRotation, pivot = center) {
            // Outer dotted ring (60 dots)
            val dotRadius = radius * 0.96f
            val dotSize = (radius * 0.018f).coerceAtLeast(1.2.dp.toPx())
            for (i in 0 until 60) {
                val angleRad = (i * 6.0) * (PI / 180.0)
                val dx = center.x + (dotRadius * cos(angleRad)).toFloat()
                val dy = center.y + (dotRadius * sin(angleRad)).toFloat()
                val alpha = if (i % 5 == 0) 0.92f else 0.48f
                drawCircle(
                    color = cyan.copy(alpha = alpha),
                    radius = if (i % 5 == 0) dotSize * 1.25f else dotSize,
                    center = Offset(dx, dy)
                )
            }

            // Ruler hairline + inward radial ticks
            val tickOuterR = radius * 0.89f
            drawCircle(
                color = cyan.copy(alpha = 0.42f),
                radius = tickOuterR,
                center = center,
                style = Stroke(width = 1.1.dp.toPx())
            )
            for (i in 0 until 48) {
                val isMajor = i % 4 == 0
                val tickInnerR = radius * if (isMajor) 0.80f else 0.845f
                val angleRad = (i * 7.5) * (PI / 180.0)
                val cosA = cos(angleRad).toFloat()
                val sinA = sin(angleRad).toFloat()
                drawLine(
                    color = cyan.copy(alpha = if (isMajor) 0.88f else 0.45f),
                    start = Offset(center.x + tickInnerR * cosA, center.y + tickInnerR * sinA),
                    end = Offset(center.x + tickOuterR * cosA, center.y + tickOuterR * sinA),
                    strokeWidth = if (isMajor) 1.8.dp.toPx() else 1.0.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 4 thick glowing segmented HUD arcs
            val mainArcR = radius * 0.77f
            val mainArcTopLeft = Offset(center.x - mainArcR, center.y - mainArcR)
            val mainArcSize = Size(mainArcR * 2f, mainArcR * 2f)
            val arcAngles = listOf(-12f, 82f, 174f, 268f)
            val arcSweeps = listOf(58f, 64f, 52f, 62f)
            arcAngles.forEachIndexed { idx, startAngle ->
                drawArc(
                    color = cyan.copy(alpha = 0.20f),
                    startAngle = startAngle,
                    sweepAngle = arcSweeps[idx],
                    useCenter = false,
                    topLeft = mainArcTopLeft,
                    size = mainArcSize,
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Butt)
                )
                drawArc(
                    color = cyan.copy(alpha = 0.90f),
                    startAngle = startAngle,
                    sweepAngle = arcSweeps[idx],
                    useCenter = false,
                    topLeft = mainArcTopLeft,
                    size = mainArcSize,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // Counter-rotating delicate inner arc ring
        rotate(degrees = innerRotation, pivot = center) {
            val innerArcR = radius * 0.67f
            val innerTopLeft = Offset(center.x - innerArcR, center.y - innerArcR)
            val innerSize = Size(innerArcR * 2f, innerArcR * 2f)
            listOf(20f, 145f, 265f).forEach { startAngle ->
                drawArc(
                    color = secondaryCyan.copy(alpha = 0.72f),
                    startAngle = startAngle,
                    sweepAngle = 78f,
                    useCenter = false,
                    topLeft = innerTopLeft,
                    size = innerSize,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            val fineInnerR = radius * 0.59f
            drawCircle(
                color = cyan.copy(alpha = 0.28f),
                radius = fineInnerR,
                center = center,
                style = Stroke(width = 0.9.dp.toPx())
            )
        }

        // Stationary Iron Man helmet wireframe + pulsing Red eyes
        drawIronManHelmet(
            center = center,
            scale = radius * 0.54f,
            wireColor = cyan,
            fillBackdrop = bgTint,
            eyeAlpha = eyePulseAlpha,
            strokeScale = (radius / 100f).coerceIn(0.45f, 1.35f)
        )
    }
}

@Composable
fun JarvisMiniBadge(modifier: Modifier = Modifier) {
    val cyan = MaterialTheme.colorScheme.primary
    val bgTint = MaterialTheme.colorScheme.surfaceContainerHigh

    val transition = rememberInfiniteTransition(label = "jarvis_mini_transition")
    val ringRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mini_ring_rot"
    )
    val eyeAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mini_eye_alpha"
    )

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Jarvis AI emblem"
        }
    ) {
        val radius = size.minDimension * 0.48f
        val center = Offset(size.width / 2f, size.height / 2f)

        drawCircle(color = bgTint, radius = radius, center = center)

        rotate(degrees = ringRotation, pivot = center) {
            val arcR = radius * 0.90f
            val arcTopLeft = Offset(center.x - arcR, center.y - arcR)
            val arcSize = Size(arcR * 2f, arcR * 2f)
            listOf(0f, 120f, 240f).forEach { startAngle ->
                drawArc(
                    color = cyan.copy(alpha = 0.85f),
                    startAngle = startAngle,
                    sweepAngle = 82f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        drawIronManHelmet(
            center = center,
            scale = radius * 0.68f,
            wireColor = cyan,
            fillBackdrop = bgTint,
            eyeAlpha = eyeAlpha,
            strokeScale = 0.55f
        )
    }
}

private fun DrawScope.drawIronManHelmet(
    center: Offset,
    scale: Float,
    wireColor: Color,
    fillBackdrop: Color,
    eyeAlpha: Float,
    strokeScale: Float
) {
    fun pt(x: Float, y: Float) = Offset(center.x + x * scale, center.y + y * scale)

    // Outer helmet silhouette
    val outerHelmet = Path().apply {
        moveTo(pt(0f, -0.94f).x, pt(0f, -0.94f).y)
        cubicTo(
            pt(0.42f, -0.94f).x, pt(0.42f, -0.94f).y,
            pt(0.62f, -0.68f).x, pt(0.62f, -0.68f).y,
            pt(0.64f, -0.26f).x, pt(0.64f, -0.26f).y
        )
        lineTo(pt(0.68f, -0.10f).x, pt(0.68f, -0.10f).y)
        lineTo(pt(0.62f, 0.26f).x, pt(0.62f, 0.26f).y)
        lineTo(pt(0.54f, 0.44f).x, pt(0.54f, 0.44f).y)
        lineTo(pt(0.32f, 0.82f).x, pt(0.32f, 0.82f).y)
        lineTo(pt(0.14f, 0.92f).x, pt(0.14f, 0.92f).y)
        lineTo(pt(-0.14f, 0.92f).x, pt(-0.14f, 0.92f).y)
        lineTo(pt(-0.32f, 0.82f).x, pt(-0.32f, 0.82f).y)
        lineTo(pt(-0.54f, 0.44f).x, pt(-0.54f, 0.44f).y)
        lineTo(pt(-0.62f, 0.26f).x, pt(-0.62f, 0.26f).y)
        lineTo(pt(-0.68f, -0.10f).x, pt(-0.68f, -0.10f).y)
        lineTo(pt(-0.64f, -0.26f).x, pt(-0.64f, -0.26f).y)
        cubicTo(
            pt(-0.62f, -0.68f).x, pt(-0.62f, -0.68f).y,
            pt(-0.42f, -0.94f).x, pt(-0.42f, -0.94f).y,
            pt(0f, -0.94f).x, pt(0f, -0.94f).y
        )
        close()
    }

    drawPath(path = outerHelmet, color = fillBackdrop.copy(alpha = 0.72f), style = Fill)
    drawPath(
        path = outerHelmet,
        color = wireColor.copy(alpha = 0.24f),
        style = Stroke(width = (3.4f * strokeScale).dp.toPx(), join = StrokeJoin.Round)
    )
    drawPath(
        path = outerHelmet,
        color = wireColor.copy(alpha = 0.92f),
        style = Stroke(width = (1.4f * strokeScale).dp.toPx(), join = StrokeJoin.Round)
    )

    // Inner faceplate outline
    val facePlate = Path().apply {
        moveTo(pt(0f, -0.34f).x, pt(0f, -0.34f).y)
        lineTo(pt(0.24f, -0.44f).x, pt(0.24f, -0.44f).y)
        lineTo(pt(0.49f, -0.22f).x, pt(0.49f, -0.22f).y)
        lineTo(pt(0.42f, 0.16f).x, pt(0.42f, 0.16f).y)
        lineTo(pt(0.24f, 0.50f).x, pt(0.24f, 0.50f).y)
        lineTo(pt(0.16f, 0.68f).x, pt(0.16f, 0.68f).y)
        lineTo(pt(-0.16f, 0.68f).x, pt(-0.16f, 0.68f).y)
        lineTo(pt(-0.24f, 0.50f).x, pt(-0.24f, 0.50f).y)
        lineTo(pt(-0.42f, 0.16f).x, pt(-0.42f, 0.16f).y)
        lineTo(pt(-0.49f, -0.22f).x, pt(-0.49f, -0.22f).y)
        lineTo(pt(-0.24f, -0.44f).x, pt(-0.24f, -0.44f).y)
        close()
    }
    drawPath(
        path = facePlate,
        color = wireColor.copy(alpha = 0.85f),
        style = Stroke(width = (1.25f * strokeScale).dp.toPx(), join = StrokeJoin.Round)
    )

    // Forehead center panel & cheek/chin lines
    val detailStroke = (1.0f * strokeScale).dp.toPx()
    listOf(
        pt(-0.18f, -0.90f) to pt(-0.15f, -0.40f),
        pt(0.18f, -0.90f) to pt(0.15f, -0.40f),
        pt(-0.49f, -0.22f) to pt(-0.64f, -0.26f),
        pt(0.49f, -0.22f) to pt(0.64f, -0.26f),
        pt(-0.42f, 0.16f) to pt(-0.58f, 0.26f),
        pt(0.42f, 0.16f) to pt(0.58f, 0.26f),
        pt(-0.18f, 0.52f) to pt(0.18f, 0.52f),
        pt(-0.14f, 0.68f) to pt(-0.14f, 0.90f),
        pt(0.14f, 0.68f) to pt(0.14f, 0.90f),
        // Subtle collar/shoulder wireframe lines
        pt(-0.44f, 0.64f) to pt(-0.76f, 0.94f),
        pt(0.44f, 0.64f) to pt(0.76f, 0.94f)
    ).forEach { (start, end) ->
        drawLine(
            color = wireColor.copy(alpha = 0.60f),
            start = start,
            end = end,
            strokeWidth = detailStroke,
            cap = StrokeCap.Round
        )
    }

    // Glowing Red Eyes (Fade In / Fade Out)
    val leftEye = Path().apply {
        moveTo(pt(-0.40f, -0.10f).x, pt(-0.40f, -0.10f).y)
        lineTo(pt(-0.11f, -0.02f).x, pt(-0.11f, -0.02f).y)
        lineTo(pt(-0.14f, 0.08f).x, pt(-0.14f, 0.08f).y)
        lineTo(pt(-0.36f, 0.02f).x, pt(-0.36f, 0.02f).y)
        close()
    }
    val rightEye = Path().apply {
        moveTo(pt(0.40f, -0.10f).x, pt(0.40f, -0.10f).y)
        lineTo(pt(0.11f, -0.02f).x, pt(0.11f, -0.02f).y)
        lineTo(pt(0.14f, 0.08f).x, pt(0.14f, 0.08f).y)
        lineTo(pt(0.36f, 0.02f).x, pt(0.36f, 0.02f).y)
        close()
    }

    val haloStroke = Stroke(width = (5.2f * strokeScale).dp.toPx(), join = StrokeJoin.Round)
    listOf(leftEye, rightEye).forEach { eyePath ->
        drawPath(
            path = eyePath,
            color = HudRedEye.copy(alpha = eyeAlpha * 0.42f),
            style = haloStroke
        )
        drawPath(
            path = eyePath,
            color = HudRedEye.copy(alpha = eyeAlpha),
            style = Fill
        )
        drawPath(
            path = eyePath,
            color = HudRedEyeCore.copy(alpha = eyeAlpha * 0.65f),
            style = Stroke(width = (0.9f * strokeScale).dp.toPx(), join = StrokeJoin.Round)
        )
    }
}

package com.example.ui.auth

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.example.ui.theme.BgDeep
import com.example.ui.theme.HeroGrad1
import com.example.ui.theme.HeroGrad2
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.PinkSecondary
import com.example.ui.theme.PinkSoft
import kotlin.math.PI
import kotlin.math.sin

private data class FloatingHeartSeed(
    val xFraction: Float,
    val startOffset: Float,
    val speedMultiplier: Float,
    val radiusFraction: Float,
    val swayAmplitude: Float,
    val swayFrequency: Float,
    val baseRotation: Float,
    val color: Color,
    val maxAlpha: Float
)

/**
 * Continuous animated background layer featuring soft magenta-rose radial breathing
 * and drifting upward heart particles around the couple illustration.
 */
@Composable
fun FloatingLoveEffectsBackground(
    modifier: Modifier = Modifier,
    intensity: Float = 1f
) {
    val infinite = rememberInfiniteTransition(label = "love_bg_effects")
    val masterPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "love_particles_phase"
    )
    val glowPulse by infinite.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "love_glow_pulse"
    )

    val seeds = remember(PinkPrimary, PinkSecondary, PinkSoft) {
        listOf(
            FloatingHeartSeed(0.10f, 0.05f, 1.0f, 0.018f, 0.024f, 2f, -14f, PinkPrimary, 0.42f),
            FloatingHeartSeed(0.22f, 0.34f, 1.0f, 0.013f, 0.018f, 3f, 12f, PinkSoft, 0.36f),
            FloatingHeartSeed(0.35f, 0.72f, 2.0f, 0.015f, 0.022f, 2f, -8f, PinkSoft.copy(alpha = 0.9f), 0.34f),
            FloatingHeartSeed(0.48f, 0.18f, 1.0f, 0.020f, 0.020f, 2f, 9f, PinkPrimary, 0.38f),
            FloatingHeartSeed(0.62f, 0.56f, 2.0f, 0.012f, 0.026f, 3f, -18f, PinkSoft, 0.44f),
            FloatingHeartSeed(0.75f, 0.83f, 1.0f, 0.019f, 0.020f, 2f, 15f, PinkSecondary, 0.36f),
            FloatingHeartSeed(0.88f, 0.25f, 2.0f, 0.014f, 0.024f, 3f, -11f, PinkSoft, 0.40f),
            FloatingHeartSeed(0.16f, 0.61f, 1.0f, 0.011f, 0.015f, 2f, 6f, PinkSoft, 0.28f),
            FloatingHeartSeed(0.54f, 0.89f, 1.0f, 0.016f, 0.019f, 2f, -6f, PinkPrimary, 0.32f),
            FloatingHeartSeed(0.82f, 0.46f, 1.0f, 0.017f, 0.021f, 2f, 11f, PinkSecondary, 0.35f),
            FloatingHeartSeed(0.30f, 0.12f, 2.0f, 0.010f, 0.016f, 3f, -16f, PinkSoft, 0.30f),
            FloatingHeartSeed(0.69f, 0.08f, 1.0f, 0.013f, 0.017f, 2f, 13f, PinkPrimary, 0.30f)
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        // Soft ambient rose-crimson aurora behind upper-center stage
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PinkPrimary.copy(alpha = 0.20f * glowPulse * intensity),
                    PinkSecondary.copy(alpha = 0.09f * glowPulse * intensity),
                    Color.Transparent
                ),
                center = Offset(w * 0.50f, h * 0.36f),
                radius = w * 0.68f
            ),
            center = Offset(w * 0.50f, h * 0.36f),
            radius = w * 0.68f
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PinkSoft.copy(alpha = 0.11f * glowPulse * intensity),
                    Color.Transparent
                ),
                center = Offset(w * 0.20f, h * 0.78f),
                radius = w * 0.45f
            ),
            center = Offset(w * 0.20f, h * 0.78f),
            radius = w * 0.45f
        )

        // Drifting upward love hearts & sparkles
        seeds.forEachIndexed { idx, seed ->
            val progress = (masterPhase * seed.speedMultiplier + seed.startOffset) % 1f
            val y = h * (0.96f - progress * 0.94f)
            val sway = sin((progress * seed.swayFrequency * 2.0 * PI) + idx).toFloat() * (w * seed.swayAmplitude)
            val x = (w * seed.xFraction) + sway

            val edgeFade = when {
                progress < 0.14f -> progress / 0.14f
                progress > 0.80f -> (1f - progress) / 0.20f
                else -> 1f
            }.coerceIn(0f, 1f)
            val alpha = seed.maxAlpha * edgeFade * intensity
            if (alpha <= 0.01f) return@forEachIndexed

            val heartRadius = minOf(w, h) * seed.radiusFraction
            val rot = seed.baseRotation + sin(progress * 2.0 * PI).toFloat() * 10f

            rotate(degrees = rot, pivot = Offset(x, y)) {
                drawStylizedHeart(
                    center = Offset(x, y),
                    halfSize = heartRadius,
                    color = seed.color.copy(alpha = alpha),
                    outlineColor = PinkSoft.copy(alpha = alpha * 0.7f)
                )
            }

            // Tiny companion sparkle beside every second heart
            if (idx % 2 == 0) {
                val spAlpha = alpha * 0.65f * glowPulse
                drawCircle(
                    color = PinkSoft.copy(alpha = spAlpha),
                    radius = (heartRadius * 0.20f).coerceAtLeast(1.5f),
                    center = Offset(x + heartRadius * 1.45f, y - heartRadius * 0.9f)
                )
            }
        }
    }
}

/**
 * Custom dark-rose adapted illustration of the sitting couple leaning affectionately
 * under a luminous heart halo, misty horizon clouds, and an animated beating love heart.
 */
@Composable
fun SittingCoupleIllustration(
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "couple_anim")
    val heartFloat by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "couple_heart_bob"
    )
    val heartPulse by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "couple_heart_scale"
    )
    val auraAlpha by infinite.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.38f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "couple_aura_alpha"
    )

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 4f || h <= 4f) return@Canvas

            val cx = w * 0.50f
            val baseY = h * 0.90f

            // 1. Soft misty clouds along the horizon behind the couple
            val cloudColor = HeroGrad1
            val cloudHighlight = HeroGrad2.copy(alpha = 0.65f)
            drawCircle(cloudColor, radius = w * 0.14f, center = Offset(w * 0.17f, h * 0.78f))
            drawCircle(cloudColor, radius = w * 0.10f, center = Offset(w * 0.08f, h * 0.83f))
            drawCircle(cloudColor, radius = w * 0.14f, center = Offset(w * 0.84f, h * 0.78f))
            drawCircle(cloudColor, radius = w * 0.09f, center = Offset(w * 0.92f, h * 0.84f))

            // 2. Large translucent glowing rose heart halo behind the sitting couple
            val haloCenter = Offset(cx, h * 0.45f)
            val haloHalf = minOf(w, h) * 0.43f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        PinkPrimary.copy(alpha = auraAlpha),
                        PinkSecondary.copy(alpha = auraAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = haloCenter,
                    radius = haloHalf * 1.45f
                ),
                center = haloCenter,
                radius = haloHalf * 1.45f
            )
            drawStylizedHeart(
                center = haloCenter,
                halfSize = haloHalf,
                color = Color(0xFF43132B).copy(alpha = 0.78f),
                outlineColor = PinkPrimary.copy(alpha = 0.38f),
                strokeWidthPx = 2.2f
            )

            // Soft inner clouds over bottom corners of the heart halo
            drawCircle(cloudHighlight, radius = w * 0.09f, center = Offset(w * 0.20f, h * 0.74f))
            drawCircle(cloudHighlight, radius = w * 0.085f, center = Offset(w * 0.80f, h * 0.75f))

            // 3. LEFT PARTNER (Boy in cozy dark-rose hoodie, seen from behind)
            // Legs / sitting base left
            drawRoundRect(
                color = Color(0xFF1B1218),
                topLeft = Offset(cx - w * 0.32f, baseY - h * 0.13f),
                size = Size(w * 0.16f, h * 0.12f),
                cornerRadius = CornerRadius(h * 0.06f, h * 0.06f)
            )
            // Left sleeve & hoodie torso
            val boyBody = Path().apply {
                moveTo(cx - w * 0.25f, baseY)
                cubicTo(
                    cx - w * 0.28f, h * 0.68f,
                    cx - w * 0.23f, h * 0.46f,
                    cx - w * 0.12f, h * 0.43f
                )
                lineTo(cx - w * 0.01f, h * 0.44f)
                cubicTo(
                    cx + w * 0.05f, h * 0.54f,
                    cx + w * 0.05f, h * 0.76f,
                    cx + w * 0.02f, baseY
                )
                close()
            }
            drawPath(
                path = boyBody,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFF6D9D), Color(0xFFCF2B68))
                )
            )
            // Hoodie fold details & resting hood
            val hoodPath = Path().apply {
                moveTo(cx - w * 0.16f, h * 0.43f)
                cubicTo(
                    cx - w * 0.13f, h * 0.56f,
                    cx - w * 0.04f, h * 0.56f,
                    cx - w * 0.02f, h * 0.44f
                )
                cubicTo(
                    cx - w * 0.06f, h * 0.40f,
                    cx - w * 0.12f, h * 0.40f,
                    cx - w * 0.16f, h * 0.43f
                )
                close()
            }
            drawPath(hoodPath, color = Color(0xFFE03D78))
            drawPath(
                path = hoodPath,
                color = PinkSoft.copy(alpha = 0.6f),
                style = Stroke(width = 2.2f, join = StrokeJoin.Round)
            )
            // Subtle crease lines on hoodie
            drawLine(
                color = Color(0xFF8C1443).copy(alpha = 0.55f),
                start = Offset(cx - w * 0.18f, h * 0.62f),
                end = Offset(cx - w * 0.19f, h * 0.84f),
                strokeWidth = 2.2f,
                cap = StrokeCap.Round
            )

            // Neck & warm ear hint
            drawCircle(
                color = Color(0xFFF6C6AF),
                radius = w * 0.042f,
                center = Offset(cx - w * 0.075f, h * 0.39f)
            )
            // Boy's tousled dark hair
            drawCircle(
                color = Color(0xFF23161B),
                radius = w * 0.088f,
                center = Offset(cx - w * 0.095f, h * 0.305f)
            )
            val hairTufts = Path().apply {
                moveTo(cx - w * 0.18f, h * 0.30f)
                lineTo(cx - w * 0.19f, h * 0.25f)
                lineTo(cx - w * 0.15f, h * 0.27f)
                lineTo(cx - w * 0.14f, h * 0.20f)
                lineTo(cx - w * 0.10f, h * 0.23f)
                lineTo(cx - w * 0.06f, h * 0.20f)
                lineTo(cx - w * 0.05f, h * 0.25f)
                lineTo(cx - w * 0.01f, h * 0.25f)
                lineTo(cx - w * 0.02f, h * 0.33f)
                close()
            }
            drawPath(hairTufts, color = Color(0xFF23161B))

            // 4. RIGHT PARTNER (Girl leaning her head gently onto his shoulder)
            // Legs / sitting base right
            drawRoundRect(
                color = Color(0xFF1B1218),
                topLeft = Offset(cx + w * 0.16f, baseY - h * 0.13f),
                size = Size(w * 0.16f, h * 0.12f),
                cornerRadius = CornerRadius(h * 0.06f, h * 0.06f)
            )
            // Girl's cozy blush-rose sweater
            val girlBody = Path().apply {
                moveTo(cx - w * 0.01f, baseY)
                cubicTo(
                    cx - w * 0.02f, h * 0.72f,
                    cx + w * 0.01f, h * 0.52f,
                    cx + w * 0.08f, h * 0.49f
                )
                lineTo(cx + w * 0.20f, h * 0.51f)
                cubicTo(
                    cx + w * 0.27f, h * 0.62f,
                    cx + w * 0.28f, h * 0.78f,
                    cx + w * 0.24f, baseY
                )
                close()
            }
            drawPath(
                path = girlBody,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFD8E5), Color(0xFFEDA6C0))
                )
            )
            // Girl's flowing chestnut hair leaning toward left partner's shoulder
            val girlHair = Path().apply {
                moveTo(cx + w * 0.02f, h * 0.45f)
                cubicTo(
                    cx - w * 0.01f, h * 0.33f,
                    cx + w * 0.08f, h * 0.29f,
                    cx + w * 0.16f, h * 0.35f
                )
                cubicTo(
                    cx + w * 0.25f, h * 0.43f,
                    cx + w * 0.28f, h * 0.62f,
                    cx + w * 0.23f, h * 0.73f
                )
                cubicTo(
                    cx + w * 0.17f, h * 0.77f,
                    cx + w * 0.07f, h * 0.74f,
                    cx + w * 0.02f, h * 0.62f
                )
                close()
            }
            drawPath(
                path = girlHair,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF3E262D), Color(0xFF28171C))
                )
            )
            // Soft hair sheen stroke
            drawLine(
                color = Color(0xFF6B424E).copy(alpha = 0.55f),
                start = Offset(cx + w * 0.13f, h * 0.40f),
                end = Offset(cx + w * 0.19f, h * 0.64f),
                strokeWidth = 2.4f,
                cap = StrokeCap.Round
            )

            // 5. Soft feathered oval shadow beneath the sitting couple blending cleanly into BgDeep
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF14050C).copy(alpha = 0.56f),
                        Color(0xFF1A0710).copy(alpha = 0.24f),
                        Color.Transparent
                    ),
                    center = Offset(cx, baseY + h * 0.02f),
                    radius = w * 0.44f
                ),
                topLeft = Offset(cx - w * 0.44f, baseY - h * 0.045f),
                size = Size(w * 0.88f, h * 0.13f)
            )

            // 6. Floating beating love heart right between/above the couple
            val littleHeartCenter = Offset(
                cx + w * 0.055f,
                h * 0.20f + (heartFloat * h * 0.022f)
            )
            val littleHalf = minOf(w, h) * 0.068f * heartPulse
            rotate(degrees = 11f, pivot = littleHeartCenter) {
                drawStylizedHeart(
                    center = littleHeartCenter,
                    halfSize = littleHalf,
                    color = PinkPrimary,
                    outlineColor = PinkSoft,
                    strokeWidthPx = 2.0f
                )
                // Little motion flick lines underneath heart
                drawLine(
                    color = PinkSoft.copy(alpha = 0.78f),
                    start = Offset(littleHeartCenter.x - littleHalf * 0.45f, littleHeartCenter.y + littleHalf * 1.15f),
                    end = Offset(littleHeartCenter.x - littleHalf * 0.72f, littleHeartCenter.y + littleHalf * 1.55f),
                    strokeWidth = 2.2f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = PinkSoft.copy(alpha = 0.78f),
                    start = Offset(littleHeartCenter.x + littleHalf * 0.05f, littleHeartCenter.y + littleHalf * 1.20f),
                    end = Offset(littleHeartCenter.x - littleHalf * 0.18f, littleHeartCenter.y + littleHalf * 1.62f),
                    strokeWidth = 2.2f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

private fun DrawScope.drawStylizedHeart(
    center: Offset,
    halfSize: Float,
    color: Color,
    outlineColor: Color? = null,
    strokeWidthPx: Float = 1.5f
) {
    val path = Path().apply {
        moveTo(center.x, center.y + halfSize * 0.85f)
        cubicTo(
            center.x - halfSize * 1.38f, center.y + halfSize * 0.05f,
            center.x - halfSize * 0.92f, center.y - halfSize * 1.15f,
            center.x, center.y - halfSize * 0.34f
        )
        cubicTo(
            center.x + halfSize * 0.92f, center.y - halfSize * 1.15f,
            center.x + halfSize * 1.38f, center.y + halfSize * 0.05f,
            center.x, center.y + halfSize * 0.85f
        )
        close()
    }
    drawPath(path = path, color = color)
    if (outlineColor != null) {
        drawPath(
            path = path,
            color = outlineColor,
            style = Stroke(width = strokeWidthPx, join = StrokeJoin.Round)
        )
    }
}

/**
 * Crisp 4-color Google 'G' vector emblem drawn on Canvas.
 */
@Composable
fun GoogleMarkCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.21f
        val pad = stroke / 2f
        val arcSize = Size(w - stroke, h - stroke)
        val tl = Offset(pad, pad)

        // Blue arc (right + bottom-right)
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -15f,
            sweepAngle = 62f,
            useCenter = false,
            topLeft = tl,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        // Green arc (bottom)
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 45f,
            sweepAngle = 92f,
            useCenter = false,
            topLeft = tl,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        // Yellow arc (left)
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 135f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = tl,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        // Red arc (top)
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = 223f,
            sweepAngle = 95f,
            useCenter = false,
            topLeft = tl,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        // Horizontal bar of G
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(w * 0.50f, h * 0.50f),
            end = Offset(w - pad * 0.5f, h * 0.50f),
            strokeWidth = stroke * 0.92f,
            cap = StrokeCap.Butt
        )
    }
}

/**
 * Crisp official-style Facebook circular badge icon drawn on Canvas.
 */
@Composable
fun FacebookMarkCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(color = Color(0xFF1877F2), radius = minOf(w, h) / 2f)

        // Draw crisp lowercase 'f' inside the circle
        val fPath = Path().apply {
            moveTo(w * 0.56f, h * 0.96f)
            lineTo(w * 0.56f, h * 0.58f)
            lineTo(w * 0.67f, h * 0.58f)
            lineTo(w * 0.69f, h * 0.45f)
            lineTo(w * 0.56f, h * 0.45f)
            lineTo(w * 0.56f, h * 0.37f)
            cubicTo(
                w * 0.56f, h * 0.32f,
                w * 0.58f, h * 0.29f,
                w * 0.64f, h * 0.29f
            )
            lineTo(w * 0.70f, h * 0.29f)
            lineTo(w * 0.70f, h * 0.18f)
            cubicTo(
                w * 0.64f, h * 0.17f,
                w * 0.54f, h * 0.16f,
                w * 0.49f, h * 0.21f
            )
            cubicTo(
                w * 0.44f, h * 0.25f,
                w * 0.43f, h * 0.30f,
                w * 0.43f, h * 0.37f
            )
            lineTo(w * 0.43f, h * 0.45f)
            lineTo(w * 0.32f, h * 0.45f)
            lineTo(w * 0.32f, h * 0.58f)
            lineTo(w * 0.43f, h * 0.58f)
            lineTo(w * 0.43f, h * 0.96f)
            close()
        }
        drawPath(path = fPath, color = Color.White)
    }
}

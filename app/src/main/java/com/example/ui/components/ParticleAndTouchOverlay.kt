package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private data class FallingParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var radiusPx: Float,
    var alpha: Float,
    var phase: Float,
    var swaySpeed: Float,
    var isDiamond: Boolean
)

private data class TouchBurstParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var radiusPx: Float,
    var life: Float,
    var maxLife: Float
)

private data class TouchRippleRing(
    val x: Float,
    val y: Float,
    var age: Float,
    val duration: Float
)

/**
 * Global non-consuming overlay that renders theme-colored falling particles and
 * interactive touch ripples + bursts over every panel when enabled.
 */
@Composable
fun ParticleAndTouchOverlay(
    enabled: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val currentAccent by rememberUpdatedState(accentColor)
    val fallingParticles = remember { mutableStateListOf<FallingParticle>() }
    val burstParticles = remember { mutableStateListOf<TouchBurstParticle>() }
    val ripples = remember { mutableStateListOf<TouchRippleRing>() }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var frameTick by remember { mutableLongStateOf(0L) }

    fun spawnTouchBurst(x: Float, y: Float, count: Int, includeRipple: Boolean) {
        if (includeRipple && ripples.size < 18) {
            ripples.add(TouchRippleRing(x = x, y = y, age = 0f, duration = 0.56f))
        }
        val available = (96 - burstParticles.size).coerceAtLeast(0)
        val spawnCount = minOf(count, available)
        repeat(spawnCount) { i ->
            val angle = (2.0 * PI * i / spawnCount.coerceAtLeast(1)) + Random.nextDouble(-0.35, 0.35)
            val speed = Random.nextFloat() * 190f + 70f
            burstParticles.add(
                TouchBurstParticle(
                    x = x,
                    y = y,
                    vx = (cos(angle) * speed).toFloat(),
                    vy = (sin(angle) * speed - 35f).toFloat(),
                    radiusPx = Random.nextFloat() * 4.5f + 2.5f,
                    life = 0f,
                    maxLife = Random.nextFloat() * 0.38f + 0.42f
                )
            )
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled) {
            fallingParticles.clear()
            burstParticles.clear()
            ripples.clear()
            return@LaunchedEffect
        }

        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) {
                    0.016f
                } else {
                    ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                lastNanos = nanos

                val w = containerSize.width.toFloat()
                val h = containerSize.height.toFloat()
                if (w > 8f && h > 8f) {
                    // Seed falling particles up to 30
                    while (fallingParticles.size < 30) {
                        fallingParticles.add(
                            FallingParticle(
                                x = Random.nextFloat() * w,
                                y = Random.nextFloat() * h,
                                vx = Random.nextFloat() * 18f - 9f,
                                vy = Random.nextFloat() * 75f + 48f,
                                radiusPx = Random.nextFloat() * 5.2f + 2.4f,
                                alpha = Random.nextFloat() * 0.45f + 0.25f,
                                phase = Random.nextFloat() * 6.28f,
                                swaySpeed = Random.nextFloat() * 1.4f + 0.9f,
                                isDiamond = Random.nextFloat() < 0.28f
                            )
                        )
                    }

                    for (i in fallingParticles.indices) {
                        val p = fallingParticles[i]
                        p.phase += dt * p.swaySpeed
                        p.x += (p.vx + sin(p.phase) * 18f) * dt
                        p.y += p.vy * dt
                        if (p.y - p.radiusPx * 2f > h) {
                            p.y = -p.radiusPx * 2f
                            p.x = Random.nextFloat() * w
                        }
                        if (p.x < -20f) p.x = w + 16f
                        if (p.x > w + 20f) p.x = -16f
                    }
                }

                // Update touch burst particles
                var bIdx = burstParticles.lastIndex
                while (bIdx >= 0) {
                    val b = burstParticles[bIdx]
                    b.life += dt
                    if (b.life >= b.maxLife) {
                        burstParticles.removeAt(bIdx)
                    } else {
                        b.vy += 260f * dt // gentle gravity
                        b.x += b.vx * dt
                        b.y += b.vy * dt
                    }
                    bIdx--
                }

                // Update touch ripple rings
                var rIdx = ripples.lastIndex
                while (rIdx >= 0) {
                    val r = ripples[rIdx]
                    r.age += dt
                    if (r.age >= r.duration) {
                        ripples.removeAt(rIdx)
                    }
                    rIdx--
                }

                frameTick = nanos
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var lastDragX = -1000f
                var lastDragY = -1000f
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { change ->
                            val pos = change.position
                            if (change.changedToDownIgnoreConsumed()) {
                                lastDragX = pos.x
                                lastDragY = pos.y
                                spawnTouchBurst(pos.x, pos.y, count = 11, includeRipple = true)
                            } else if (change.pressed) {
                                val dist = hypot(pos.x - lastDragX, pos.y - lastDragY)
                                if (dist >= 28f) {
                                    lastDragX = pos.x
                                    lastDragY = pos.y
                                    spawnTouchBurst(pos.x, pos.y, count = 3, includeRipple = false)
                                }
                            }
                        }
                    }
                }
            }
    ) {
        content()

        if (enabled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Read frameTick so Compose redraws smoothly each animation frame
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                val baseColor = currentAccent
                val brightColor = lerp(baseColor, Color.White, 0.55f)

                // 1. Falling particles in chosen theme color
                fallingParticles.forEach { p ->
                    val center = Offset(p.x, p.y)
                    val haloRadius = p.radiusPx * 2.5f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                baseColor.copy(alpha = p.alpha * 0.55f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = haloRadius
                        ),
                        radius = haloRadius,
                        center = center
                    )
                    if (p.isDiamond) {
                        val s = p.radiusPx * 1.25f
                        val diamond = Path().apply {
                            moveTo(center.x, center.y - s)
                            lineTo(center.x + s * 0.78f, center.y)
                            lineTo(center.x, center.y + s)
                            lineTo(center.x - s * 0.78f, center.y)
                            close()
                        }
                        drawPath(
                            path = diamond,
                            color = brightColor.copy(alpha = (p.alpha * 1.15f).coerceAtMost(0.9f))
                        )
                    } else {
                        drawCircle(
                            color = brightColor.copy(alpha = (p.alpha * 1.15f).coerceAtMost(0.9f)),
                            radius = p.radiusPx,
                            center = center
                        )
                    }
                }

                // 2. Touch ripple rings
                ripples.forEach { r ->
                    val progress = (r.age / r.duration).coerceIn(0f, 1f)
                    val eased = 1f - (1f - progress) * (1f - progress)
                    val radius = (12.dp.toPx()) + eased * (56.dp.toPx())
                    val ringAlpha = (1f - progress) * 0.72f
                    val center = Offset(r.x, r.y)
                    drawCircle(
                        color = baseColor.copy(alpha = ringAlpha),
                        radius = radius,
                        center = center,
                        style = Stroke(width = (2.4f * (1f - progress * 0.5f)).dp.toPx())
                    )
                    drawCircle(
                        color = brightColor.copy(alpha = ringAlpha * 0.5f),
                        radius = radius * 0.58f,
                        center = center,
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }

                // 3. Touch burst particles
                burstParticles.forEach { b ->
                    val progress = (b.life / b.maxLife).coerceIn(0f, 1f)
                    val alpha = (1f - progress) * 0.92f
                    val pos = Offset(b.x, b.y)
                    drawCircle(
                        color = baseColor.copy(alpha = alpha * 0.45f),
                        radius = b.radiusPx * (1.9f - progress * 0.7f),
                        center = pos
                    )
                    drawCircle(
                        color = brightColor.copy(alpha = alpha),
                        radius = b.radiusPx * (1f - progress * 0.45f),
                        center = pos
                    )
                }
            }
        }
    }
}

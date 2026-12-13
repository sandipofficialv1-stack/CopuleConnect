package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AmberBg
import com.example.ui.theme.AmberBorder
import com.example.ui.theme.AmberGold
import com.example.ui.theme.BgDeep
import com.example.ui.theme.BgInput
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BgSurfaceElevated
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderRose
import com.example.ui.theme.GreenActive
import com.example.ui.theme.GreenPillBg
import com.example.ui.theme.GreenPillBorder
import com.example.ui.theme.HeroGrad1
import com.example.ui.theme.HeroGrad2
import com.example.ui.theme.HeroGrad3
import com.example.ui.theme.HeroGrad4
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.PinkSecondary
import com.example.ui.theme.PinkSoft
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RedPillBg
import com.example.ui.theme.RedPillBorder
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AnimatedCopulePanel(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ) + fadeIn(tween(240, easing = FastOutSlowInEasing)) +
            scaleIn(initialScale = 0.96f, animationSpec = tween(240, easing = FastOutSlowInEasing)),
        exit = shrinkVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + fadeOut(tween(180)) + scaleOut(targetScale = 0.96f, animationSpec = tween(180)),
        modifier = modifier
    ) {
        content()
    }
}

@Composable
fun CopuleCard(
    modifier: Modifier = Modifier,
    borderColor: Color = BorderRose,
    containerColor: Color = BgSurface,
    content: @Composable ColumnScope.() -> Unit
) {
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val enterProgress by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "card_open_anim"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = 0.65f + (0.35f * enterProgress)
                translationY = (1f - enterProgress) * 16f
                scaleX = 0.98f + (0.02f * enterProgress)
                scaleY = 0.98f + (0.02f * enterProgress)
            }
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

/**
 * Looping animated glow card used for all Announcement banners and Upcoming Features cards.
 */
@Composable
fun GlowingCopuleCard(
    modifier: Modifier = Modifier,
    glowColor: Color = PinkPrimary,
    secondaryGlowColor: Color = AmberGold,
    containerColor: Color = BgSurfaceElevated,
    content: @Composable ColumnScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "copule_glow_loop")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )
    val shimmerShift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_shimmer"
    )
    val animatedBorderBrush = Brush.linearGradient(
        colors = listOf(
            glowColor.copy(alpha = 0.45f + 0.55f * pulse),
            secondaryGlowColor.copy(alpha = 0.40f + 0.55f * (1f - shimmerShift * 0.4f)),
            glowColor.copy(alpha = 0.50f + 0.50f * pulse)
        ),
        start = Offset(0f, 0f),
        end = Offset(600f * (0.5f + shimmerShift), 420f)
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = (8f + 10f * pulse).dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = glowColor.copy(alpha = 0.35f + 0.35f * pulse),
                spotColor = secondaryGlowColor.copy(alpha = 0.40f + 0.45f * pulse)
            )
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke((1.4f + 0.8f * pulse).dp, animatedBorderBrush)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = 0.14f * pulse),
                            secondaryGlowColor.copy(alpha = 0.06f * pulse),
                            Color.Transparent
                        ),
                        radius = 750f
                    )
                )
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

/**
 * Signature Reference Design 1 glowing magenta-to-dark-plum wavy aurora card
 * with subtle sculpted heart watermark on the bottom-right.
 */
@Composable
fun PremiumHeroBannerCard(
    modifier: Modifier = Modifier,
    borderColor: Color = BorderBright.copy(alpha = 0.72f),
    content: @Composable BoxScope.() -> Unit
) {
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val enterProgress by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "hero_open_anim"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = 0.65f + (0.35f * enterProgress)
                translationY = (1f - enterProgress) * 18f
                scaleX = 0.975f + (0.025f * enterProgress)
                scaleY = 0.975f + (0.025f * enterProgress)
            }
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            .shadow(
                elevation = 14.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = PinkPrimary.copy(alpha = 0.22f),
                spotColor = PinkSecondary.copy(alpha = 0.30f)
            ),
        shape = RoundedCornerShape(22.dp),
        color = BgSurfaceElevated,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@Canvas

                // Deep dynamic accent-to-surface base gradient
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            HeroGrad1,
                            HeroGrad2,
                            HeroGrad3,
                            HeroGrad4
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(w, h)
                    )
                )

                // Soft radial magenta glow top-right
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            PinkPrimary.copy(alpha = 0.42f),
                            PinkSecondary.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.76f, h * 0.28f),
                        radius = w * 0.62f
                    ),
                    center = Offset(w * 0.76f, h * 0.28f),
                    radius = w * 0.62f
                )

                // Silky flowing wave ribbon #1
                val wave1 = Path().apply {
                    moveTo(0f, h * 0.78f)
                    cubicTo(
                        w * 0.28f, h * 0.92f,
                        w * 0.56f, h * 0.16f,
                        w * 1.04f, h * 0.36f
                    )
                    lineTo(w * 1.04f, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(
                    path = wave1,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            PinkSecondary.copy(alpha = 0.16f),
                            PinkPrimary.copy(alpha = 0.36f),
                            PinkSoft.copy(alpha = 0.20f)
                        )
                    )
                )

                // Silky flowing wave ribbon #2
                val wave2 = Path().apply {
                    moveTo(-w * 0.05f, h * 0.95f)
                    cubicTo(
                        w * 0.32f, h * 0.62f,
                        w * 0.64f, h * 0.92f,
                        w * 1.04f, h * 0.54f
                    )
                    lineTo(w * 1.04f, h)
                    lineTo(-w * 0.05f, h)
                    close()
                }
                drawPath(
                    path = wave2,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            PinkPrimary.copy(alpha = 0.22f),
                            HeroGrad1.copy(alpha = 0.56f)
                        )
                    )
                )

                // Subtle glowing wave crest highlight
                val crest = Path().apply {
                    moveTo(0f, h * 0.78f)
                    cubicTo(
                        w * 0.28f, h * 0.92f,
                        w * 0.56f, h * 0.16f,
                        w * 1.04f, h * 0.36f
                    )
                }
                drawPath(
                    path = crest,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            PinkSoft.copy(alpha = 0.55f),
                            PinkPrimary.copy(alpha = 0.35f)
                        )
                    ),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )

                // Sculpted translucent heart accent bottom-right
                val hx = w * 0.855f
                val hy = h * 0.71f
                val hs = minOf(w, h) * 0.18f
                val heartPath = Path().apply {
                    moveTo(hx, hy + hs * 0.65f)
                    cubicTo(
                        hx - hs * 1.25f, hy - hs * 0.05f,
                        hx - hs * 0.75f, hy - hs * 1.05f,
                        hx, hy - hs * 0.32f
                    )
                    cubicTo(
                        hx + hs * 0.75f, hy - hs * 1.05f,
                        hx + hs * 1.25f, hy - hs * 0.05f,
                        hx, hy + hs * 0.65f
                    )
                    close()
                }
                drawPath(
                    path = heartPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            PinkPrimary.copy(alpha = 0.32f),
                            PinkSecondary.copy(alpha = 0.18f)
                        )
                    )
                )
                drawPath(
                    path = heartPath,
                    color = PinkSoft.copy(alpha = 0.45f),
                    style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                content = content
            )
        }
    }
}

@Composable
fun PremiumAvatarCircle(
    size: Dp = 68.dp,
    icon: ImageVector = Icons.Rounded.Person,
    avatarBase64: String = "",
    showOnlineDot: Boolean = true,
    isOnline: Boolean = true,
    showEditBadge: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null
) {
    val avatarBitmap = remember(avatarBase64) { decodeAvatarImageBitmap(avatarBase64) }
    val rootMod = if (onClick != null) {
        Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    } else {
        Modifier.size(size)
    }
    Box(modifier = rootMod) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(
                    elevation = 8.dp,
                    shape = CircleShape,
                    spotColor = PinkPrimary.copy(alpha = 0.45f)
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(PinkPrimary, PinkSecondary)
                    )
                )
                .border(1.5.dp, Color.White.copy(alpha = 0.32f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (avatarBitmap != null) {
                Image(
                    bitmap = avatarBitmap,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.56f)
                )
            }
        }

        if (showEditBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(PinkPrimary)
                    .border(1.5.dp, BgDeep, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = "Change profile photo",
                    tint = Color.White,
                    modifier = Modifier.size(12.dp)
                )
            }
        } else if (showOnlineDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(BgDeep)
                    .padding(2.5.dp)
                    .clip(CircleShape)
                    .background(if (isOnline) GreenActive else RedAlert)
            )
        }
    }
}

@Composable
fun PremiumProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    fillColors: List<Color> = listOf(PinkPrimary, PinkSecondary),
    trackColor: Color = PinkMutedFill
) {
    val clamped = progress.coerceIn(0.02f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "premium_progress"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animatedProgress)
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(fillColors))
        )
    }
}

@Composable
fun PremiumSectionHeader(
    title: String,
    trailingText: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.bodySmall,
                color = RoseMuted
            )
        }
    }
}

@Composable
fun PremiumInfoTile(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    iconTint: Color = TextPrimary,
    iconBgColor: Color = BgSurfaceElevated
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderRose)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(iconBgColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = RoseMuted,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun GradientPinkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    testTag: String? = null
) {
    val brush = if (enabled) {
        Brush.horizontalGradient(listOf(PinkPrimary, PinkSecondary))
    } else {
        Brush.horizontalGradient(listOf(PinkMutedFill, PinkMutedFill))
    }
    val shape = RoundedCornerShape(50)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContentColor = RoseMuted
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .minimumInteractiveComponentSize()
            .then(
                if (enabled) {
                    Modifier.shadow(
                        elevation = 10.dp,
                        shape = shape,
                        ambientColor = PinkPrimary.copy(alpha = 0.35f),
                        spotColor = PinkPrimary.copy(alpha = 0.45f)
                    )
                } else Modifier
            )
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clip(shape)
            .background(brush)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 18.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun OutlinedRoseButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    borderColor: Color = BorderRose,
    contentColor: Color = TextPrimary,
    testTag: String? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = BgSurfaceElevated.copy(alpha = 0.55f),
            contentColor = contentColor,
            disabledContentColor = RoseMuted
        ),
        modifier = modifier
            .height(48.dp)
            .minimumInteractiveComponentSize()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (contentColor == TextPrimary) PinkPrimary else contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

enum class PillTone {
    GREEN,
    AMBER,
    RED,
    ROSE
}

@Composable
fun StatusPill(
    text: String,
    tone: PillTone,
    modifier: Modifier = Modifier,
    showDot: Boolean = true
) {
    val (bg, border, fg) = when (tone) {
        PillTone.GREEN -> Triple(GreenPillBg, GreenPillBorder, GreenActive)
        PillTone.AMBER -> Triple(AmberBg, AmberBorder, AmberGold)
        PillTone.RED -> Triple(RedPillBg, RedPillBorder, RedAlert)
        PillTone.ROSE -> Triple(PinkMutedFill.copy(alpha = 0.65f), BorderBright.copy(alpha = 0.6f), PinkPrimary)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(fg)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CopuleTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    testTag: String? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotEmpty()) {
            { Text(placeholder, color = RoseMuted.copy(alpha = 0.75f)) }
        } else null,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = visualTransformation,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PinkPrimary,
            unfocusedBorderColor = BorderRose,
            focusedContainerColor = BgInput,
            unfocusedContainerColor = BgInput,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedLabelColor = PinkPrimary,
            unfocusedLabelColor = TextSecondary,
            cursorColor = PinkPrimary
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    )
}

@Composable
fun InfoKeyValueRow(
    label: String,
    value: String,
    valueColor: Color = TextPrimary
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = RoseMuted
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DualPhonesArtBanner(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = R.drawable.img_dual_phones_connect),
        contentDescription = "Connected phones illustration",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .fillMaxWidth()
            .height(175.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, BorderRose, RoundedCornerShape(16.dp))
    )
}

@Composable
fun NoPartnerConnectedCard(
    title: String = "No Partner Connected",
    subtitle: String,
    buttonLabel: String = "Add Connection",
    onAddConnection: () -> Unit
) {
    CopuleCard {
        DualPhonesArtBanner()
        Spacer(Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        GradientPinkButton(
            text = buttonLabel,
            onClick = onAddConnection,
            testTag = "empty_add_connection_btn"
        )
    }
}

@Composable
fun InsufficientLovePointsGate(
    reasonDetail: String = "Both connected accounts need active Love Points (30 Love Points/day) to use monitoring and companion features. You can still connect via code.",
    onOpenRewards: () -> Unit
) {
    CopuleCard(borderColor = BorderBright) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(PinkMutedFill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Insufficient Love Points",
                    tint = PinkPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Insufficient Love Points, please add Love Points",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary
                )
                Text(
                    text = reasonDetail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
        GradientPinkButton(
            text = "Open Free Rewards & Love Points",
            onClick = onOpenRewards,
            testTag = "open_rewards_from_gate_btn"
        )
    }
}

@Composable
fun PremiumIconBadge(
    icon: ImageVector,
    contentDescription: String? = null,
    size: Dp = 44.dp,
    iconSize: Dp = 21.dp,
    tint: Color = PinkPrimary,
    containerColor: Color = PinkMutedFill,
    borderColor: Color = BorderBright.copy(alpha = 0.45f)
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .border(1.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun CopuleFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                )
            )
        },
        shape = RoundedCornerShape(50),
        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = BorderRose,
            selectedBorderColor = PinkPrimary
        ),
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            selectedContainerColor = PinkPrimary,
            selectedLabelColor = Color.White,
            containerColor = BgSurface,
            labelColor = TextSecondary
        ),
        modifier = modifier
    )
}


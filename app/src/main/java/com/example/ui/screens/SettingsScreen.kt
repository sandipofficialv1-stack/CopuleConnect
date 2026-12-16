package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ui.components.CopuleCard
import com.example.ui.components.GradientPinkButton
import com.example.ui.components.OutlinedRoseButton
import com.example.ui.components.PillTone
import com.example.ui.components.PremiumHeroBannerCard
import com.example.ui.components.PremiumIconBadge
import com.example.ui.components.PremiumSectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AppAppearanceState
import com.example.ui.theme.BgDeep
import com.example.ui.theme.BgInput
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BgSurfaceElevated
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderRose
import com.example.ui.theme.DEFAULT_ACCENT_COLOR_ARGB
import com.example.ui.theme.DividerWine
import com.example.ui.theme.LauncherAppPreset
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.PinkSoft
import com.example.ui.theme.RoseLabel
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onFeedback: (String) -> Unit,
    isUpdateAvailable: Boolean = false,
    onCheckForUpdates: () -> Unit = {}
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        AppAppearanceState.ensureInitialized(context)
    }

    val appliedPreset = AppAppearanceState.selectedLauncherPreset
    var pendingPresetId by rememberSaveable(appliedPreset.id) { mutableStateOf(appliedPreset.id) }
    val pendingPreset = remember(pendingPresetId) { LauncherAppPreset.fromId(pendingPresetId) }

    // Hidden by default until the user clicks "App Preference"
    var appPreferenceExpanded by rememberSaveable { mutableStateOf(false) }

    val savedAccent = AppAppearanceState.accentColor
    val savedHsv = remember(savedAccent) { AppAppearanceState.argbToHsv(savedAccent.toArgb()) }
    var draftHue by remember(savedAccent) { mutableFloatStateOf(savedHsv.first) }
    var draftSat by remember(savedAccent) { mutableFloatStateOf(savedHsv.second.coerceAtLeast(0.15f)) }
    var draftVal by remember(savedAccent) { mutableFloatStateOf(savedHsv.third.coerceAtLeast(0.35f)) }
    val draftColor = remember(draftHue, draftSat, draftVal) {
        AppAppearanceState.hsvToColor(draftHue, draftSat, draftVal)
    }

    val particleEnabled = AppAppearanceState.particleAnimationEnabled

    val quickSwatches = remember {
        listOf(
            Color(DEFAULT_ACCENT_COLOR_ARGB), // Default Pink-Maroon
            Color(0xFFE11D48), // Crimson Rose
            Color(0xFF9333EA), // Royal Violet
            Color(0xFF6366F1), // Electric Indigo
            Color(0xFF0EA5E9), // Sky Cyan
            Color(0xFF10B981), // Emerald Mint
            Color(0xFFF59E0B), // Warm Amber
            Color(0xFFF97316), // Sunset Coral
            Color(0xFFEC4899), // Hot Magenta
            Color(0xFF14B8A6)  // Deep Teal
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Overview Hero Banner
        PremiumHeroBannerCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PremiumIconBadge(
                    icon = Icons.Rounded.Tune,
                    contentDescription = "App Settings",
                    size = 50.dp,
                    iconSize = 24.dp,
                    tint = Color.White,
                    containerColor = PinkPrimary,
                    borderColor = PinkSoft.copy(alpha = 0.65f)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Personalize Your App",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Customize launcher icon & name, theme colors across every screen, and interactive particle effects.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // 1. App Preference (Collapsed/Hidden until clicked)
        PremiumSectionHeader(
            title = "App Preference",
            trailingText = appliedPreset.displayLabel
        )
        CopuleCard(borderColor = if (appPreferenceExpanded) BorderBright else BorderRose) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { appPreferenceExpanded = !appPreferenceExpanded }
                    .padding(vertical = 4.dp)
                    .testTag("settings_app_preference_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BgInput,
                    border = BorderStroke(1.dp, BorderBright.copy(alpha = 0.55f)),
                    modifier = Modifier.size(46.dp)
                ) {
                    Image(
                        painter = painterResource(id = appliedPreset.previewResId),
                        contentDescription = appliedPreset.displayLabel,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(5.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "App Preference",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = if (appPreferenceExpanded) {
                            "Choose a launcher icon & name for your device"
                        } else {
                            "Tap to show launcher icon & name options (${appliedPreset.displayLabel})"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseLabel,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (appPreferenceExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (appPreferenceExpanded) "Hide App Preference" else "Show App Preference",
                    tint = PinkPrimary
                )
            }

            AnimatedVisibility(
                visible = appPreferenceExpanded,
                enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(200, easing = FastOutSlowInEasing)) + fadeOut(tween(180))
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = BgInput,
                        border = BorderStroke(1.dp, DividerWine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Only your device home screen icon and app name will change. Everything inside the app remains CopuleConnect.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    LauncherAppPreset.entries.forEach { preset ->
                        val isSelected = pendingPreset == preset
                        val isActiveOnDevice = appliedPreset == preset
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) PinkMutedFill.copy(alpha = 0.72f) else BgInput,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) PinkPrimary else BorderRose
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { pendingPresetId = preset.id }
                                .testTag("app_preset_${preset.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = BgSurfaceElevated,
                                    border = BorderStroke(1.dp, BorderRose),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Image(
                                        painter = painterResource(id = preset.previewResId),
                                        contentDescription = preset.displayLabel,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = preset.displayLabel,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = TextPrimary
                                        )
                                        if (isActiveOnDevice) {
                                            StatusPill(text = "Active", tone = PillTone.GREEN)
                                        }
                                    }
                                    Text(
                                        text = preset.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = RoseMuted
                                    )
                                }
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { pendingPresetId = preset.id },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = PinkPrimary,
                                        unselectedColor = RoseMuted
                                    )
                                )
                            }
                        }
                    }

                    GradientPinkButton(
                        text = if (pendingPreset == appliedPreset) {
                            "Saved (${pendingPreset.displayLabel})"
                        } else {
                            "Save as ${pendingPreset.displayLabel}"
                        },
                        icon = Icons.Rounded.Save,
                        onClick = {
                            val ok = AppAppearanceState.saveAndApplyLauncherPreset(context, pendingPreset)
                            if (ok) {
                                onFeedback("Launcher icon & name saved as \"${pendingPreset.displayLabel}\". Home screen may take a moment to refresh.")
                            } else {
                                onFeedback("Preference saved (${pendingPreset.displayLabel}).")
                            }
                        },
                        testTag = "save_app_preference_btn"
                    )
                }
            }
        }

        // 2. Color Picker
        PremiumSectionHeader(
            title = "Color Picker",
            trailingText = AppAppearanceState.formatHex(draftColor)
        )
        CopuleCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PremiumIconBadge(
                    icon = Icons.Rounded.Palette,
                    contentDescription = "Color Picker",
                    size = 42.dp,
                    iconSize = 20.dp,
                    tint = PinkPrimary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Theme Accent Color",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Pick any color to replace the pink-maroon theme across every panel, button, card glow, and particle effect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            // Live Color Preview Strip
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = BgInput,
                border = BorderStroke(1.dp, draftColor.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(draftColor)
                                .border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                        )
                        Column {
                            Text(
                                text = "Selected Color",
                                style = MaterialTheme.typography.labelSmall,
                                color = RoseMuted
                            )
                            Text(
                                text = AppAppearanceState.formatHex(draftColor),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                        }
                    }
                    StatusPill(
                        text = if (draftColor.toArgb() == savedAccent.toArgb()) "Applied" else "Preview",
                        tone = if (draftColor.toArgb() == savedAccent.toArgb()) PillTone.GREEN else PillTone.AMBER
                    )
                }
            }

            // 2D Saturation x Value Picker Canvas
            SaturationBrightnessSquare(
                hue = draftHue,
                saturation = draftSat,
                value = draftVal,
                onChange = { s, v ->
                    draftSat = s
                    draftVal = v
                }
            )

            // Full 360-degree Rainbow Hue Bar
            HueSpectrumSlider(
                hue = draftHue,
                onHueChange = { draftHue = it }
            )

            // Quick Color Swatches
            Text(
                text = "Quick Colors",
                style = MaterialTheme.typography.labelMedium,
                color = RoseLabel
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                quickSwatches.forEach { swatch ->
                    val isSwatchSelected = swatch.toArgb() == draftColor.toArgb()
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(
                                width = if (isSwatchSelected) 2.5.dp else 1.dp,
                                color = if (isSwatchSelected) Color.White else BorderRose,
                                shape = CircleShape
                            )
                            .clickable {
                                val (h, s, v) = AppAppearanceState.argbToHsv(swatch.toArgb())
                                draftHue = h
                                draftSat = s
                                draftVal = v
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSwatchSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected swatch",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedRoseButton(
                    text = "Reset Default",
                    icon = Icons.Rounded.RestartAlt,
                    onClick = {
                        AppAppearanceState.resetAccentColor(context)
                        val defHsv = AppAppearanceState.argbToHsv(DEFAULT_ACCENT_COLOR_ARGB)
                        draftHue = defHsv.first
                        draftSat = defHsv.second
                        draftVal = defHsv.third
                        onFeedback("Restored default Pink & Maroon theme color.")
                    },
                    modifier = Modifier.weight(1f),
                    testTag = "reset_theme_color_btn"
                )
                GradientPinkButton(
                    text = "Save Color",
                    icon = Icons.Rounded.ColorLens,
                    onClick = {
                        AppAppearanceState.saveAccentColor(context, draftColor)
                        onFeedback("Theme color saved (${AppAppearanceState.formatHex(draftColor)}).")
                    },
                    modifier = Modifier.weight(1.25f),
                    testTag = "save_theme_color_btn"
                )
            }
        }

        // 3. Particle & Touch Animation Toggle
        PremiumSectionHeader(
            title = "Visual Effects",
            trailingText = if (particleEnabled) "ON" else "OFF"
        )
        CopuleCard(borderColor = if (particleEnabled) PinkPrimary.copy(alpha = 0.7f) else BorderRose) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PremiumIconBadge(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = "Particle Animation",
                    size = 44.dp,
                    iconSize = 22.dp,
                    tint = if (particleEnabled) Color.White else PinkPrimary,
                    containerColor = if (particleEnabled) PinkPrimary else PinkMutedFill
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "Particle & Touch Animation",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Drops glowing particles matching your active theme color and plays ripple bursts wherever you tap or swipe across every panel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = particleEnabled,
                    onCheckedChange = { checked ->
                        AppAppearanceState.setParticleAnimationEnabled(context, checked)
                        onFeedback(
                            if (checked) {
                                "Particle & touch animations enabled across all panels."
                            } else {
                                "Particle & touch animations turned off."
                            }
                        )
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = PinkPrimary,
                        uncheckedThumbColor = RoseMuted,
                        uncheckedTrackColor = BgInput,
                        uncheckedBorderColor = BorderRose
                    ),
                    modifier = Modifier.testTag("particle_animation_switch")
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = BgInput,
                border = BorderStroke(1.dp, DividerWine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = PinkPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (particleEnabled) {
                            "Active: Falling ${AppAppearanceState.formatHex(savedAccent)} particles + interactive touch bursts are running."
                        } else {
                            "Default is OFF. Turn ON to enable theme-colored falling particles and touch animations."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        if (!isUpdateAvailable) {
            PremiumSectionHeader(
                title = "App Updates",
                trailingText = "v${BuildConfig.VERSION_NAME}"
            )
            GradientPinkButton(
                text = "Check for Updates",
                icon = Icons.Rounded.SystemUpdate,
                onClick = onCheckForUpdates,
                modifier = Modifier.fillMaxWidth(),
                testTag = "settings_check_updates_btn"
            )
        }

        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SaturationBrightnessSquare(
    hue: Float,
    saturation: Float,
    value: Float,
    onChange: (Float, Float) -> Unit
) {
    val pureHueColor = remember(hue) { AppAppearanceState.hsvToColor(hue, 1f, 1f) }
    val selectedColor = remember(hue, saturation, value) {
        AppAppearanceState.hsvToColor(hue, saturation, value)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, BorderRose, RoundedCornerShape(14.dp))
            .pointerInput(hue) {
                detectTapGestures { offset ->
                    val s = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val v = (1f - (offset.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                    onChange(s, v)
                }
            }
            .pointerInput(hue) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val s = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val v = (1f - (change.position.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                    onChange(s, v)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.White, pureHueColor)
                )
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black)
                )
            )
            val cx = (saturation.coerceIn(0f, 1f)) * size.width
            val cy = (1f - value.coerceIn(0f, 1f)) * size.height
            drawCircle(
                color = BgDeep.copy(alpha = 0.65f),
                radius = 12.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(
                color = selectedColor,
                radius = 9.dp.toPx(),
                center = Offset(cx, cy)
            )
            drawCircle(
                color = Color.White,
                radius = 10.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

@Composable
private fun HueSpectrumSlider(
    hue: Float,
    onHueChange: (Float) -> Unit
) {
    val rainbowColors = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .clip(RoundedCornerShape(50))
            .border(1.dp, BorderRose, RoundedCornerShape(50))
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val newHue = ((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) * 360f
                    onHueChange(newHue)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val newHue = ((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) * 360f
                    onHueChange(newHue)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRoundRect(
                brush = Brush.horizontalGradient(rainbowColors),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
            )
            val thumbX = ((hue.coerceIn(0f, 360f) / 360f) * size.width)
                .coerceIn(size.height / 2f, size.width - size.height / 2f)
            val thumbColor = AppAppearanceState.hsvToColor(hue, 1f, 1f)
            drawCircle(
                color = thumbColor,
                radius = size.height * 0.42f,
                center = Offset(thumbX, size.height / 2f)
            )
            drawCircle(
                color = Color.White,
                radius = size.height * 0.44f,
                center = Offset(thumbX, size.height / 2f),
                style = Stroke(width = 2.5.dp.toPx())
            )
        }
    }
}

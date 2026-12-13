package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Reference Design 1 – Dynamic Accent-Aware Dark Palette
val BgDeep = Color(0xFF080608)            // Main Background
val BgSurface = Color(0xFF171217)         // Card Background
val BgSurfaceElevated: Color get() = AppAppearanceState.palette.surfaceElevated
val BgInput = Color(0xFF110D11)           // Input Field Background
val BgBottomBar = Color(0xFF0A070A)       // Bottom Navigation Background

val BorderRose: Color get() = AppAppearanceState.palette.borderRose
val BorderBright: Color get() = AppAppearanceState.palette.borderBright
val DividerWine: Color get() = AppAppearanceState.palette.dividerWine

val PinkPrimary: Color get() = AppAppearanceState.palette.primary
val PinkSecondary: Color get() = AppAppearanceState.palette.secondary
val PinkSoft: Color get() = AppAppearanceState.palette.soft
val PinkMutedFill: Color get() = AppAppearanceState.palette.mutedFill

val HeroGrad1: Color get() = AppAppearanceState.palette.heroGrad1
val HeroGrad2: Color get() = AppAppearanceState.palette.heroGrad2
val HeroGrad3: Color get() = AppAppearanceState.palette.heroGrad3
val HeroGrad4: Color get() = AppAppearanceState.palette.heroGrad4

val TextPrimary = Color(0xFFFFFFFF)       // Primary Text
val TextSecondary = Color(0xFFB9ADB5)     // Secondary Text
val RoseLabel = Color(0xFFB9ADB5)         // Label / Secondary Text
val RoseMuted = Color(0xFF8D7C86)         // Muted Text

val GreenActive = Color(0xFF20D98B)       // Success Green
val GreenPillBg = Color(0xFF0D2E1E)
val GreenPillBorder = Color(0xFF1E704A)

val AmberGold = Color(0xFFF5B942)         // Warning Gold
val AmberBg = Color(0xFF2B200B)
val AmberBorder = Color(0xFF7C5A18)

val RedAlert = Color(0xFFFF4D6D)
val RedPillBg = Color(0xFF2E0D18)
val RedPillBorder = Color(0xFF7D1F3C)

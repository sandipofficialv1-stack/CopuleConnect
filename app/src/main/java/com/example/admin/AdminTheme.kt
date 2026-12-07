package com.example.admin

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Neutral Deep Charcoal / Obsidian Surfaces
val AdminBgBlack = Color(0xFF090B0E)
val AdminSurfaceNavy = Color(0xFF111419)
val AdminSurfaceElevated = Color(0xFF181D24)
val AdminBorderNeon = Color(0xFF262D38)
val AdminDivider = Color(0xFF1F2530)

// Strict Red-Green Accent System
val AdminGreenNeon = Color(0xFF22C55E)
val AdminGreenDark = Color(0xFF15803D)
val AdminRedNeon = Color(0xFFEF4444)
val AdminRedDark = Color(0xFFB91C1C)

// Semantic Operational Accents
val AdminAmberNeon = Color(0xFFF59E0B)
val AdminCyanNeon = Color(0xFF38BDF8)

// Compatibility aliases mapped strictly to Red / Green / Crisp Neutral tokens
val AdminPurpleNeon = AdminGreenNeon
val AdminPinkNeon = AdminRedNeon

// High-Contrast Text Hierarchy
val AdminTextPrimary = Color(0xFFF8FAFC)
val AdminTextMuted = Color(0xFF94A3B8)

private val SuperAdminDarkScheme = darkColorScheme(
    primary = AdminGreenNeon,
    onPrimary = Color(0xFF03140A),
    secondary = AdminRedNeon,
    onSecondary = Color.White,
    tertiary = AdminCyanNeon,
    background = AdminBgBlack,
    onBackground = AdminTextPrimary,
    surface = AdminSurfaceNavy,
    onSurface = AdminTextPrimary,
    surfaceVariant = AdminSurfaceElevated,
    onSurfaceVariant = AdminTextMuted,
    error = AdminRedNeon,
    onError = Color.White,
    outline = AdminBorderNeon
)

@Composable
fun SuperAdminTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SuperAdminDarkScheme,
        content = content
    )
}

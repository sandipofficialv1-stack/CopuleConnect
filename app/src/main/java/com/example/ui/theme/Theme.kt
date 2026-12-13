package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val CopuleShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun CopuleConnectTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    AppAppearanceState.ensureInitialized(context)

    val colorScheme = darkColorScheme(
        primary = PinkPrimary,
        onPrimary = BgDeep,
        primaryContainer = PinkMutedFill,
        onPrimaryContainer = TextPrimary,
        secondary = PinkSecondary,
        onSecondary = TextPrimary,
        secondaryContainer = BgSurfaceElevated,
        onSecondaryContainer = TextPrimary,
        tertiary = PinkSoft,
        onTertiary = BgDeep,
        background = BgDeep,
        onBackground = TextPrimary,
        surface = BgSurface,
        onSurface = TextPrimary,
        surfaceVariant = BgSurfaceElevated,
        onSurfaceVariant = RoseMuted,
        outline = BorderRose,
        outlineVariant = DividerWine,
        error = RedAlert,
        onError = BgDeep,
        errorContainer = RedPillBg,
        onErrorContainer = RedAlert
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = BgDeep.toArgb()
                window.navigationBarColor = BgBottomBar.toArgb()
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = CopuleTypography,
        shapes = CopuleShapes,
        content = content
    )
}

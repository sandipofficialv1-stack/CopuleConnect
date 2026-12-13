package com.example.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.R
import kotlin.math.abs
import kotlin.math.roundToInt

const val DEFAULT_ACCENT_COLOR_ARGB: Int = 0xFFFF2878.toInt()

enum class LauncherAppPreset(
    val id: String,
    val displayLabel: String,
    val subtitle: String,
    val aliasClassName: String,
    @DrawableRes val previewResId: Int
) {
    MAIN(
        id = "main",
        displayLabel = "CopuleConnect",
        subtitle = "Main App Name & Logo",
        aliasClassName = "com.example.LauncherMain",
        previewResId = R.drawable.ic_coupleconnect_official_logo
    ),
    TOOLS(
        id = "tools",
        displayLabel = "Tools",
        subtitle = "Tools App Name & Logo",
        aliasClassName = "com.example.LauncherTools",
        previewResId = R.drawable.ic_launcher_tools_fg
    ),
    MAP(
        id = "map",
        displayLabel = "Map",
        subtitle = "Map App Name & Logo",
        aliasClassName = "com.example.LauncherMap",
        previewResId = R.drawable.ic_launcher_map_fg
    ),
    CALCULATOR(
        id = "calculator",
        displayLabel = "Calculator",
        subtitle = "Calculator App Name & Logo",
        aliasClassName = "com.example.LauncherCalculator",
        previewResId = R.drawable.ic_launcher_calculator_fg
    ),
    FILES(
        id = "files",
        displayLabel = "Files",
        subtitle = "File App Name & Logo",
        aliasClassName = "com.example.LauncherFiles",
        previewResId = R.drawable.ic_launcher_files_fg
    ),
    SETTINGS(
        id = "settings",
        displayLabel = "Settings",
        subtitle = "Settings App Name & Logo",
        aliasClassName = "com.example.LauncherSettings",
        previewResId = R.drawable.ic_launcher_settings_fg
    );

    companion object {
        fun fromId(id: String?): LauncherAppPreset =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: MAIN
    }
}

@Immutable
data class DynamicAccentPalette(
    val primary: Color,
    val secondary: Color,
    val soft: Color,
    val mutedFill: Color,
    val borderRose: Color,
    val borderBright: Color,
    val dividerWine: Color,
    val surfaceElevated: Color,
    val heroGrad1: Color,
    val heroGrad2: Color,
    val heroGrad3: Color,
    val heroGrad4: Color
)

object AppAppearanceState {
    var accentColor by mutableStateOf(Color(DEFAULT_ACCENT_COLOR_ARGB))
        internal set

    var palette by mutableStateOf(buildAccentPalette(DEFAULT_ACCENT_COLOR_ARGB))
        internal set

    var particleAnimationEnabled by mutableStateOf(false)
        internal set

    var selectedLauncherPreset by mutableStateOf(LauncherAppPreset.MAIN)
        internal set

    @Volatile
    private var initialized: Boolean = false

    private const val PREFS_NAME = "copule_appearance_prefs"
    private const val KEY_ACCENT_ARGB = "accent_color_argb"
    private const val KEY_PARTICLES_ENABLED = "particles_enabled"
    private const val KEY_LAUNCHER_PRESET = "launcher_preset_id"

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedArgb = prefs.getInt(KEY_ACCENT_ARGB, DEFAULT_ACCENT_COLOR_ARGB)
            val savedParticles = prefs.getBoolean(KEY_PARTICLES_ENABLED, false)
            val savedPresetId = prefs.getString(KEY_LAUNCHER_PRESET, LauncherAppPreset.MAIN.id)

            accentColor = Color(savedArgb)
            palette = buildAccentPalette(savedArgb)
            particleAnimationEnabled = savedParticles
            selectedLauncherPreset = detectActivePreset(appCtx) ?: LauncherAppPreset.fromId(savedPresetId)
            initialized = true
        }
    }

    fun saveAccentColor(context: Context, color: Color) {
        val argb = color.copy(alpha = 1f).toArgb()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ACCENT_ARGB, argb)
            .apply()
        accentColor = Color(argb)
        palette = buildAccentPalette(argb)
    }

    fun resetAccentColor(context: Context) {
        saveAccentColor(context, Color(DEFAULT_ACCENT_COLOR_ARGB))
    }

    fun setParticleAnimationEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PARTICLES_ENABLED, enabled)
            .apply()
        particleAnimationEnabled = enabled
    }

    fun saveAndApplyLauncherPreset(context: Context, preset: LauncherAppPreset): Boolean {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAUNCHER_PRESET, preset.id)
            .apply()
        selectedLauncherPreset = preset
        return try {
            val pm = appCtx.packageManager
            val pkg = appCtx.packageName
            // Enable the target launcher alias first so the device never lacks an active launcher entry
            pm.setComponentEnabledSetting(
                ComponentName(pkg, preset.aliasClassName),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            LauncherAppPreset.entries
                .filter { it != preset }
                .forEach { other ->
                    pm.setComponentEnabledSetting(
                        ComponentName(pkg, other.aliasClassName),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun detectActivePreset(context: Context): LauncherAppPreset? {
        return try {
            val pm = context.packageManager
            val pkg = context.packageName
            LauncherAppPreset.entries.firstOrNull { preset ->
                pm.getComponentEnabledSetting(ComponentName(pkg, preset.aliasClassName)) ==
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun buildAccentPalette(argb: Int): DynamicAccentPalette {
        if (argb == DEFAULT_ACCENT_COLOR_ARGB) {
            return DynamicAccentPalette(
                primary = Color(0xFFFF2878),
                secondary = Color(0xFFF50065),
                soft = Color(0xFFFF6BA3),
                mutedFill = Color(0xFF35101F),
                borderRose = Color(0xFF38202D),
                borderBright = Color(0xFF6B2444),
                dividerWine = Color(0xFF2A1822),
                surfaceElevated = Color(0xFF21151E),
                heroGrad1 = Color(0xFF280D1B),
                heroGrad2 = Color(0xFF421028),
                heroGrad3 = Color(0xFF6D123D),
                heroGrad4 = Color(0xFF230C18)
            )
        }
        val (h, s, v) = argbToHsv(argb)
        val primary = hsvToColor(h, s, v.coerceAtLeast(0.32f))
        val secondary = hsvToColor((h + 10f) % 360f, (s * 1.04f).coerceIn(0f, 1f), (v * 0.86f).coerceIn(0.28f, 1f))
        val soft = hsvToColor(h, (s * 0.62f).coerceIn(0f, 1f), maxOf(v, 0.94f))
        val tintedSat = s.coerceIn(0.08f, 0.80f)
        return DynamicAccentPalette(
            primary = primary,
            secondary = secondary,
            soft = soft,
            mutedFill = hsvToColor(h, tintedSat, 0.21f),
            borderRose = hsvToColor(h, (s * 0.60f).coerceIn(0.05f, 0.62f), 0.23f),
            borderBright = hsvToColor(h, (s * 0.78f).coerceIn(0.08f, 0.78f), 0.43f),
            dividerWine = hsvToColor(h, (s * 0.55f).coerceIn(0.05f, 0.56f), 0.17f),
            surfaceElevated = hsvToColor(h, (s * 0.42f).coerceIn(0.04f, 0.40f), 0.13f),
            heroGrad1 = hsvToColor(h, (s * 0.75f).coerceIn(0.08f, 0.75f), 0.16f),
            heroGrad2 = hsvToColor(h, (s * 0.82f).coerceIn(0.10f, 0.82f), 0.26f),
            heroGrad3 = hsvToColor(h, (s * 0.88f).coerceIn(0.12f, 0.88f), 0.43f),
            heroGrad4 = hsvToColor(h, (s * 0.72f).coerceIn(0.08f, 0.72f), 0.14f)
        )
    }

    fun argbToHsv(argb: Int): Triple<Float, Float, Float> {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val h = when {
            delta <= 1e-6f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        val s = if (max <= 1e-6f) 0f else delta / max
        val v = max
        return Triple(h, s, v)
    }

    fun hsvToColor(hue: Float, sat: Float, value: Float): Color {
        val h = ((hue % 360f) + 360f) % 360f
        val s = sat.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = v - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return Color(red = r, green = g, blue = b)
    }

    fun formatHex(color: Color): String {
        val argb = color.toArgb()
        return String.format("#%06X", argb and 0xFFFFFF)
    }
}

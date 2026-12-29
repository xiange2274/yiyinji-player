package com.yiyinji.player.ui.screens

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/** 精选预设主题色（色名 -> Hex），设置页个性化与摘要显示共用 */
val PRESET_THEME_COLORS: List<Pair<String, String>> = listOf(
    "雾蓝" to "#3F6B96",
    "海盐蓝" to "#2B5FAB",
    "靛青紫" to "#5A4FCF",
    "樱花粉" to "#C94F7E",
    "蜜桃珊瑚" to "#D95F46",
    "落日橙" to "#C97822",
    "薄荷青" to "#148F82",
    "森林绿" to "#2B8748",
    "琥珀金" to "#9E7B14",
    "暗夜紫" to "#7A42B8",
    "胭脂红" to "#B23552",
    "摩卡棕" to "#7A5645",
)

fun parseHexColorSafe(hex: String, fallback: Color = Color(0xFF2B5FAB)): Color {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6 && clean.length != 8) return fallback
    val v = clean.toLongOrNull(16) ?: return fallback
    return if (clean.length == 6) Color(0xFF000000L or v) else Color(v)
}

fun colorToHexString(color: Color): String {
    val argb = (color.value shr 32).toInt() and 0xFFFFFFFFL.toInt()
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return String.format("#%02X%02X%02X", r, g, b)
}

fun presetColorNameForHex(hex: String): String {
    val up = hex.trim().uppercase()
    return PRESET_THEME_COLORS.firstOrNull { it.second == up }?.first ?: "自定义色"
}

private fun hueToRgbComponent(p: Float, q: Float, tIn: Float): Float {
    var t = tIn
    if (t < 0f) t += 1f
    if (t > 1f) t -= 1f
    return when {
        t < 1f / 6f -> p + (q - p) * 6f * t
        t < 0.5f -> q
        t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
        else -> p
    }
}

/** HSL (h: 0..360 度, s: 0..1, l: 0..1) 转 Compose Color */
fun hslToColor(h: Float, s: Float, l: Float, alpha: Float = 1f): Color {
    val hh = ((h % 360f) + 360f) % 360f
    val ss = s.coerceIn(0f, 1f)
    val ll = l.coerceIn(0f, 1f)
    if (ss == 0f) return Color(ll, ll, ll, alpha)
    val q = if (ll < 0.5f) ll * (1f + ss) else ll + ss - ll * ss
    val p = 2f * ll - q
    val r = hueToRgbComponent(p, q, hh / 360f + 1f / 3f)
    val g = hueToRgbComponent(p, q, hh / 360f)
    val b = hueToRgbComponent(p, q, hh / 360f - 1f / 3f)
    return Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), alpha.coerceIn(0f, 1f))
}

/** 从 Hex 提取 HSL 三元组（h 度、s 0..1、l 0..1） */
fun hexToHsl(hex: String): Triple<Float, Float, Float> {
    val c = parseHexColorSafe(hex)
    val r = (c.red * 255f).roundToInt() / 255f
    val g = (c.green * 255f).roundToInt() / 255f
    val b = (c.blue * 255f).roundToInt() / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (max == min) return Triple(220f, 0.05f, l)
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    val h = when (max) {
        r -> (g - b) / d + (if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    return Triple(h, s, l)
}

private fun seedLightColorScheme(hex: String): ColorScheme {
    val (h0, s0, _) = hexToHsl(hex)
    val h = if (s0 < 0.08f) 214f else h0
    val s = s0.coerceIn(0.22f, 0.60f)
    // 采用 RikkaHub Minimal 极简中性灰阶：纯白画布 + 柔灰 surfaceContainer 卡 + 极淡 outlineVariant 细边，
    // 强调色只用在 primary 与 primaryContainer 上，不做满屏异色染色，干净克制。
    return lightColorScheme(
        primary = hslToColor(h, s, 0.38f),
        onPrimary = Color.White,
        primaryContainer = hslToColor(h, s.coerceIn(0.25f, 0.45f), 0.93f),
        onPrimaryContainer = hslToColor(h, s.coerceIn(0.3f, 0.6f), 0.24f),
        secondary = Color(0xFF565A61),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFEFF0F2),
        onSecondaryContainer = Color(0xFF3B3E44),
        tertiary = hslToColor((h + 36f) % 360f, 0.32f, 0.38f),
        onTertiary = Color.White,
        tertiaryContainer = hslToColor((h + 36f) % 360f, 0.35f, 0.92f),
        onTertiaryContainer = hslToColor((h + 36f) % 360f, 0.4f, 0.24f),
        background = Color(0xFFFFFFFF),
        onBackground = Color(0xFF16181D),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF16181D),
        surfaceVariant = Color(0xFFF1F2F4),
        onSurfaceVariant = Color(0xFF6A6E75),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFAFAFB),
        surfaceContainer = Color(0xFFF6F7F8),
        surfaceContainerHigh = Color(0xFFF1F2F4),
        surfaceContainerHighest = Color(0xFFEAEBEE),
        outline = Color(0xFFC7CACF),
        outlineVariant = Color(0xFFE8E9EC),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceDim = Color(0xFFECEDEF),
        error = Color(0xFFD93A32),
        onError = Color.White,
        errorContainer = Color(0xFFFDE7E5),
        onErrorContainer = Color(0xFFA31710),
    )
}

private fun seedDarkColorScheme(hex: String): ColorScheme {
    val (h0, s0, _) = hexToHsl(hex)
    val h = if (s0 < 0.08f) 214f else h0
    val s = s0.coerceIn(0.25f, 0.65f)
    return darkColorScheme(
        primary = hslToColor(h, s.coerceIn(0.35f, 0.65f), 0.74f),
        onPrimary = hslToColor(h, s.coerceIn(0.3f, 0.6f), 0.12f),
        primaryContainer = hslToColor(h, s.coerceIn(0.25f, 0.55f), 0.24f),
        onPrimaryContainer = hslToColor(h, 0.45f, 0.90f),
        secondary = Color(0xFFC3C6CC),
        onSecondary = Color(0xFF2B2E33),
        secondaryContainer = Color(0xFF3A3D43),
        onSecondaryContainer = Color(0xFFE2E4E8),
        tertiary = hslToColor((h + 36f) % 360f, 0.4f, 0.72f),
        onTertiary = hslToColor((h + 36f) % 360f, 0.3f, 0.14f),
        tertiaryContainer = hslToColor((h + 36f) % 360f, 0.3f, 0.24f),
        onTertiaryContainer = hslToColor((h + 36f) % 360f, 0.4f, 0.90f),
        background = Color(0xFF0F1012),
        onBackground = Color(0xFFE6E7EA),
        surface = Color(0xFF0F1012),
        onSurface = Color(0xFFE6E7EA),
        surfaceVariant = Color(0xFF2B2D31),
        onSurfaceVariant = Color(0xFFA0A4AB),
        surfaceContainerLowest = Color(0xFF0A0B0C),
        surfaceContainerLow = Color(0xFF151619),
        surfaceContainer = Color(0xFF1A1B1E),
        surfaceContainerHigh = Color(0xFF222327),
        surfaceContainerHighest = Color(0xFF2A2C30),
        surfaceBright = Color(0xFF35373C),
        surfaceDim = Color(0xFF0F1012),
        outline = Color(0xFF4C4F55),
        outlineVariant = Color(0xFF2E3035),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
    )
}

@Composable
fun AppTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = true,
    seedColorHex: String = "#3F6B96",
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme = remember(darkTheme, dynamicColor, seedColorHex, context) {
        when {
            dynamicColor && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> seedDarkColorScheme(seedColorHex)
            else -> seedLightColorScheme(seedColorHex)
        }
    }
    val view = androidx.compose.ui.platform.LocalView.current
    val ctx = LocalContext.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.DisposableEffect(view, darkTheme) {
            val window = (view.context as? android.app.Activity)?.window
                ?: ctx.findActivityWindow()
            if (window != null) {
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            onDispose {}
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

internal fun formatSec(ms: Long): String {
    val total = (ms.coerceAtLeast(0L)) / 1000L
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}


private tailrec fun android.content.Context.findActivityWindow(): android.view.Window? {
    return when (this) {
        is android.app.Activity -> window
        is android.content.ContextWrapper -> baseContext.findActivityWindow()
        else -> null
    }
}

package com.scalelauncher.app

import android.content.SharedPreferences
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Settings that Compose can watch. Every read also reads [version], so whatever
 * showed a value is drawn again after any setting changes.
 */
class PrefStore(val prefs: SharedPreferences) {
    var version by mutableIntStateOf(0)
        private set

    // SharedPreferences only holds listeners weakly, so keep a strong reference here.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> version++ }

    init { prefs.registerOnSharedPreferenceChangeListener(listener) }

    fun dispose() = prefs.unregisterOnSharedPreferenceChangeListener(listener)

    fun int(key: String, fallback: Int): Int { version; return prefs.getInt(key, fallback) }
    fun long(key: String, fallback: Long): Long { version; return prefs.getLong(key, fallback) }
    fun bool(key: String, fallback: Boolean = false): Boolean { version; return prefs.getBoolean(key, fallback) }
    fun string(key: String): String? { version; return prefs.getString(key, null) }
    fun set(key: String): Set<String> { version; return prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet() }

    fun edit(block: (SharedPreferences.Editor) -> Unit) {
        val editor = prefs.edit()
        block(editor)
        editor.apply()
    }

    val motion: Int get() { version; return Motion.level(prefs) }
    val blur: Int get() = int("blur", 1).coerceIn(0, 2)
}

val LocalMotion = compositionLocalOf { 0 }
val LocalBlur = compositionLocalOf { 1 }
val LocalTileShape = compositionLocalOf<Shape> { RoundedCornerShape(16.dp) }

private class SlantShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val lean = with(density) { minOf(12.dp.toPx(), size.height / 4) }
        return Outline.Generic(Path().apply {
            moveTo(lean, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - lean, size.height)
            lineTo(0f, size.height)
            close()
        })
    }
}

/** The "tile and button shape" setting. */
fun tileShape(choice: Int, style: Style): Shape = when (choice) {
    1 -> RoundedCornerShape(16.dp)
    2 -> RoundedCornerShape(0.dp)
    3 -> SlantShape()
    4 -> CutCornerShape(topStart = 16.dp, bottomEnd = 16.dp)
    5 -> RoundedCornerShape(30.dp)
    else -> RoundedCornerShape(
        topStart = style.corners[0].dp, topEnd = style.corners[1].dp,
        bottomEnd = style.corners[2].dp, bottomStart = style.corners[3].dp
    )
}

fun onColor(background: Int): Color {
    val light = (android.graphics.Color.red(background) * 299 + android.graphics.Color.green(background) * 587 +
        android.graphics.Color.blue(background) * 114) / 1000
    return if (light > 140) Color.Black else Color.White
}

private fun schemeOf(dark: Boolean, bg: Int, card: Int, ink: Int, muted: Int, accent: Int, second: Int): ColorScheme {
    val soft = Color(Look.mix(card, accent, 0.22f))
    val raised = Color(Look.mix(card, ink, 0.05f))
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = Color(accent), onPrimary = onColor(accent),
        primaryContainer = soft, onPrimaryContainer = Color(ink),
        secondary = Color(second), onSecondary = onColor(second),
        secondaryContainer = soft, onSecondaryContainer = Color(ink),
        background = Color(bg), onBackground = Color(ink),
        surface = Color(bg), onSurface = Color(ink),
        surfaceVariant = Color(card), onSurfaceVariant = Color(Look.mix(muted, ink, 0.24f)),
        surfaceContainerLowest = Color(bg), surfaceContainerLow = Color(card),
        surfaceContainer = Color(card), surfaceContainerHigh = raised, surfaceContainerHighest = raised,
        outline = Color(second), outlineVariant = Color(Look.mix(card, second, 0.5f))
    )
}

@Composable
fun ScaleTheme(store: PrefStore, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (store.int("theme", 0)) {
        1 -> true
        2 -> false
        else -> systemDark
    }
    store.int("style", 0)
    store.int("accent", 0)
    val style = Look.style(store.prefs)
    val tones = style.colors(dark).map { android.graphics.Color.parseColor(it) }
    val scheme = schemeOf(dark, tones[0], tones[1], tones[2], tones[3],
        Look.accent(store.prefs, dark), Look.second(store.prefs, dark))
    val face = if (style.mono) FontFamily.Monospace else FontFamily.Default
    val type = Typography().let {
        it.copy(
            headlineSmall = it.headlineSmall.copy(fontFamily = face),
            titleLarge = it.titleLarge.copy(fontFamily = face),
            titleMedium = it.titleMedium.copy(fontFamily = face)
        )
    }
    CompositionLocalProvider(
        LocalMotion provides store.motion,
        LocalBlur provides store.blur,
        LocalTileShape provides tileShape(store.int("shape", 0), style)
    ) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

/** The in-game panel is always dark and follows the assistant color. */
@Composable
fun OverlayTheme(store: PrefStore, content: @Composable () -> Unit) {
    store.version
    val accent = Floating.assistantColor(store.prefs)
    val scheme = schemeOf(true, 0xFF0B0B10.toInt(), 0xFF191B22.toInt(), 0xFFFFFFFF.toInt(),
        0xFFB8BCC8.toInt(), accent, Look.mix(accent, 0xFF000000.toInt(), 0.4f))
    CompositionLocalProvider(LocalMotion provides store.motion, LocalBlur provides store.blur) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** Blurs what is behind a window. Android 12 and newer only; older phones just skip it. */
fun applyWindowBlur(window: Window, level: Int) {
    if (Build.VERSION.SDK_INT < 31) return
    if (level > 0) {
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        val attributes = window.attributes
        attributes.blurBehindRadius = blurRadius(level)
        window.attributes = attributes
    } else window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
}

fun blurRadius(level: Int) = if (level >= 2) 60 else 20

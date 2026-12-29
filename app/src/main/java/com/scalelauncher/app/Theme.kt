package com.scalelauncher.app

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

val Brand = Color(Look.ACCENT)

private val AppShapes = Shapes(
    extraSmall = CutCornerShape(4.dp), small = CutCornerShape(6.dp),
    medium = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp),
    large = CutCornerShape(topStart = 18.dp, bottomEnd = 18.dp),
    extraLarge = CutCornerShape(topStart = 24.dp, bottomEnd = 24.dp)
)

private val AppType = Typography().let {
    it.copy(
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.Black),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = it.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    )
}

/** A dark console look. [accent] is only changed by the floating assistant. */
@Composable
fun ScaleTheme(accent: Color = Brand, content: @Composable () -> Unit) {
    val light = accent.red * 0.3f + accent.green * 0.6f + accent.blue * 0.1f > 0.55f
    val colors = darkColorScheme(
        primary = accent, onPrimary = if (light) Color(0xFF0A0C12) else Color.White,
        primaryContainer = accent.copy(alpha = 0.24f), onPrimaryContainer = Color.White,
        secondary = Color(0xFF8C7BFF), onSecondary = Color.White,
        secondaryContainer = accent.copy(alpha = 0.20f), onSecondaryContainer = Color.White,
        background = Color(0xFF08090F), onBackground = Color(0xFFF1F2F8),
        surface = Color(0xFF08090F), onSurface = Color(0xFFF1F2F8),
        surfaceVariant = Color(0xFF242837), onSurfaceVariant = Color(0xFFA9AFC3),
        surfaceContainerLowest = Color(0xFF050609), surfaceContainerLow = Color(0xFF0E1018),
        surfaceContainer = Color(0xFF12141E), surfaceContainerHigh = Color(0xFF181B28),
        surfaceContainerHighest = Color(0xFF212534),
        outline = Color(0xFF4A5066), outlineVariant = Color(0xFF262A3A)
    )
    MaterialTheme(colors, AppShapes, AppType, content)
}

package com.scalelauncher.app

/** A look: colors for dark and light, corner shape, outline and font. */
class Style(
    val name: String,
    private val darkColors: List<String>,
    private val lightColors: List<String>,
    val corners: List<Int>,
    val outline: Boolean,
    val mono: Boolean
) {
    /** Order: background, card, text, muted text, accent, second accent. */
    fun colors(dark: Boolean) = if (dark) darkColors else lightColors

    companion object {
        val all = listOf(
            Style("Default", listOf("#07070F", "#141426", "#F2F4FF", "#9AA0C3", "#00F5FF", "#FF2BD6"),
                listOf("#EEF1FA", "#FFFFFF", "#14142B", "#565B7A", "#007C89", "#B8008F"),
                listOf(18, 2, 18, 2), true, true),
            Style("Futuristic", listOf("#030B14", "#0C1C2E", "#E8F6FF", "#86A6C0", "#3DFFB0", "#4DA3FF"),
                listOf("#EAF5FB", "#FFFFFF", "#082033", "#4D6578", "#007A4D", "#1463C2"),
                listOf(24, 24, 4, 24), true, true),
            Style("Clean", listOf("#111318", "#1D2027", "#F1F2F6", "#A3A8B5", "#8AB4FF", "#5C6B8A"),
                listOf("#F6F7F9", "#FFFFFF", "#1A1C22", "#5F6472", "#1D5FD1", "#C9D3E6"),
                listOf(16, 16, 16, 16), true, false),
            Style("Minimalist", listOf("#000000", "#101010", "#FFFFFF", "#9A9A9A", "#FFFFFF", "#555555"),
                listOf("#FFFFFF", "#F1F1F1", "#000000", "#666666", "#000000", "#BBBBBB"),
                listOf(6, 6, 6, 6), false, false),
            Style("Sunset", listOf("#160A14", "#291523", "#FFF1EC", "#C7A0AA", "#FFB057", "#FF5C8A"),
                listOf("#FFF5EF", "#FFFFFF", "#2B1420", "#76525C", "#B35300", "#C4245A"),
                listOf(28, 28, 28, 28), true, false)
        )
    }
}

/** Colors offered for the FPS meter and crosshair. */
val OVERLAY_COLORS = listOf(
    "Cyan" to "#00F5FF", "Green" to "#39FF6A", "Yellow" to "#FFE14D",
    "Red" to "#FF4D4D", "Pink" to "#FF2BD6", "White" to "#FFFFFF"
)

val CROSSHAIR_SHAPES = listOf("Dot", "Cross", "Circle", "Cross+Dot")

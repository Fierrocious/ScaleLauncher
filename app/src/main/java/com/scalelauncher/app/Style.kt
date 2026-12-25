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
            Style("Default", listOf("#060606", "#141011", "#FFF3F3", "#B59A9C", "#FF2A36", "#7A1018"),
                listOf("#F8F3F3", "#FFFFFF", "#1C0E10", "#6E5457", "#C40D1C", "#E2A9AE"),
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
                listOf(28, 28, 28, 28), true, false),
            Style("Matrix", listOf("#020A04", "#0A1A0E", "#E4FFE8", "#7FAE88", "#39FF6A", "#1FA34A"),
                listOf("#F0FAF2", "#FFFFFF", "#0B2412", "#48694F", "#0F7A32", "#4C9A62"),
                listOf(4, 4, 4, 4), true, true),
            Style("Ocean", listOf("#041421", "#0B2336", "#EAF7FF", "#8FB0C4", "#35C8FF", "#2E7FB8"),
                listOf("#EEF8FD", "#FFFFFF", "#0A2536", "#4A6A7D", "#0670A8", "#5AA9D0"),
                listOf(20, 20, 20, 20), true, false),
            Style("Crimson", listOf("#120508", "#220C12", "#FFECEF", "#C4959E", "#FF4D67", "#B3243B"),
                listOf("#FFF2F4", "#FFFFFF", "#2D0B12", "#7A4A53", "#B3112F", "#D9667A"),
                listOf(2, 18, 2, 18), true, true),
            Style("Gold", listOf("#0E0B04", "#1D180A", "#FFF8E6", "#B9AC85", "#FFCC33", "#A8841C"),
                listOf("#FCF8EC", "#FFFFFF", "#2A220A", "#6D6140", "#856300", "#C3A243"),
                listOf(12, 12, 12, 12), true, false)
        )
    }
}

/** Colors offered for the FPS meter and crosshair. */
val OVERLAY_COLORS = listOf(
    "Cyan" to "#00F5FF", "Green" to "#39FF6A", "Yellow" to "#FFE14D",
    "Red" to "#FF4D4D", "Pink" to "#FF2BD6", "White" to "#FFFFFF",
    "Purple" to "#A970FF", "Orange" to "#FF9638", "Teal" to "#22D3B6",
    "Lime" to "#B7F34A", "Blue" to "#438CFF", "Amber" to "#FFC247"
)

val CROSSHAIR_SHAPES = listOf("Dot", "Cross", "Circle", "Cross+Dot")

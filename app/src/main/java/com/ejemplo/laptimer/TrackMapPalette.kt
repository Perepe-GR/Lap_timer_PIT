package com.ejemplo.laptimer

import android.graphics.Color

/**
 * Dynamic sector palette from the active [ThemeManager] theme: theme accent plus the semantic
 * [ThemeColors] tokens, with hue-rotated derivations when the circuit has more than 4 sectors.
 */
internal object TrackMapPalette {
    private var themeId: String? = null
    private var base: IntArray = intArrayOf()

    fun sectorColors(count: Int): IntArray {
        val theme = ThemeManager.currentTheme.value
        if (theme.id != themeId) {
            themeId = theme.id
            base = intArrayOf(theme.accent, ThemeColors.cyan, ThemeColors.purpleSoft, ThemeColors.amber)
        }
        val n = count.coerceAtLeast(1)
        if (n <= base.size) return base.copyOf(n)
        return IntArray(n) { i -> if (i < base.size) base[i] else derive(base[0], i) }
    }

    /** Live mark colour for a completed or in-progress sector. */
    fun trailColor(kind: MarkKind?): Int = when (kind) {
        MarkKind.PURPLE -> ThemeColors.purple
        MarkKind.GREEN -> ThemeColors.lime
        MarkKind.YELLOW -> ThemeColors.amber
        else -> ThemeColors.cyan
    }

    /** Candidate colours used to group trail segments (one Path per colour). */
    fun trailColors(): IntArray = intArrayOf(ThemeColors.purple, ThemeColors.lime, ThemeColors.amber, ThemeColors.cyan)

    private fun derive(accent: Int, step: Int): Int {
        val hsl = FloatArray(3)
        Color.colorToHSV(accent, hsl)
        hsl[0] = (hsl[0] + (step - 3) * 47f) % 360f; hsl[1] = (hsl[1] * 0.85f).coerceIn(0.35f, 1f); hsl[2] = hsl[2].coerceIn(0.55f, 0.95f)
        return Color.HSVToColor(hsl)
    }
}

package dev.onairtv.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {

    /** WCAG contrast ratio, 1 to 21. */
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun assertContrast(name: String, min: Float, text: Color, background: Color) {
        val ratio = contrast(text, background)
        assertTrue("$name is only $ratio:1", ratio >= min)
    }

    @Test
    fun idsAreStable() {
        // Stored in preferences: changing one would silently reset that user's theme.
        assertEquals(
            listOf("on-air", "midnight", "pure-black", "forest", "plum", "daylight"),
            AppTheme.entries.map { it.id },
        )
    }

    @Test
    fun fromIdFindsEveryTheme() {
        AppTheme.entries.forEach { assertEquals(it, AppTheme.fromId(it.id)) }
    }

    @Test
    fun unknownOrMissingIdFallsBackToDefault() {
        assertEquals(AppTheme.OnAir, AppTheme.fromId(null))
        assertEquals(AppTheme.OnAir, AppTheme.fromId("no-such-theme"))
    }

    @Test
    fun textIsReadableInEveryTheme() {
        AppTheme.entries.forEach { theme ->
            listOf("app" to theme.palette, "player" to theme.player).forEach { (where, p) ->
                val name = "${theme.label} $where"
                assertContrast("$name text", 7f, p.text, p.background)
                assertContrast("$name muted text", 4.5f, p.mutedText, p.background)
                assertContrast("$name muted text on panel", 4.5f, p.mutedText, p.panel)
                assertContrast("$name selected row", 7f, p.text, p.selected)
                assertContrast("$name focused row", 7f, p.onHighlight, p.highlight)
                assertContrast("$name focus against background", 3f, p.highlight, p.background)
                assertContrast("$name accent", 4.5f, p.accent, p.background)
            }
        }
    }

    @Test
    fun coloursOverVideoAreAlwaysDark() {
        AppTheme.entries.forEach { assertTrue(it.label, it.player.background.luminance() < 0.05f) }
    }
}

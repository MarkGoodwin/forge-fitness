package dev.forge.fitness.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.forge.fitness.ui.progress.heat
import dev.forge.fitness.ui.theme.*
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG AA: 4.5:1 for text, 3:1 for shapes that carry meaning. */
class ContrastTest {
    private val all = dev.forge.fitness.data.Accent.entries.flatMap { listOf(forgeColors(it, true), forgeColors(it, false)) }
    private fun ratio(a: Color, b: Color): Float { val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending(); return (x + .05f) / (y + .05f) }
    private fun check(name: String, fg: Color, bg: Color, min: Float) = ratio(fg, bg).let { assertTrue("$name is $it, needs $min", it >= min) }

    @Test fun textIsReadable() = all.forEach { c ->
        val t = if (c.dark) "dark" else "light"
        for ((n, bg) in listOf("background" to c.background, "surface" to c.surface, "surfaceHigh" to c.surfaceHigh)) {
            check("$t text on $n", c.text, bg, 4.5f); check("$t muted on $n", c.textMuted, bg, 4.5f); check("$t accent on $n", c.accent, bg, 4.5f)
            check("$t amber on $n", c.amber, bg, 4.5f); check("$t error on $n", c.error, bg, 4.5f)
        }
        check("$t onAccent", c.onAccent, c.accent, 4.5f)
    }
    @Test fun chartMarksAreVisible() = all.forEach { check("chart", it.chart, it.background, 3f) }
    @Test fun calendarNumbersAreReadable() = all.forEach { c ->
        listOf(0f, .3f, .7f, 1f).forEach { f -> heat(c, f).let { (fill, ink) -> check("heat $f dark=${c.dark}", ink, fill, 4.5f) } }
        check("heat none", heat(c, null).second, c.background, 4.5f)
    }
}

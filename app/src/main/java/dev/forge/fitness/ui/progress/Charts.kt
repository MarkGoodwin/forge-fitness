package dev.forge.fitness.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.forge.fitness.domain.Analytics
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge

/** [axis] is the short label under the plot, [name] the full one in the readout and the table. */
data class Mark(val axis: String, val name: String, val value: Double?, val x: Float)

/**
 * One series on one axis. The readout shows the newest value, or the one touched.
 * The table holds every value, for screen readers and for anyone who prefers it.
 */
@Composable
fun Chart(title: String, marks: List<Mark>, format: (Double) -> String, line: Boolean = false, whole: Boolean = false, max: Double? = null, axisFormat: (Double) -> String = ::compact) {
    val known = marks.filter { it.value != null }
    if (known.isEmpty()) return
    var table by rememberSaveable(title) { mutableStateOf(false) }
    var picked by remember(marks) { mutableStateOf<Int?>(null) }
    val shown = picked?.let(marks::getOrNull) ?: known.last()
    Column(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 12.dp)) {
        Row {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(shown.value?.let(format) ?: "Nothing scheduled", style = MaterialTheme.typography.headlineSmall)
                Text(shown.name, style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
            }
            TextButton({ table = !table }, Modifier.heightIn(min = 48.dp).semantics { contentDescription = if (table) "Show $title as a chart" else "Show $title as a table" }) { Text(if (table) "Chart" else "Table") }
        }
        if (table) known.asReversed().forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }) { Text(m.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted); Text(format(m.value!!), style = MaterialTheme.typography.bodyMedium) }
        }
        else Plot(title, marks, known, format, line, whole, max, axisFormat, picked) { picked = it }
    }
}

fun compact(v: Double): String = if (v >= 10_000) "${(v / 1000).trim()}K" else v.field()

@Composable
private fun Plot(title: String, marks: List<Mark>, known: List<Mark>, format: (Double) -> String, line: Boolean, whole: Boolean, max: Double?, axisFormat: (Double) -> String, picked: Int?, pick: (Int) -> Unit) {
    val c = Forge.colors
    val measure = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(color = c.textMuted)
    val values = known.map { it.value!! }
    val ticks = remember(marks, max) { Analytics.ticks(if (line) values.min() else 0.0, max ?: values.max(), whole) }
    val tickText = ticks.map { measure.measure(axisFormat(it), label) }
    val axisText = marks.map { measure.measure(it.axis, label) }
    val summary = "$title chart, ${known.size} points from ${format(known.first().value!!)}, ${known.first().name}, to ${format(known.last().value!!)}, ${known.last().name}. Lowest ${format(values.min())}, highest ${format(values.max())}."
    // Axis labels grow with the font size, so the plot keeps its own height.
    val axisHeight = with(androidx.compose.ui.platform.LocalDensity.current) { axisText.maxOf { it.size.height }.toDp() } + 8.dp
    var width by remember { mutableFloatStateOf(1f) }
    var left by remember { mutableFloatStateOf(0f) }
    fun at(x: Float) { val f = ((x - left) / (width - left)).coerceIn(0f, 1f); pick(marks.indices.filter { marks[it].value != null || !line }.minBy { kotlin.math.abs(marks[it].x - f) }) }
    Canvas(Modifier.padding(top = 8.dp).fillMaxWidth().height(140.dp + axisHeight)
        .pointerInput(marks) { detectTapGestures { at(it.x) } }
        .pointerInput(marks) { detectHorizontalDragGestures { change, _ -> at(change.position.x) } }
        .clearAndSetSemantics { contentDescription = summary }) {
        val gutter = tickText.maxOf { it.size.width } + 10.dp.toPx()
        width = size.width; left = gutter
        val top = tickText[0].size.height / 2f
        val bottom = size.height - axisHeight.toPx()
        val lo = ticks.first(); val hi = ticks.last()
        fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()
        fun x(m: Mark) = gutter + m.x * (size.width - gutter)
        ticks.forEachIndexed { i, t ->
            drawLine(c.line, Offset(gutter, y(t)), Offset(size.width, y(t)), 1.dp.toPx())
            drawText(tickText[i], topLeft = Offset(gutter - 10.dp.toPx() - tickText[i].size.width, y(t) - tickText[i].size.height / 2f))
        }
        // Keep the newest label and drop any that would touch a neighbor.
        var edge = Float.MAX_VALUE
        marks.indices.reversed().forEach { i ->
            val w = axisText[i].size.width
            val lx = (x(marks[i]) - w / 2f).coerceIn(gutter, (size.width - w).coerceAtLeast(gutter))
            if (lx + w + 8.dp.toPx() <= edge && marks[i].axis.isNotEmpty()) { drawText(axisText[i], topLeft = Offset(lx, bottom + 6.dp.toPx())); edge = lx }
        }
        if (line) {
            val path = Path()
            known.forEachIndexed { i, m -> if (i == 0) path.moveTo(x(m), y(m.value!!)) else path.lineTo(x(m), y(m.value!!)) }
            picked?.let(marks::getOrNull)?.let { m -> drawLine(c.textMuted, Offset(x(m), top), Offset(x(m), bottom), 1.dp.toPx()) }
            drawPath(path, c.chart, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val focus = picked?.let(marks::getOrNull) ?: known.last()
            (if (known.size <= 12) known else listOf(focus)).forEach { m ->
                drawCircle(c.background, 6.dp.toPx(), Offset(x(m), y(m.value!!)))
                drawCircle(if (m == focus) c.text else c.chart, 4.dp.toPx(), Offset(x(m), y(m.value)))
            }
        } else {
            val w = minOf(24.dp.toPx(), (size.width - gutter) / marks.size - 2.dp.toPx()).coerceAtLeast(1f)
            marks.forEachIndexed { i, m ->
                val v = m.value ?: return@forEachIndexed
                if (v <= 0) return@forEachIndexed
                val r = CornerRadius(minOf(4.dp.toPx(), w / 2))
                val bar = Path().apply { addRoundRect(RoundRect(Rect(x(m) - w / 2, y(v), x(m) + w / 2, bottom), topLeft = r, topRight = r)) }
                drawPath(bar, c.chart, if (picked == null || picked == i) 1f else .45f)
            }
        }
    }
}

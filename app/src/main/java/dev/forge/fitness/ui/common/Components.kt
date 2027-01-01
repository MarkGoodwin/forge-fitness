package dev.forge.fitness.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.forge.fitness.domain.ItemState
import dev.forge.fitness.ui.theme.Forge

val Edge = 20.dp

/** Drops a trailing ".0" so weights and counts read naturally. */
fun Double.trim(): String = if (this % 1.0 == 0.0) "%,d".format(toLong()) else "%,.1f".format(this)
/** Plain form for text fields. */
fun Double.field(): String = if (this % 1.0 == 0.0) toLong().toString() else "%.2f".format(java.util.Locale.ROOT, this).trimEnd('0').trimEnd('.')
private val grouped = Regex("[1-9]\\d{0,2}(,\\d{3})+(\\.\\d*)?")
/** Reads "8,000" as eight thousand and "7,5" as seven and a half. */
fun String.number(): Double? = trim().let { if (it.matches(grouped)) it.replace(",", "") else it }.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
fun clock(totalSec: Long): String = if (totalSec >= 3600) "%d:%02d:%02d".format(totalSec / 3600, totalSec / 60 % 60, totalSec % 60) else "%d:%02d".format(totalSec / 60, totalSec % 60)
fun minutes(ms: Long): String = (ms / 60000).let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" }

/** Status box. Each state has its own shape, never color alone. */
@Composable
fun StateBox(state: ItemState, modifier: Modifier = Modifier, size: Dp = 28.dp, fraction: Float = 0f) {
    val c = Forge.colors
    val fill by animateColorAsState(if (state == ItemState.DONE) c.accent else Color.Transparent, tween(160), label = "fill")
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val w = 2.dp.toPx()
        val r = androidx.compose.ui.geometry.CornerRadius(7.dp.toPx())
        val edge = when (state) { ItemState.DONE -> c.accent; ItemState.PARTIAL -> c.amber; ItemState.SKIPPED -> c.line; else -> c.textMuted }
        if (state == ItemState.PARTIAL) {
            val h = (s - 2 * w) * fraction.coerceIn(0.1f, 0.95f)
            drawRoundRect(c.amber, Offset(w * 1.5f, s - w * 1.5f - h + w), Size(s - 3 * w, h - w), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        }
        if (fill != Color.Transparent) drawRoundRect(fill, cornerRadius = r)
        if (state == ItemState.SKIPPED) drawRoundRect(c.surfaceHigh, cornerRadius = r)
        drawRoundRect(edge, Offset(w / 2, w / 2), Size(s - w, s - w), r, Stroke(w))
        if (state == ItemState.DONE) {
            drawLine(c.onAccent, Offset(s * .27f, s * .52f), Offset(s * .44f, s * .68f), w * 1.3f, StrokeCap.Round)
            drawLine(c.onAccent, Offset(s * .44f, s * .68f), Offset(s * .74f, s * .34f), w * 1.3f, StrokeCap.Round)
        }
        if (state == ItemState.SKIPPED) drawLine(c.textMuted, Offset(s * .3f, s / 2), Offset(s * .7f, s / 2), w, StrokeCap.Round)
    }
}

/** One segment per scheduled item, so the bar shows how many are left and not only how much. */
@Composable
fun SegmentBar(done: Int, total: Int, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val c = Forge.colors
    val filled by animateFloatAsState(done.toFloat(), tween(200), label = "segments")
    Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics { }) {
        val n = total.coerceAtLeast(1)
        val gap = if (n > 24) 1.dp.toPx() else 4.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        val r = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
        repeat(n) { i ->
            val x = i * (w + gap)
            drawRoundRect(c.line, Offset(x, 0f), Size(w, size.height), r)
            val part = (filled - i).coerceIn(0f, 1f)
            if (part > 0) drawRoundRect(c.accent, Offset(x, 0f), Size(w * part, size.height), r)
        }
    }
}

@Composable
fun ForgeButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) =
    Button(onClick, modifier.heightIn(min = 52.dp), enabled, shape = MaterialTheme.shapes.medium) { ButtonContent(text, icon) }

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, danger: Boolean = false, enabled: Boolean = true) =
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(Forge.colors.surfaceHigh, if (danger) Forge.colors.error else Forge.colors.text)) { ButtonContent(text, icon) }

@Composable
private fun ButtonContent(text: String, icon: ImageVector?) {
    if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
    Text(text, maxLines = 2, textAlign = TextAlign.Center)
}

@Composable
fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Forge.colors.text, enabled: Boolean = true) =
    IconButton(onClick, modifier.size(48.dp), enabled) { Icon(icon, label, tint = if (enabled) tint else Forge.colors.line) }

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(start = Edge, end = 8.dp, top = 20.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium); action()
    }

@Composable
fun ListRow(
    title: String, modifier: Modifier = Modifier, supporting: String? = null, onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable RowScope.() -> Unit)? = null,
) = Row(
    modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 64.dp)
        .padding(start = Edge, end = if (trailing != null) 8.dp else Edge, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!supporting.isNullOrBlank()) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    trailing?.invoke(this)
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, action: @Composable ColumnScope.() -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(Edge, 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = Forge.colors.textMuted)
        Spacer(Modifier.height(8.dp)); action()
    }

@Composable
fun Confirm(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = true) = AlertDialog(
    onDismiss, { TextButton({ onDismiss(); onConfirm() }) { Text(confirm, color = if (danger) Forge.colors.error else Forge.colors.accent) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel", color = Forge.colors.text) } }, title = { Text(title) }, text = { Text(body) },
)

/** Back that asks first when there are changes. Returns what the Back arrow should do. */
@Composable
fun askToLeave(dirty: Boolean, what: String, back: () -> Unit): () -> Unit {
    var leaving by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(dirty) { leaving = true }
    if (leaving) Confirm("Leave without saving?", "Your changes to this $what will be lost.", "Leave", back, { leaving = false })
    return { if (dirty) leaving = true else back() }
}

/** The emblem on its own dark tile, so it looks the same in both themes. */
@Composable
fun LogoMark(modifier: Modifier = Modifier, size: Dp = 44.dp) = androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.forge.fitness.R.drawable.logo_mark), null, modifier.size(size))

/** Asked before an easier workout. On the third day in a week it asks whether you need it. */
@Composable
fun EasyDialog(third: Boolean, full: () -> Unit, easy: () -> Unit, dismiss: () -> Unit) {
    fun then(f: () -> Unit): () -> Unit = { dismiss(); f() }
    if (third) AlertDialog(dismiss, { TextButton(then(full)) { Text("Push past it") } }, dismissButton = { TextButton(then(easy)) { Text("I need it", color = Forge.colors.text) } },
        title = { Text("Do you really need this?") }, text = { Text("This is your third easier day in a week. Should you push past it? If you are sick, hurt or worn out, take the easier one.") })
    else AlertDialog(dismiss, { TextButton(then(easy)) { Text("Start easier") } }, dismissButton = { TextButton(dismiss) { Text("Cancel", color = Forge.colors.text) } },
        title = { Text("Not feeling it today?") }, text = { Text("You get a shorter or easier version with lighter weights. It still counts for your checklist and streak, and does not change your next weights.") })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Forge.colors.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { content() }
    }

/** Screen frame for everything below the four main tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) = Scaffold(
    topBar = {
        TopAppBar({ Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconAction(ForgeIcons.Back, "Back", onBack) }, actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(Forge.colors.background, scrolledContainerColor = Forge.colors.background))
    },
    bottomBar = bottom, containerColor = Forge.colors.background, contentWindowInsets = WindowInsets.safeDrawing, content = content,
)

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, number: Boolean = false, lines: Int = 1, error: String? = null, suffix: String? = null) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = lines, isError = error != null,
    supportingText = error?.let { { Text(it) } }, suffix = suffix?.let { { Text(it) } }, shape = MaterialTheme.shapes.medium,
    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
        capitalization = if (number) androidx.compose.ui.text.input.KeyboardCapitalization.None else androidx.compose.ui.text.input.KeyboardCapitalization.Sentences,
        keyboardType = if (number) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Text),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(options: List<T>, selected: (T) -> Boolean, label: (T) -> String, onClick: (T) -> Unit, modifier: Modifier = Modifier) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> Chip(selected(o), label(o)) { onClick(o) } }
    }

/** The same chips in one line that scrolls sideways, for filters above a long list. */
@Composable
fun <T> ChoiceRow(options: List<T>, selected: (T) -> Boolean, label: (T) -> String, onClick: (T) -> Unit, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> Chip(selected(o), label(o)) { onClick(o) } }
    }

@Composable
private fun Chip(on: Boolean, text: String, onClick: () -> Unit) = FilterChip(on, onClick, { Text(text) }, shape = RoundedCornerShape(10.dp),
    leadingIcon = if (on) { { Icon(ForgeIcons.Check, null, Modifier.size(16.dp)) } } else null,
    colors = FilterChipDefaults.filterChipColors(labelColor = Forge.colors.text, selectedContainerColor = Forge.colors.surfaceHigh, selectedLabelColor = Forge.colors.text, selectedLeadingIconColor = Forge.colors.accent),
    border = FilterChipDefaults.filterChipBorder(true, on, borderColor = Forge.colors.line, selectedBorderColor = Forge.colors.accent, selectedBorderWidth = 1.dp))

@Composable
fun SwitchRow(title: String, supporting: String?, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleableRow(checked, onChange).heightIn(min = 64.dp).padding(Edge, 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted)
    }
    Switch(checked, null)
}
private fun Modifier.toggleableRow(checked: Boolean, onChange: (Boolean) -> Unit) =
    this.then(Modifier.clickable(role = Role.Switch) { onChange(!checked) }.semantics { toggleableState = androidx.compose.ui.state.ToggleableState(checked) })

/** Navigation must happen on the main thread, including after a database call and under test. */
@Composable
fun rememberMainScope() = rememberCoroutineScope { kotlinx.coroutines.Dispatchers.Main.immediate }

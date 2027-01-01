package dev.forge.fitness.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.forge.fitness.data.Accent
import dev.forge.fitness.data.ThemeMode

/** Color tokens. See DESIGN.md. */
@Immutable
data class ForgeColors(
    val background: Color, val surface: Color, val surfaceHigh: Color, val text: Color, val textMuted: Color,
    val line: Color, val accent: Color, val onAccent: Color, val amber: Color, val error: Color, val dark: Boolean,
    /** Chart marks. One step darker than the accent in the dark theme, so filled shapes do not glare. */
    val chart: Color,
)

private val darkGreen = ForgeColors(
    Color(0xFF0E100F), Color(0xFF151816), Color(0xFF1F2320), Color(0xFFF1F4EC), Color(0xFFA3AB9D),
    Color(0xFF2C312D), Color(0xFFB7D36B), Color(0xFF171D08), Color(0xFFE3B25B), Color(0xFFF2A097), true, Color(0xFF86A33F),
)
private val lightGreen = ForgeColors(
    Color(0xFFF6F7F3), Color(0xFFFFFFFF), Color(0xFFE9ECE3), Color(0xFF161A15), Color(0xFF545C50),
    Color(0xFFD5DACE), Color(0xFF4C6512), Color(0xFFFFFFFF), Color(0xFF855800), Color(0xFFA5281D), false, Color(0xFF4C6512),
)
// Gray with a little violet or blue in it, so the accent does not look pasted on.
private val darkViolet = darkGreen.copy(background = Color(0xFF0F0E12), surface = Color(0xFF17151C), surfaceHigh = Color(0xFF231F2B), text = Color(0xFFF3F0F7), textMuted = Color(0xFFABA5B6), line = Color(0xFF322D3B))
private val lightViolet = lightGreen.copy(background = Color(0xFFF8F6FB), surfaceHigh = Color(0xFFECE7F3), text = Color(0xFF19161F), textMuted = Color(0xFF58525F), line = Color(0xFFDAD4E3))
private val darkBlue = darkGreen.copy(background = Color(0xFF0D0F12), surface = Color(0xFF14171C), surfaceHigh = Color(0xFF1E232A), text = Color(0xFFEFF3F8), textMuted = Color(0xFFA1A9B4), line = Color(0xFF2B313A))
private val lightBlue = lightGreen.copy(background = Color(0xFFF5F7FA), surfaceHigh = Color(0xFFE6EBF2), text = Color(0xFF14181F), textMuted = Color(0xFF515A66), line = Color(0xFFD2D9E3))
private fun ForgeColors.with(accent: Long, chart: Long, on: Long = 0xFFFFFFFF) = copy(accent = Color(accent), chart = Color(chart), onAccent = Color(on))

/** The colors for one accent. Amber means partly done and red means an error, so neither can be an accent. */
fun forgeColors(accent: Accent, dark: Boolean): ForgeColors = when (accent) {
    Accent.PURPLE -> if (dark) darkViolet.with(0xFFC39BFF, 0xFF9A6CE0, 0xFF1C0B36) else lightViolet.with(0xFF6A2FB5, 0xFF6A2FB5)
    Accent.LIME -> if (dark) darkGreen else lightGreen
    Accent.BLUE -> if (dark) darkBlue.with(0xFF8DBBFF, 0xFF5B8FDB, 0xFF071B38) else lightBlue.with(0xFF1F57AE, 0xFF1F57AE)
    Accent.TEAL -> if (dark) darkGreen.with(0xFF6DD5C3, 0xFF3F9F90, 0xFF04211C) else lightGreen.with(0xFF0A6157, 0xFF0A6157)
    Accent.PINK -> if (dark) darkViolet.with(0xFFFF9BCB, 0xFFCF6398, 0xFF380A21) else lightViolet.with(0xFF9E2264, 0xFF9E2264)
}

private val LocalForge = staticCompositionLocalOf { forgeColors(Accent.PURPLE, true) }

object Forge { val colors: ForgeColors @Composable @ReadOnlyComposable get() = LocalForge.current }

private const val TABULAR = "tnum"
private fun style(size: Int, line: Int, weight: FontWeight, spacing: Double = 0.0) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp, fontFeatureSettings = TABULAR)

private val type = Typography(
    displayLarge = style(64, 68, FontWeight.SemiBold, -1.5), displayMedium = style(48, 52, FontWeight.SemiBold, -1.0),
    displaySmall = style(36, 40, FontWeight.SemiBold, -0.5), headlineMedium = style(28, 34, FontWeight.SemiBold),
    headlineSmall = style(24, 30, FontWeight.SemiBold), titleLarge = style(20, 26, FontWeight.SemiBold),
    titleMedium = style(17, 23, FontWeight.SemiBold), titleSmall = style(15, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 23, FontWeight.Normal), bodyMedium = style(14, 20, FontWeight.Normal), bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(15, 20, FontWeight.SemiBold), labelMedium = style(13, 18, FontWeight.Medium), labelSmall = style(12, 16, FontWeight.Medium),
)

@Composable
fun ForgeTheme(mode: ThemeMode = ThemeMode.SYSTEM, accent: Accent = Accent.PURPLE, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    val c = remember(accent, dark) { forgeColors(accent, dark) }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.surfaceHigh, onPrimaryContainer = c.text,
        secondary = c.textMuted, onSecondary = c.background, secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.text,
        tertiary = c.amber, onTertiary = c.background, background = c.background, onBackground = c.text, surface = c.background, onSurface = c.text,
        surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textMuted, outline = c.textMuted, outlineVariant = c.line, error = c.error, onError = c.background,
        surfaceContainerLowest = c.background, surfaceContainerLow = c.surface, surfaceContainer = c.surface, surfaceContainerHigh = c.surface,
        surfaceContainerHighest = c.surfaceHigh, surfaceTint = Color.Transparent,
    )
    CompositionLocalProvider(LocalForge provides c) {
        MaterialTheme(
            scheme, shapes = Shapes(RoundedCornerShape(6.dp), RoundedCornerShape(10.dp), RoundedCornerShape(14.dp), RoundedCornerShape(20.dp), RoundedCornerShape(24.dp)),
            typography = type, content = content,
        )
    }
}

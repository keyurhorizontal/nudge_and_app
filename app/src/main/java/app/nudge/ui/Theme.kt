package app.nudge.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Colours taken from the app icon: cream + bronze bell (light), navy + gold (dark), patina green as secondary. */
data class Palette(
    val bg: Color, val sf: Color, val s2: Color, val tx: Color, val mu: Color, val ln: Color,
    val pr: Color, val onPr: Color, val sel: Color, val onSel: Color, val selRing: Color, val acc: Color,
    val miss: Color, val warnBg: Color, val warnTx: Color, val wa: Color, val hl: Color, val okBg: Color, val okTx: Color,
    val missBg: Color, val dark: Boolean,
)

val LightPalette = Palette(
    bg = Color(0xFFFBF8F3), sf = Color(0xFFF3EDE4), s2 = Color(0xFFE8DFD1), tx = Color(0xFF1F1B16), mu = Color(0xFF50463A),
    ln = Color(0xFFE0D6C6), pr = Color(0xFF8A5A1F), onPr = Color.White, sel = Color(0xFF8A5A1F), onSel = Color.White,
    selRing = Color(0xFF8A5A1F), acc = Color(0xFF8A5A1F), miss = Color(0xFFB3261E), warnBg = Color(0xFFFCEFD2),
    warnTx = Color(0xFF6B4A00), wa = Color(0xFF1B8A3A), hl = Color(0xFFF7DFBB), okBg = Color(0xFFD9E8E2), okTx = Color(0xFF0F2A23),
    missBg = Color(0xFFF9DEDC), dark = false,
)

/** Premium dark ("obsidian + champagne"): near-black layers, hairlines, white selected chips, gold gradient only on key actions. */
val DarkPalette = Palette(
    bg = Color(0xFF0B0B0D), sf = Color(0xFF141416), s2 = Color(0xFF242428), tx = Color(0xFFF3EEE6), mu = Color(0xFF9B958B),
    ln = Color(0xFF2C2C30), pr = Color(0xFFDCB77A), onPr = Color(0xFF1D1408), sel = Color(0xFFF3EEE6), onSel = Color(0xFF121214),
    selRing = Color(0xFFF3EEE6), acc = Color(0xFFDCB77A), miss = Color(0xFFE8877C), warnBg = Color(0xFF221D14),
    warnTx = Color(0xFFEFD49B), wa = Color(0xFF6FCF8E), hl = Color(0xFF262016), okBg = Color(0xFF17261D), okTx = Color(0xFFA8E0BC),
    missBg = Color(0xFF2A1614), dark = true,
)

/** Champagne gold gradient used on Save / Done / primary buttons in dark mode. */
val GoldBrush = Brush.linearGradient(listOf(Color(0xFFEFD49B), Color(0xFFC9995A)))

/** Primary-action fill: gold gradient in dark, solid bronze in light. */
@Composable
fun Modifier.primaryFill(enabled: Boolean = true): Modifier =
    if (!enabled) background(P.s2) else if (P.dark) background(GoldBrush) else background(P.pr)

val LocalPalette = staticCompositionLocalOf { LightPalette }
val P: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

@Composable
fun NudgeTheme(themeSetting: Int, content: @Composable () -> Unit) {
    val dark = when (themeSetting) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val p = if (dark) DarkPalette else LightPalette
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.pr, onPrimary = p.onPr, background = p.bg, onBackground = p.tx, surface = p.sf, onSurface = p.tx,
        surfaceContainerLow = p.sf, surfaceContainer = p.sf, surfaceContainerHigh = p.sf, surfaceContainerHighest = p.s2,
        onSurfaceVariant = p.mu, outline = p.ln, outlineVariant = p.ln, error = p.miss,
        primaryContainer = p.hl, onPrimaryContainer = p.tx, secondaryContainer = p.okBg, onSecondaryContainer = p.okTx,
        surfaceVariant = p.s2, surfaceContainerLowest = p.bg, errorContainer = p.missBg,
        inverseSurface = if (dark) Color(0xFFF3EEE6) else Color(0xFF322F2A),
        inverseOnSurface = if (dark) Color(0xFF1F1B16) else Color(0xFFF7EFE4),
        inversePrimary = if (dark) Color(0xFF7A4E17) else Color(0xFFE2B86B),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

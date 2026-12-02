package app.sitelog

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Same visual language as Clarity and Stardust (Nothing style): pure black and white,
// dot-matrix titles, mono labels, dotted rules, one accent colour. Site Log uses a planning-map blue.

@Immutable
data class Palette(
    val dark: Boolean,
    val paper: Color,
    val paperDeep: Color,
    val card: Color,
    val ink: Color,
    val onInk: Color,
    val grey: Color,
    val lightGrey: Color,
    val accent: Color,
    val accentSoft: Color,
)

private val Blue = Color(0xFF2E6BE6)

val LightPalette = Palette(
    dark = false,
    paper = Color(0xFFF2F2F2),
    paperDeep = Color(0xFFE6E6E6),
    card = Color(0xFFFFFFFF),
    ink = Color(0xFF000000),
    onInk = Color.White,
    grey = Color(0xFF7A7A7A),
    lightGrey = Color(0xFFC4C4C4),
    accent = Blue,
    accentSoft = lerp(Color(0xFFF2F2F2), Blue, 0.14f),
)

val DarkPalette = Palette(
    dark = true,
    paper = Color(0xFF000000),
    paperDeep = Color(0xFF1A1A1A),
    card = Color(0xFF111111),
    ink = Color(0xFFFFFFFF),
    onInk = Color(0xFF000000),
    grey = Color(0xFF8A8A8A),
    lightGrey = Color(0xFF333333),
    accent = Blue,
    accentSoft = lerp(Color.Black, Blue, 0.25f),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

object Ink {
    val Red: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
    val AccentSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accentSoft
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalPalette.current.dark
    val Paper: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.paper
    val PaperDeep: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.paperDeep
    val Card: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.card
    val Black: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.ink
    val OnInk: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onInk
    val Grey: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.grey
    val LightGrey: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.lightGrey
}

private fun colorScheme(p: Palette): ColorScheme {
    val base = if (p.dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = p.accent,
        onPrimary = Color.White,
        primaryContainer = p.accentSoft,
        onPrimaryContainer = p.ink,
        secondary = p.ink,
        onSecondary = p.onInk,
        secondaryContainer = p.accentSoft,
        onSecondaryContainer = p.ink,
        background = p.paper,
        onBackground = p.ink,
        surface = p.paper,
        onSurface = p.ink,
        surfaceVariant = p.paperDeep,
        onSurfaceVariant = p.grey,
        surfaceContainerLowest = p.card,
        surfaceContainerLow = p.card,
        surfaceContainer = p.card,
        surfaceContainerHigh = p.card,
        surfaceContainerHighest = p.paperDeep,
        outline = p.ink,
        outlineVariant = p.lightGrey,
        error = p.accent,
        onError = Color.White,
        scrim = Color.Black,
    )
}

/** Dot-matrix display face (Doto, open licence) for titles and big readouts. */
@OptIn(ExperimentalTextApi::class)
val DotFont = FontFamily(
    Font(R.font.doto, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(800))),
    Font(R.font.doto, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
)

/** Monospaced face for small uppercase labels, as on Nothing's UI. */
val MonoFont = FontFamily(
    Font(R.font.space_mono, FontWeight.Normal),
    Font(R.font.space_mono_bold, FontWeight.Bold),
)

private val mono = TextStyle(fontFamily = MonoFont, letterSpacing = 1.2.sp)

private val typography = Typography(
    displaySmall = TextStyle(fontFamily = DotFont, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp),
    headlineMedium = TextStyle(fontFamily = DotFont, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp),
    titleLarge = TextStyle(fontFamily = DotFont, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp),
    titleMedium = mono.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp),
    labelLarge = mono.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
    labelMedium = mono.copy(fontSize = 11.sp),
    labelSmall = mono.copy(fontSize = 10.sp),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Light mode by default (readable outdoors); dark mode in Settings. */
@Composable
fun SiteTheme(content: @Composable () -> Unit) {
    val dark by Store.darkMode.collectAsState()
    val palette = if (dark) DarkPalette else LightPalette
    MaterialTheme(colorScheme = colorScheme(palette), typography = typography, shapes = shapes) {
        CompositionLocalProvider(
            LocalPalette provides palette,
            LocalContentColor provides palette.ink,
            content = content,
        )
    }
}

/** A row of dots, used where a plain rule would be (Nothing's dot-matrix look). */
@Composable
fun DotRule(modifier: Modifier = Modifier, color: Color = Ink.Black) {
    Canvas(modifier.fillMaxWidth().height(4.dp)) {
        val r = size.height / 2f
        val step = r * 3.2f
        var x = r
        while (x <= size.width - r) {
            drawCircle(color, radius = r * 0.8f, center = Offset(x, r))
            x += step
        }
    }
}

/** Faint dot grid behind content, like Nothing's backgrounds. */
fun Modifier.dotGrid(color: Color, spacing: Dp = 14.dp, radius: Dp = 1.dp): Modifier = drawBehind {
    val step = spacing.toPx()
    val r = radius.toPx()
    var y = step / 2
    while (y < size.height) {
        var x = step / 2
        while (x < size.width) {
            drawCircle(color, r, Offset(x, y))
            x += step
        }
        y += step
    }
}

/** Uppercase mono section label sitting under a dotted rule. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Box(modifier.fillMaxWidth().padding(top = 28.dp)) {
        DotRule()
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text.uppercase(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
    }
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    color: Color = Ink.Black,
    enabled: Boolean = true,
) {
    val content = if (!filled) color else if (color == Ink.Accent) Color.White else Ink.OnInk
    Box(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .then(
                if (filled) Modifier.background(if (enabled) color else Ink.LightGrey)
                else Modifier.border(1.5.dp, color, RoundedCornerShape(26.dp)),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.uppercase(), color = content, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun fqSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = Ink.Accent,
    checkedBorderColor = Ink.Accent,
    uncheckedThumbColor = Ink.Black,
    uncheckedTrackColor = Color.Transparent,
    uncheckedBorderColor = Ink.Black,
)

@Composable
fun fqFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Ink.Accent,
    unfocusedBorderColor = Ink.Black,
    focusedLabelColor = Ink.Accent,
    unfocusedLabelColor = Ink.Grey,
    cursorColor = Ink.Accent,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
)

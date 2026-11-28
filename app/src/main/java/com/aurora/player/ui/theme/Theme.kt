package com.aurora.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.aurora.player.R

val Inter = FontFamily(
    Font(R.font.inter_400, FontWeight.Normal),
    Font(R.font.inter_500, FontWeight.Medium),
    Font(R.font.inter_600, FontWeight.SemiBold),
    Font(R.font.inter_700, FontWeight.Bold),
    Font(R.font.inter_800, FontWeight.ExtraBold),
    Font(R.font.inter_900, FontWeight.Black),
)

val Mono = FontFamily(
    Font(R.font.jetbrains_mono_400, FontWeight.Normal),
    Font(R.font.jetbrains_mono_500, FontWeight.Medium),
)

/** Arabic faces (each also contains Latin, so mixed lines stay consistent). */
val Cairo = FontFamily(
    Font(R.font.cairo_500, FontWeight.Normal),
    Font(R.font.cairo_500, FontWeight.Medium),
    Font(R.font.cairo_700, FontWeight.SemiBold),
    Font(R.font.cairo_700, FontWeight.Bold),
    Font(R.font.cairo_800, FontWeight.ExtraBold),
    Font(R.font.cairo_900, FontWeight.Black),
)
val Amiri = FontFamily(Font(R.font.amiri_700, FontWeight.Bold), Font(R.font.amiri_700, FontWeight.Normal))
val Ruqaa = FontFamily(Font(R.font.aref_ruqaa_700, FontWeight.Bold), Font(R.font.aref_ruqaa_700, FontWeight.Normal))

fun hasArabic(text: String?): Boolean = text != null && text.any {
    val c = it.code
    c in 0x0600..0x06FF || c in 0x0750..0x077F || c in 0x08A0..0x08FF || c in 0xFB50..0xFDFF || c in 0xFE70..0xFEFF
}

/** Same style, but with a proper Arabic typeface when the text contains Arabic. */
fun TextStyle.forText(text: String?): TextStyle {
    if (!hasArabic(text)) return this
    val family = when (fontFamily) {
        FontFamily.Serif -> Amiri
        FontFamily.Cursive -> Ruqaa
        else -> Cairo
    }
    return copy(
        fontFamily = family,
        // Cairo's letters sit a little smaller and taller than Inter's
        fontSize = if (fontSize.isSp) fontSize * 1.04f else fontSize,
        lineHeight = if (lineHeight.isSp) lineHeight * 1.18f else lineHeight,
        letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified,
    )
}

object Palette {
    val Background = Color(0xFF0C0A0B)
    val Surface = Color(0xFF161314)
    val Card = Color(0xFF151515)
    val TextPrimary = Color(0xFFF7F3F0)
    val TextSecondary = Color(0x99F7F3F0)
    val TextTertiary = Color(0x59F7F3F0)
    val Glass = Color(0x33FFFFFF)
    val GlassStroke = Color(0x1FFFFFFF)
    val Accent = Color(0xFFFF5A36)
    val Cream = Color(0xFFF3E4C8)
}

private val typography = Typography(
    displayLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, letterSpacing = (-0.03).em, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, letterSpacing = (-0.025).em, lineHeight = 33.sp),
    titleLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.015).em),
    titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, letterSpacing = (-0.01).em),
    bodyLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 17.sp),
    bodyMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp),
    labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp),
    labelMedium = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.08.em),
    labelSmall = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Normal, fontSize = 12.sp, letterSpacing = 0.12.em),
)

@Composable
fun AuroraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Palette.Background,
            surface = Palette.Surface,
            primary = Palette.TextPrimary,
            onPrimary = Palette.Background,
            onBackground = Palette.TextPrimary,
            onSurface = Palette.TextPrimary,
        ),
        typography = typography,
        content = content,
    )
}

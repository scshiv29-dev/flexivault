package com.shivamchaudhary.flexiauth.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.shivamchaudhary.flexiauth.R

/** Colours, type and icons of the app; same values as lib/theme.tsx. */
@Immutable
class Palette(
    val isDark: Boolean,
    val background: Color, val backgroundAlt: Color, val card: Color, val cardAlt: Color, val cardStrong: Color,
    val text: Color, val textMuted: Color, val textFaint: Color, val border: Color, val borderStrong: Color,
    val accent: Color, val accentInk: Color, val accentSoft: Color, val accentFaint: Color,
    val danger: Color, val dangerSoft: Color, val warning: Color, val warningSoft: Color, val info: Color, val infoSoft: Color,
    val overlay: Color, val tabBar: Color, val gradientTop: Color, val auditTop: Color,
    val tiles: List<Pair<Color, Color>>,
)

private fun rgb(value: Long) = Color(0xFF000000 or value)

val LightPalette = Palette(
    isDark = false,
    background = rgb(0xF6F8F4), backgroundAlt = rgb(0xEEF2EC), card = rgb(0xFFFFFF), cardAlt = rgb(0xF0F4EF), cardStrong = rgb(0xE5EBE4),
    text = rgb(0x0C1411), textMuted = rgb(0x5E6D67), textFaint = rgb(0x93A09B), border = rgb(0xE1E7DF), borderStrong = rgb(0xCBD6CE),
    accent = rgb(0x0E9F76), accentInk = rgb(0xFFFFFF), accentSoft = rgb(0xD9F5E9), accentFaint = rgb(0xECFBF4),
    danger = rgb(0xCF3F3F), dangerSoft = rgb(0xFBE6E4), warning = rgb(0xA86A10), warningSoft = rgb(0xFCF0D7),
    info = rgb(0x2E64D8), infoSoft = rgb(0xE4EBFC),
    overlay = Color(8, 16, 12).copy(alpha = .48f), tabBar = Color.White.copy(alpha = .94f),
    gradientTop = rgb(0xE3FBF0), auditTop = rgb(0xE0F9EF),
    tiles = listOf(
        rgb(0xDDF6EC) to rgb(0x0B8563), rgb(0xE5E9FC) to rgb(0x3E4DB3), rgb(0xFCEBDD) to rgb(0xA85A19), rgb(0xFBE2EA) to rgb(0xB0325B),
        rgb(0xE1EFFC) to rgb(0x2668A7), rgb(0xF1E6FD) to rgb(0x6F3FB5), rgb(0xFBF4D4) to rgb(0x8A6C0C), rgb(0xE3F4F8) to rgb(0x1F7486),
    ),
)

val DarkPalette = Palette(
    isDark = true,
    background = rgb(0x070C0A), backgroundAlt = rgb(0x0B1210), card = rgb(0x0F1714), cardAlt = rgb(0x15201C), cardStrong = rgb(0x1C2924),
    text = rgb(0xECF5F0), textMuted = rgb(0x93A69E), textFaint = rgb(0x5E7169), border = rgb(0x1E2B26), borderStrong = rgb(0x2C3D36),
    accent = rgb(0x3FE0B0), accentInk = rgb(0x03231A), accentSoft = rgb(0x10342A), accentFaint = rgb(0x0C211B),
    danger = rgb(0xFF7D7D), dangerSoft = rgb(0x361B1B), warning = rgb(0xF0B45A), warningSoft = rgb(0x332711),
    info = rgb(0x83A9FF), infoSoft = rgb(0x17233F),
    overlay = Color.Black.copy(alpha = .62f), tabBar = Color(12, 19, 16).copy(alpha = .95f),
    gradientTop = rgb(0x0D2A22), auditTop = rgb(0x103128),
    tiles = listOf(
        Color(63, 224, 176).copy(.13f) to rgb(0x5FE9C1), Color(131, 169, 255).copy(.14f) to rgb(0x9DBAFF),
        Color(240, 180, 90).copy(.14f) to rgb(0xF3C57F), Color(255, 125, 125).copy(.13f) to rgb(0xFF9B9B),
        Color(94, 200, 214).copy(.14f) to rgb(0x8ADCE7), Color(196, 154, 255).copy(.14f) to rgb(0xCBA6FF),
        Color(214, 199, 118).copy(.14f) to rgb(0xDED08A), Color(125, 190, 255).copy(.13f) to rgb(0xA2CEFF),
    ),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

val Sans = FontFamily(
    Font(R.font.space_grotesk_regular, FontWeight.Normal),
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
    Font(R.font.space_grotesk_bold, FontWeight.Bold),
)
val Display = FontFamily(Font(R.font.instrument_serif))
val Mono = FontFamily(Font(R.font.space_mono))
val FeatherFont = FontFamily(Font(R.font.feather))

private fun style(family: FontFamily, weight: FontWeight, size: Int, line: Int, tracking: TextUnit = 0.sp) =
    TextStyle(fontFamily = family, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking)

enum class Type(val style: TextStyle, val muted: Boolean = false, val upper: Boolean = false) {
    Display(style(com.shivamchaudhary.flexiauth.ui.Display, FontWeight.Normal, 46, 48, (-.5).sp)),
    DisplaySmall(style(com.shivamchaudhary.flexiauth.ui.Display, FontWeight.Normal, 34, 38, (-.2).sp)),
    H1(style(Sans, FontWeight.Bold, 26, 32, (-.5).sp)),
    H2(style(Sans, FontWeight.Bold, 20, 26, (-.25).sp)),
    H3(style(Sans, FontWeight.Medium, 16, 22)),
    Body(style(Sans, FontWeight.Normal, 15, 22)),
    Strong(style(Sans, FontWeight.Medium, 15, 22)),
    Small(style(Sans, FontWeight.Normal, 13, 19), muted = true),
    Caption(style(Sans, FontWeight.Medium, 11, 15, .8.sp), muted = true, upper = true),
    Label(style(Sans, FontWeight.Medium, 12, 16, .2.sp), muted = true),
    Button(style(Sans, FontWeight.Bold, 15, 20, .1.sp)),
    Code(style(Mono, FontWeight.Normal, 15, 22, .2.sp)),
}

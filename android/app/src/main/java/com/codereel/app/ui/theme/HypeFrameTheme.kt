package com.codereel.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class HypeThemeMode(val id: String, val label: String) {
    LIGHT("light", "Mist Terang"),
    NILA("nila", "Sage Glass (Utama)"),
    ARANG("arang", "Pine Gelap"),
    HITAM("hitam", "Slate OLED");

    companion object {
        fun fromId(id: String): HypeThemeMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: NILA
    }
}

object CodeReelSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}

object CodeReelRadius {
    val small = 14.dp
    val medium = 20.dp
    val card = 26.dp
    val hero = 28.dp
    val pill = 999.dp
}

/**
 * Centralized Frosted Sage-Pine Glassmorphism Design System for CodeReel.
 * Preserves legacy token names for full compatibility while adding rich glassmorphism tokens.
 */
data class HypePalette(
    val isDark: Boolean,
    val latar: Color,
    val permukaan: Color,
    val permukaan2: Color,
    val permukaan3: Color,
    val garis: Color,
    val teks: Color,
    val redup: Color,
    val panggung: Color,
    val kepala: Color,
    val kuning: Color,
    val kuningTua: Color,
    val tinta: Color,
    val biru: Color,
    val hijau: Color,
    val bahaya: Color,
    val klip: Color,
    val ubinKuningBg: Color,
    val ubinKuningFg: Color,
    val ubinBiruBg: Color,
    val ubinBiruFg: Color,
    val ubinHijauBg: Color,
    val ubinHijauFg: Color,
    val ubinKoralBg: Color,
    val ubinKoralFg: Color,
    val ubinAbuBg: Color,
    val ubinAbuFg: Color,
    // Frosted Sage Glass extended tokens
    val meshTopLeft: Color,
    val meshCenter: Color,
    val meshBottom: Color,
    val meshBloom: Color,
    val meshBloomSoft: Color,
    val onAtmosphere: Color,
    val onAtmosphereMuted: Color,
    val glassCardStart: Color,
    val glassCardEnd: Color,
    val glassCardBorder: Color,
    val glassPillStart: Color,
    val glassPillEnd: Color,
    val glassPillBorder: Color,
    val glassCircleBg: Color,
    val glassCircleBorder: Color,
    val pineDeep: Color,
    val pineSurface: Color,
    val pineInk: Color,
    val pineMuted: Color,
    val accentWarm: Color,
    val accentWarmTrack: Color,
    val statusPillBg: Color,
    val statusPillFg: Color,
    val navCapsuleBg: Color,
    val navButtonBg: Color,
    val navButtonFg: Color
)

/**
 * Signature Reference Theme — Frosted Sage-Pine Glassmorphism.
 * Matches the reference's deep sage-pine atmospheric mesh, milky translucent cards,
 * crisp frosted hairline borders, deep pine floating nav capsule, and warm amber micro-accents.
 */
private val SageGlassPalette = HypePalette(
    isDark = true,
    latar = Color(0xFF334B48),
    permukaan = Color(0xFFD7E2DF),
    permukaan2 = Color(0xFFC5D3CF),
    permukaan3 = Color(0xFFB3C4C0),
    garis = Color(0x78FFFFFF),
    teks = Color(0xFF0E2928),
    redup = Color(0xFF475E5B),
    panggung = Color(0xFF0C2221),
    kepala = Color(0xFF283E3B),
    kuning = Color(0xFFF39C38),
    kuningTua = Color(0xFFD97706),
    tinta = Color(0xFF092625),
    biru = Color(0xFF2B6F6C),
    hijau = Color(0xFF1F7A63),
    bahaya = Color(0xFFD64545),
    klip = Color(0xFF2F8885),
    ubinKuningBg = Color(0x33F59E0B),
    ubinKuningFg = Color(0xFFD97706),
    ubinBiruBg = Color(0x220E2928),
    ubinBiruFg = Color(0xFF0E2928),
    ubinHijauBg = Color(0x281F7A63),
    ubinHijauFg = Color(0xFF125A48),
    ubinKoralBg = Color(0x2CF27D3D),
    ubinKoralFg = Color(0xFFC85319),
    ubinAbuBg = Color(0x240E2928),
    ubinAbuFg = Color(0xFF2B4341),
    // Extended glass tokens
    meshTopLeft = Color(0xFF354F4C),
    meshCenter = Color(0xFF4F6965),
    meshBottom = Color(0xFF2B423F),
    meshBloom = Color(0xFFDCE5E2),
    meshBloomSoft = Color(0xFF9EB3AE),
    onAtmosphere = Color(0xFFFFFFFF),
    onAtmosphereMuted = Color(0xFFD8E4E1),
    glassCardStart = Color(0xE8EAF0EE),
    glassCardEnd = Color(0xCCC4D2CE),
    glassCardBorder = Color(0x9EFFFFFF),
    glassPillStart = Color(0x66EEF3F1),
    glassPillEnd = Color(0x42B5C7C3),
    glassPillBorder = Color(0x73FFFFFF),
    glassCircleBg = Color(0x36FFFFFF),
    glassCircleBorder = Color(0x6BFFFFFF),
    pineDeep = Color(0xFF092726),
    pineSurface = Color(0xFF153836),
    pineInk = Color(0xFF0E2928),
    pineMuted = Color(0xFF4B625F),
    accentWarm = Color(0xFFF39237),
    accentWarmTrack = Color(0x38F39237),
    statusPillBg = Color(0xFF1A3C3A),
    statusPillFg = Color(0xFFFFFFFF),
    navCapsuleBg = Color(0xFF092726),
    navButtonBg = Color(0xFFFFFFFF),
    navButtonFg = Color(0xFF092726)
)

private val MistLightPalette = SageGlassPalette.copy(
    isDark = false,
    latar = Color(0xFFCAD7D4),
    permukaan = Color(0xF0F5F8F7),
    permukaan2 = Color(0xFFE3ECEA),
    permukaan3 = Color(0xFFD2E0DC),
    garis = Color(0xA6FFFFFF),
    meshTopLeft = Color(0xFFB4C6C2),
    meshCenter = Color(0xFFD2DFDC),
    meshBottom = Color(0xFFA6BAB5),
    meshBloom = Color(0xFFF6FAF9),
    meshBloomSoft = Color(0xFFDAE5E2),
    onAtmosphere = Color(0xFF0B2726),
    onAtmosphereMuted = Color(0xFF395451),
    glassCardStart = Color(0xF5FFFFFF),
    glassCardEnd = Color(0xDDE0EAE7),
    glassCardBorder = Color(0xCCFFFFFF),
    glassPillStart = Color(0xAAFFFFFF),
    glassPillEnd = Color(0x7AD9E5E2),
    glassPillBorder = Color(0xB3FFFFFF),
    glassCircleBg = Color(0x8CFFFFFF),
    glassCircleBorder = Color(0xCCFFFFFF)
)

private val DeepPinePalette = SageGlassPalette.copy(
    isDark = true,
    latar = Color(0xFF192927),
    permukaan = Color(0xFF243A37),
    permukaan2 = Color(0xFF2D4744),
    permukaan3 = Color(0xFF365451),
    garis = Color(0x45D5E6E2),
    teks = Color(0xFFF2F7F6),
    redup = Color(0xFFB2C7C3),
    kepala = Color(0xFF162523),
    meshTopLeft = Color(0xFF162624),
    meshCenter = Color(0xFF263E3B),
    meshBottom = Color(0xFF111E1D),
    meshBloom = Color(0xFF5D7B76),
    meshBloomSoft = Color(0xFF35514D),
    onAtmosphere = Color(0xFFF5FAF9),
    onAtmosphereMuted = Color(0xFFB6CBC7),
    glassCardStart = Color(0xCC2C4643),
    glassCardEnd = Color(0xBA1E3330),
    glassCardBorder = Color(0x4AFFFFFF),
    glassPillStart = Color(0x523B5854),
    glassPillEnd = Color(0x38203633),
    glassPillBorder = Color(0x45FFFFFF),
    pineInk = Color(0xFFF3F8F7),
    pineMuted = Color(0xFFB0C5C1),
    statusPillBg = Color(0xFF0B2726),
    statusPillFg = Color(0xFFE7F2F0)
)

private val SlateOledPalette = DeepPinePalette.copy(
    latar = Color(0xFF0A1110),
    permukaan = Color(0xFF141E1D),
    permukaan2 = Color(0xFF1B2827),
    permukaan3 = Color(0xFF243433),
    panggung = Color(0xFF040808),
    kepala = Color(0xFF0B1312),
    meshTopLeft = Color(0xFF091010),
    meshCenter = Color(0xFF142422),
    meshBottom = Color(0xFF060B0B),
    meshBloom = Color(0xFF355450),
    meshBloomSoft = Color(0xFF1A2F2C),
    glassCardStart = Color(0xD91A2826),
    glassCardEnd = Color(0xCC101A19),
    glassCardBorder = Color(0x3DFFFFFF)
)

val LocalHypePalette = staticCompositionLocalOf { SageGlassPalette }

private val HypeTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 23.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp)
)

private val HypeShapes = Shapes(
    small = RoundedCornerShape(CodeReelRadius.small),
    medium = RoundedCornerShape(CodeReelRadius.medium),
    large = RoundedCornerShape(CodeReelRadius.card),
    extraLarge = RoundedCornerShape(CodeReelRadius.hero)
)

@Composable
fun HypeFrameTheme(
    mode: HypeThemeMode = HypeThemeMode.NILA,
    content: @Composable () -> Unit
) {
    val palette = when (mode) {
        HypeThemeMode.LIGHT -> MistLightPalette
        HypeThemeMode.NILA -> SageGlassPalette
        HypeThemeMode.ARANG -> DeepPinePalette
        HypeThemeMode.HITAM -> SlateOledPalette
    }

    val colorScheme = if (palette.isDark && mode != HypeThemeMode.NILA) {
        darkColorScheme(
            primary = palette.accentWarm,
            onPrimary = palette.pineDeep,
            secondary = palette.biru,
            onSecondary = Color.White,
            tertiary = palette.klip,
            background = palette.latar,
            onBackground = palette.onAtmosphere,
            surface = palette.permukaan,
            onSurface = palette.pineInk,
            surfaceVariant = palette.permukaan2,
            onSurfaceVariant = palette.pineMuted,
            outline = palette.garis,
            error = palette.bahaya
        )
    } else {
        lightColorScheme(
            primary = palette.pineDeep,
            onPrimary = Color.White,
            secondary = palette.accentWarm,
            onSecondary = Color.White,
            tertiary = palette.klip,
            background = palette.latar,
            onBackground = palette.onAtmosphere,
            surface = palette.permukaan,
            onSurface = palette.pineInk,
            surfaceVariant = palette.permukaan2,
            onSurfaceVariant = palette.pineMuted,
            outline = palette.garis,
            error = palette.bahaya
        )
    }

    CompositionLocalProvider(LocalHypePalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = HypeTypography,
            shapes = HypeShapes,
            content = content
        )
    }
}

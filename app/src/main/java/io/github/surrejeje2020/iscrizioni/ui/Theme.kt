package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import io.github.surrejeje2020.iscrizioni.R

/**
 * Tema "Yaru Evening": i colori di Ubuntu (Yaru) e il font Ubuntu Sans.
 * Chiaro o scuro secondo l'impostazione del telefono.
 */
object Yaru {
    val Orange = Color(0xFFE95420)
    val Aubergine = Color(0xFF77216F)
}

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) =
    Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val UbuntuSans = FontFamily(listOf(400, 500, 600, 700, 800).map { variable(R.font.ubuntu_sans, it) })
val UbuntuSansMono = FontFamily(listOf(400, 500, 700).map { variable(R.font.ubuntu_sans_mono, it) })

private val DarkColors = darkColorScheme(
    primary = Yaru.Orange, onPrimary = Color.White,
    primaryContainer = Color(0xFF5A2A17), onPrimaryContainer = Color(0xFFFFDBCF),
    secondary = Color(0xFFE2A3D8), onSecondary = Color(0xFF3B0A36),
    secondaryContainer = Yaru.Aubergine, onSecondaryContainer = Color.White,
    tertiary = Color(0xFFF37D4E), onTertiary = Color(0xFF2A1000),
    background = Color(0xFF242424), onBackground = Color(0xFFF2F0EE),
    surface = Color(0xFF242424), onSurface = Color(0xFFF2F0EE),
    surfaceVariant = Color(0xFF2F2F2F), onSurfaceVariant = Color(0xFFABA7A3),
    surfaceContainerLowest = Color(0xFF1C1C1C), surfaceContainerLow = Color(0xFF282828),
    surfaceContainer = Color(0xFF2A2A2A), surfaceContainerHigh = Color(0xFF2F2F2F),
    surfaceContainerHighest = Color(0xFF383838),
    outline = Color(0xFF4A4542), outlineVariant = Color(0xFF3D3D3D),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFC7431A), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCF), onPrimaryContainer = Color(0xFF3A0B00),
    secondary = Yaru.Aubergine, onSecondary = Color.White,
    secondaryContainer = Yaru.Aubergine, onSecondaryContainer = Color.White,
    tertiary = Color(0xFFC7431A), onTertiary = Color.White,
    background = Color(0xFFFAFAFA), onBackground = Color(0xFF262626),
    surface = Color(0xFFFAFAFA), onSurface = Color(0xFF262626),
    surfaceVariant = Color(0xFFEFEDEA), onSurfaceVariant = Color(0xFF66615C),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6F5F3),
    surfaceContainer = Color(0xFFF2F0EE), surfaceContainerHigh = Color(0xFFEFEDEA),
    surfaceContainerHighest = Color(0xFFE8E5E2),
    outline = Color(0xFFD6D1CC), outlineVariant = Color(0xFFE2DDD8),
)

private fun Typography.withFont(): Typography {
    fun TextStyle.f(weight: FontWeight? = null) = copy(fontFamily = UbuntuSans, fontWeight = weight ?: fontWeight)
    return copy(
        displayLarge = displayLarge.f(FontWeight.ExtraBold), displayMedium = displayMedium.f(FontWeight.ExtraBold),
        displaySmall = displaySmall.f(FontWeight.ExtraBold),
        headlineLarge = headlineLarge.f(FontWeight.ExtraBold), headlineMedium = headlineMedium.f(FontWeight.ExtraBold),
        headlineSmall = headlineSmall.f(FontWeight.Bold),
        titleLarge = titleLarge.f(FontWeight.Bold), titleMedium = titleMedium.f(FontWeight.Bold),
        titleSmall = titleSmall.f(FontWeight.Bold),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(FontWeight.Bold), labelMedium = labelMedium.f(FontWeight.Medium),
        labelSmall = labelSmall.f(FontWeight.Medium),
    )
}

private val AppTypography = Typography().withFont()

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}

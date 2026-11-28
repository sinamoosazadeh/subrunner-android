package ir.subrunner.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat

private val Teal = Color(0xFF61D7C0)
private val TealDark = Color(0xFF0F3B34)
private val Blue = Color(0xFF4C8BF5)
private val Ink = Color(0xFF0B1116)
private val Surface = Color(0xFF121B22)
private val SurfaceHigh = Color(0xFF1B262F)
private val Danger = Color(0xFFFF6B6B)
private val Warn = Color(0xFFFFC46B)

private val DarkColors = darkColorScheme(
    primary = Teal,
    onPrimary = Color(0xFF04231F),
    primaryContainer = TealDark,
    onPrimaryContainer = Teal,
    secondary = Blue,
    onSecondary = Color.White,
    background = Ink,
    onBackground = Color(0xFFE6EEF3),
    surface = Surface,
    onSurface = Color(0xFFE6EEF3),
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = Color(0xFFB4C2CC),
    error = Danger,
    tertiary = Warn,
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0E7A6B),
    onPrimary = Color.White,
    secondary = Color(0xFF2E5FBF),
    background = Color(0xFFF6F8F9),
    onBackground = Color(0xFF101A20),
    surface = Color.White,
    onSurface = Color(0xFF101A20),
    surfaceVariant = Color(0xFFE6EDF1),
    onSurfaceVariant = Color(0xFF43535D),
    error = Color(0xFFB3261E),
    tertiary = Color(0xFF9A6A00),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun SubRunnerTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}

/** Applies the in-app language choice through per-app locales (Android 13+ and AppCompat). */
fun applyLanguageChoice(tag: String) {
    val locales = when (tag) {
        "fa" -> LocaleListCompat.forLanguageTags("fa")
        "en" -> LocaleListCompat.forLanguageTags("en")
        else -> LocaleListCompat.getEmptyLocaleList()
    }
    if (AppCompatDelegate.getApplicationLocales() != locales) {
        AppCompatDelegate.setApplicationLocales(locales)
    }
}

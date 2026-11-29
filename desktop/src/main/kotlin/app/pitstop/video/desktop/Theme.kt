package app.pitstop.video.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.SystemFont
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.pitstop.video.core.Settings
import app.pitstop.video.core.ThemeMode

// The phone's palette (app/.../ui/Theme.kt, which is Android-only): sakura pink over warm neutrals.
private val Pink = Color(0xFFD6336C)
private val PinkLight = Color(0xFFFF8FB5)
private val Night = Color(0xFF141217)

private val NightScheme = darkColorScheme(
    primary = PinkLight, onPrimary = Color(0xFF3B0A1E),
    primaryContainer = Color(0xFF5A1A33), onPrimaryContainer = Color(0xFFFFD9E3),
    secondary = Color(0xFFD5C2CA), onSecondary = Color(0xFF392C32),
    secondaryContainer = Color(0xFF3A3036), onSecondaryContainer = Color(0xFFF2DDE5),
    background = Night, onBackground = Color(0xFFECE6EA),
    surface = Night, onSurface = Color(0xFFECE6EA),
    surfaceVariant = Color(0xFF2A2529), onSurfaceVariant = Color(0xFFBDB3B9),
    surfaceContainerLowest = Color(0xFF0F0D11), surfaceContainerLow = Color(0xFF1A171B),
    surfaceContainer = Color(0xFF1F1B20), surfaceContainerHigh = Color(0xFF29252A),
    surfaceContainerHighest = Color(0xFF342F35),
    outline = Color(0xFF877D83), outlineVariant = Color(0xFF3D373C),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

private val DayScheme = lightColorScheme(
    primary = Pink, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E3), onPrimaryContainer = Color(0xFF3E0020),
    secondary = Color(0xFF6D5A62), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF5E3EA), onSecondaryContainer = Color(0xFF26181E),
    background = Color(0xFFFFFBFC), onBackground = Color(0xFF1F1A1D),
    surface = Color(0xFFFFFBFC), onSurface = Color(0xFF1F1A1D),
    surfaceVariant = Color(0xFFF2E6EA), onSurfaceVariant = Color(0xFF5E5359),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFCF3F6),
    surfaceContainer = Color(0xFFF8EDF1), surfaceContainerHigh = Color(0xFFF2E6EB),
    surfaceContainerHighest = Color(0xFFECE0E5),
    outline = Color(0xFF8F8187), outlineVariant = Color(0xFFE3D5DB),
)

private val Shapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp),
)

/**
 * One font for Latin and Chinese text. Without it Skia picks a fallback per character, so Chinese
 * mixes several fonts and weights in one line. Each system's own UI font for Simplified Chinese.
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val AppFont: FontFamily by lazy {
    val os = System.getProperty("os.name").lowercase()
    val name = when {
        os.contains("win") -> "Microsoft YaHei UI"
        os.contains("mac") -> "PingFang SC"
        else -> "Noto Sans CJK SC"
    }
    FontFamily(
        SystemFont(name, FontWeight.Light),
        SystemFont(name, FontWeight.Normal),
        SystemFont(name, FontWeight.Medium),
        SystemFont(name, FontWeight.SemiBold),
        SystemFont(name, FontWeight.Bold),
    )
}

private fun appTypography(): Typography {
    val b = Typography()
    fun TextStyle.f() = copy(fontFamily = AppFont)
    return Typography(
        displayLarge = b.displayLarge.f(), displayMedium = b.displayMedium.f(), displaySmall = b.displaySmall.f(),
        headlineLarge = b.headlineLarge.f(), headlineMedium = b.headlineMedium.f(), headlineSmall = b.headlineSmall.f(),
        titleLarge = b.titleLarge.f(), titleMedium = b.titleMedium.f(), titleSmall = b.titleSmall.f(),
        bodyLarge = b.bodyLarge.f(), bodyMedium = b.bodyMedium.f(), bodySmall = b.bodySmall.f(),
        labelLarge = b.labelLarge.f(), labelMedium = b.labelMedium.f(), labelSmall = b.labelSmall.f(),
    )
}

@Composable
fun DesktopTheme(content: @Composable () -> Unit) {
    val mode by Settings.themeMode.collectAsState()
    val dark = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(colorScheme = if (dark) NightScheme else DayScheme, shapes = Shapes, typography = remember { appTypography() }, content = content)
}

package app.liftbeats.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemeMode(val label: String) {
    DARK("Dark"), LIGHT("Light"), SYSTEM("System");

    companion object { fun named(name: String?) = entries.firstOrNull { it.name == name } ?: DARK }
}

/** The colour presets. Names are saved, so keep them stable. */
enum class Palette(
    val label: String,
    private val darkAccent: Color, private val darkBackground: Color, private val darkPanel: Color,
    private val lightAccent: Color, private val lightBackground: Color, private val lightPanel: Color,
) {
    MONO("Mono", Color.White, Color.Black, Color(0xFF1E1E1E), Color(0xFF111111), Color(0xFFF7F7F5), Color(0xFFE7E7E3)),
    VOLT("Volt", Color(0xFFD4FF3A), Color(0xFF0B0D06), Color(0xFF20250F), Color(0xFF4A6000), Color(0xFFF8FAEF), Color(0xFFE6EBCF)),
    OCEAN("Ocean", Color(0xFF5CD6FF), Color(0xFF050B12), Color(0xFF122434), Color(0xFF005F87), Color(0xFFF2F8FC), Color(0xFFD9E9F3)),
    SUNSET("Sunset", Color(0xFFFF9A5C), Color(0xFF120806), Color(0xFF321C16), Color(0xFF963900), Color(0xFFFEF6F1), Color(0xFFF6DFD2)),
    GRAPE("Grape", Color(0xFFC9A2FF), Color(0xFF0C0714), Color(0xFF261A3A), Color(0xFF653BA8), Color(0xFFF9F5FE), Color(0xFFE9DEF7));

    fun accent(dark: Boolean) = if (dark) darkAccent else lightAccent

    /** `error` doubles as the live-microphone and too-loud colour, the same in every preset. */
    fun scheme(dark: Boolean): ColorScheme = if (dark) darkColorScheme(
        primary = darkAccent, onPrimary = Color.Black, primaryContainer = darkPanel, onPrimaryContainer = darkAccent,
        secondary = darkAccent, onSecondary = Color.Black, secondaryContainer = darkPanel, onSecondaryContainer = darkAccent,
        background = darkBackground, onBackground = Color.White, surface = darkBackground, onSurface = Color.White,
        surfaceVariant = darkPanel, onSurfaceVariant = Color(0xFFBEBEBE), surfaceContainerHighest = darkPanel,
        surfaceContainerHigh = darkPanel, surfaceContainer = darkPanel, surfaceContainerLow = darkPanel,
        outline = Color(0xFF8A8A8A), outlineVariant = Color(0xFF4A4A4A), error = Color(0xFFFF5A52), onError = Color.Black,
    ) else lightColorScheme(
        primary = lightAccent, onPrimary = Color.White, primaryContainer = lightPanel, onPrimaryContainer = lightAccent,
        secondary = lightAccent, onSecondary = Color.White, secondaryContainer = lightPanel, onSecondaryContainer = lightAccent,
        background = lightBackground, onBackground = Color(0xFF141414), surface = lightBackground, onSurface = Color(0xFF141414),
        surfaceVariant = lightPanel, onSurfaceVariant = Color(0xFF494949), surfaceContainerHighest = lightPanel,
        surfaceContainerHigh = lightPanel, surfaceContainer = lightPanel, surfaceContainerLow = lightPanel,
        outline = Color(0xFF6B6B6B), outlineVariant = Color(0xFFB4B4B0), error = Color(0xFFB3201A), onError = Color.White,
    )

    companion object { fun named(name: String?) = entries.firstOrNull { it.name == name } ?: MONO }
}

private val LiftType = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    )
}

private val LiftShapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp))

/** Spacing steps, so screens line up with each other. */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 16.dp
    val l = 24.dp
    val screen = 20.dp
}

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun LiftTheme(mode: ThemeMode = ThemeMode.DARK, palette: Palette = Palette.MONO, content: @Composable () -> Unit) =
    MaterialTheme(palette.scheme(isDark(mode)), LiftShapes, LiftType, content)

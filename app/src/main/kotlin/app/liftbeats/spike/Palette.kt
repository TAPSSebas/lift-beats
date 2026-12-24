package app.liftbeats.spike

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/** The colour presets. Names are saved, so keep them stable. */
enum class Palette(val label: String, val accent: Color, private val background: Color, private val panel: Color) {
    MONO("Mono", Color.White, Color.Black, Color(0xFF242424)),
    VOLT("Volt", Color(0xFFD4FF3A), Color(0xFF0B0D06), Color(0xFF262B17)),
    OCEAN("Ocean", Color(0xFF5CD6FF), Color(0xFF050B12), Color(0xFF15283A)),
    SUNSET("Sunset", Color(0xFFFF9A5C), Color(0xFF120806), Color(0xFF39201A)),
    GRAPE("Grape", Color(0xFFC9A2FF), Color(0xFF0C0714), Color(0xFF2A1C40));

    val scheme: ColorScheme
        get() = darkColorScheme(
            primary = accent, onPrimary = Color.Black, secondaryContainer = panel, onSecondaryContainer = Color.White,
            background = background, surface = background, surfaceVariant = panel, surfaceContainerHighest = panel,
            onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Color(0xFFCCCCCC),
            outline = Color(0xFF8A8A8A), outlineVariant = Color(0xFF5E5E5E), error = ALERT,
        )

    companion object {
        /** Live microphone and too-loud warnings look the same in every preset. */
        val ALERT = Color(0xFFFF4B4B)
        fun named(name: String?) = entries.firstOrNull { it.name == name } ?: MONO
    }
}

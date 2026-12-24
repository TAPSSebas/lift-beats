package app.liftbeats.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class PanelLook { FILLED, OUTLINED, BLOCK }

/**
 * The look of the app apart from its colours: lettering, corners, panels, cover art and waves.
 * Any style works with any [Palette]. Names are saved, so keep them stable.
 */
enum class AppStyle(
    val label: String, val note: String, internal val font: FontFamily, internal val panel: PanelLook,
    internal val corner: Int, private val pillButtons: Boolean,
    /** Small headings in spaced capitals. */
    internal val capitals: Boolean = false,
) {
    DOTS("Dots", "Dot lettering and thin lines, inspired by Nothing", FontFamily.Default, PanelLook.OUTLINED, 20, true, capitals = true),
    SMOOTH("Smooth", "Big, bold and round", FontFamily.Default, PanelLook.FILLED, 28, true),
    STUDIO("Studio", "Like a music magazine, with vinyl covers", FontFamily.Serif, PanelLook.OUTLINED, 4, false),
    TERMINAL("Terminal", "An old computer that plays music", FontFamily.Monospace, PanelLook.FILLED, 0, false),
    ARCADE("Arcade", "Insert coin. Every cover is a little alien", FontFamily.Monospace, PanelLook.BLOCK, 0, false, capitals = true);

    val buttonShape get() = if (pillButtons) RoundedCornerShape(50) else RoundedCornerShape(corner.dp)

    internal val shapes: Shapes
        get() {
            fun r(part: Float) = RoundedCornerShape((corner * part).dp)
            return Shapes(extraSmall = r(0.3f), small = r(0.6f), medium = r(1f), large = r(1.3f), extraLarge = r(1.3f))
        }

    companion object { fun named(name: String?) = entries.firstOrNull { it.name == name } ?: DOTS }
}

val LocalAppStyle = staticCompositionLocalOf { AppStyle.DOTS }

internal fun Typography.with(font: FontFamily): Typography {
    fun TextStyle.f() = copy(fontFamily = font)
    return copy(
        displayLarge.f(), displayMedium.f(), displaySmall.f(), headlineLarge.f(), headlineMedium.f(), headlineSmall.f(),
        titleLarge.f(), titleMedium.f(), titleSmall.f(), bodyLarge.f(), bodyMedium.f(), bodySmall.f(),
        labelLarge.f(), labelMedium.f(), labelSmall.f(),
    )
}

/** Large lettering in the current style. Screen readers get the plain words. */
@Composable
fun StyledTitle(text: String, modifier: Modifier = Modifier, small: Boolean = false) {
    val color = MaterialTheme.colorScheme.onBackground
    val spoken = modifier.clearAndSetSemantics { contentDescription = text; heading() }
    val size = if (small) 20.sp else 36.sp
    when (LocalAppStyle.current) {
        AppStyle.DOTS -> DotText(text, modifier, if (small) 2.dp else 4.dp)
        AppStyle.ARCADE -> DotText(text, modifier, if (small) 2.dp else 4.dp, MaterialTheme.colorScheme.primary, square = true)
        AppStyle.SMOOTH -> Text(text, spoken, color, fontSize = size, fontWeight = FontWeight.Black, maxLines = 1)
        AppStyle.STUDIO -> Text(text, spoken, color, fontSize = size * 1.1f, fontFamily = FontFamily.Serif, maxLines = 1)
        AppStyle.TERMINAL -> Text(
            "> ${text.lowercase()}_", spoken, MaterialTheme.colorScheme.primary, fontSize = size * 0.8f,
            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1,
        )
    }
}

/** The background of every panel and bar. A [fill] replaces the style's own colour, for warnings. */
@Composable
fun StyledSurface(
    modifier: Modifier = Modifier, fill: Color? = null, contentColor: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable () -> Unit,
) {
    val style = LocalAppStyle.current
    val scheme = MaterialTheme.colorScheme
    val block = style.panel == PanelLook.BLOCK
    val shadow = if (!block) modifier else modifier.drawBehind {
        val d = BLOCK_SHADOW.toPx()
        drawRect(scheme.primary, Offset(d, d), size.copy(size.width - d, size.height - d))
    }.padding(end = BLOCK_SHADOW, bottom = BLOCK_SHADOW)
    Surface(
        shadow, MaterialTheme.shapes.medium,
        color = fill ?: if (style.panel == PanelLook.OUTLINED) scheme.background else scheme.surfaceVariant,
        contentColor = contentColor,
        border = when (style.panel) {
            PanelLook.FILLED -> null
            PanelLook.OUTLINED -> BorderStroke(1.dp, scheme.outlineVariant)
            PanelLook.BLOCK -> BorderStroke(2.dp, scheme.onBackground)
        },
        content = content,
    )
}

private val BLOCK_SHADOW = 5.dp

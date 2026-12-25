package app.liftbeats.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        StyledTitle(text)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val capitals = LocalAppStyle.current.capitals
    val type = MaterialTheme.typography.titleMedium
    Text(
        if (capitals) text.uppercase() else text,
        // Screen readers may spell out capitals, so they get the normal text.
        modifier.padding(top = Space.s).clearAndSetSemantics { this.text = AnnotatedString(text); heading() },
        style = if (capitals) type.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp, letterSpacing = 1.5.sp) else type,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A rounded surface that groups related controls. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = StyledSurface(modifier.fillMaxWidth()) {
    Column(Modifier.padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.s), content = content)
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, detail: String? = null) = Row(
    modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = buzzing(onChange)),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.width(Space.m))
    Switch(checked, null, colors = SwitchDefaults.colors(uncheckedTrackColor = MaterialTheme.colorScheme.background))
}

@Composable
fun InfoRow(title: String, value: String, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(vertical = Space.xs)) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) =
    Button(onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = LocalAppStyle.current.buttonShape) { ButtonContent(text, icon) }

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) =
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), shape = LocalAppStyle.current.buttonShape,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        ButtonContent(text, icon)
    }

@Composable
private fun ButtonContent(text: String, icon: ImageVector?) {
    if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(Space.s)) }
    Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A list row with optional art, two lines of text and a trailing slot. */
@Composable
fun MediaRow(
    title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null,
    art: (@Composable (Modifier) -> Unit)? = null, trailing: @Composable () -> Unit = {},
) = Row(
    modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = Space.s),
    verticalAlignment = Alignment.CenterVertically,
) {
    art?.invoke(Modifier.size(52.dp).clip(MaterialTheme.shapes.small))
    if (icon != null) Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small), Alignment.Center) {
        Icon(icon, null)
    }
    Column(Modifier.weight(1f).padding(horizontal = if (art == null && icon == null) 0.dp else Space.m)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    trailing()
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    val shown by animateColorAsState(color, label = "status")
    Box(modifier.size(10.dp).background(shown, CircleShape))
}

/** A slider for whole numbers, with its value in words above it. */
@Composable
fun LevelSlider(title: String, shown: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val buzz = LocalBuzz.current
    InfoRow(title, shown)
    Slider(
        value.toFloat(),
        {
            val next = it.roundToInt()
            if (next != value) { onChange(next); if (next == 0 || next == range.first || next == range.last) buzz(Buzz.TICK) }
        },
        Modifier.semantics { contentDescription = title; stateDescription = shown },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
    )
}

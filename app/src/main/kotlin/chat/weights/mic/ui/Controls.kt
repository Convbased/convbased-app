package chat.weights.mic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle

@Composable
fun Panel(backdrop: Backdrop, title: String, content: @Composable ColumnScope.() -> Unit) {
    Glass(backdrop, RoundedRectangle(Cbs.GlassRadius), Cbs.GlassTint, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = Cbs.sm, color = Cbs.Text200, modifier = Modifier.padding(bottom = 4.dp))
            content()
        }
    }
}

@Composable
fun MarkCard(
    backdrop: Backdrop, mark: @Composable () -> Unit, name: String, button: String?, act: () -> Unit, hint: String?,
    line: @Composable RowScope.() -> Unit,
) {
    Glass(backdrop, RoundedRectangle(Cbs.GlassRadius), Cbs.GlassTint, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                mark()
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(name, style = Cbs.sm.copy(fontWeight = FontWeight.Medium), color = Cbs.Text100, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, content = line)
                }
                button?.let { SecondaryButton(it, act) }
            }
            hint?.let { Text(it, style = Cbs.xs, color = Cbs.Text400, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}

@Composable
fun Field(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Cbs.sm, color = Cbs.Text400, modifier = Modifier.width(72.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
fun Input(
    value: String, onChange: (String) -> Unit, placeholder: String,
    invalid: Boolean = false, enabled: Boolean = true, secret: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val border = when {
        invalid -> Cbs.Red300.copy(alpha = 0.48f)
        !enabled -> Color.White.copy(alpha = 0.035f)
        focused -> Color.White.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.06f)
    }
    val fill = when {
        invalid -> Cbs.Red900.copy(alpha = 0.16f)
        !enabled -> Color.Black.copy(alpha = 0.12f)
        focused -> Color.Black.copy(alpha = 0.30f)
        else -> Color.Black.copy(alpha = 0.20f)
    }
    BasicTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        singleLine = true,
        textStyle = Cbs.sm.copy(color = Color.White.copy(alpha = if (enabled) 0.85f else 0.32f)),
        cursorBrush = SolidColor(Cbs.Text100),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = ImeAction.Done),
        // Avoid reopening the keyboard when the user returns to the app.
        keyboardActions = KeyboardActions { focus.clearFocus() },
        interactionSource = source,
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Cbs.Radius)).background(fill)
                    .border(1.dp, border, RoundedCornerShape(Cbs.Radius)).padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (value.isEmpty()) Text(placeholder, style = Cbs.sm, color = Color.White.copy(alpha = 0.25f))
                inner()
            }
        },
    )
}

@Composable
fun StopButton(backdrop: Backdrop, text: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill by animateColorAsState(Color.White.copy(alpha = if (pressed) 0.2f else 0.12f), tween(100))
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(100))
    Glass(
        backdrop, Capsule(), fill,
        Modifier.height(48.dp).clickable(source, indication = null, onClick = onClick),
        frost = Cbs.BarFrost,
        layerBlock = { scaleX = scale; scaleY = scale },
    ) {
        Text(
            text, style = Cbs.sm.copy(fontWeight = FontWeight.Medium), color = Cbs.Text100,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
        )
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier.height(36.dp).clip(Capsule())
            .border(1.dp, Color.White.copy(alpha = if (pressed) 0.24f else 0.14f), Capsule())
            .clickable(source, indication = null, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Cbs.sm.copy(fontWeight = FontWeight.Medium), color = if (pressed) Cbs.Text100 else Cbs.Text300)
    }
}

@Composable
fun <T> Segment(options: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) {
    val round = RoundedCornerShape(Cbs.Radius)
    Row(
        Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .border(1.dp, Color.White.copy(alpha = 0.035f), RoundedCornerShape(12.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (o in options) {
            val on = o == chosen
            Box(
                Modifier.weight(1f).height(32.dp).clip(round)
                    .background(Color.White.copy(alpha = if (on) 0.16f else 0f))
                    .border(1.dp, Color.White.copy(alpha = if (on) 0.12f else 0f), round)
                    .selectable(on, remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onChoose(o) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(o), style = Cbs.sm, color = Color.White.copy(alpha = if (on) 0.9f else 0.5f))
            }
        }
    }
}

@Composable
fun Credits(amount: Double, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(amount.toBigDecimal().stripTrailingZeros().toPlainString(), style = Cbs.xs.copy(fontFeatureSettings = "tnum"), color = color)
        Box(Modifier.padding(start = 3.dp)) { Dot(color, 9.dp) }
    }
}

@Composable
fun ErrorText(text: String) {
    Text(text, style = Cbs.xs, color = Cbs.Red300)
}

@Composable
fun LevelBar(db: Float, modifier: Modifier = Modifier) {
    val f = ((db + 60f) / 60f).coerceIn(0f, 1f)
    Box(modifier.height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Cbs.Primary100))
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Canvas(Modifier.size(size)) { drawCircle(color) }
}

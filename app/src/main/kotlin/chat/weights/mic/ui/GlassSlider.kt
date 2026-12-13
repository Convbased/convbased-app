package chat.weights.mic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private val Knob = DpSize(36.dp, 22.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSlider(
    backdrop: Backdrop, label: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float, onChange: (Float) -> Unit,
) {
    val state = remember(range, step) { SliderState(value, ((range.endInclusive - range.start) / step).roundToInt() - 1, range) }
    state.value = value
    val held by animateFloatAsState(if (state.isDragging) 1f else 0f, spring(0.5f, Spring.StiffnessMediumLow))
    val track = rememberLayerBackdrop()
    val under = rememberCombinedBackdrop(backdrop, rememberCanvasBackdrop { drawRect(Cbs.GlassTint) }, track)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Slider(
            state, onChange, Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = label },
            thumb = {
                val clear = held.coerceIn(0f, 1f)
                Box(
                    Modifier.size(Knob).drawBackdrop(
                        backdrop = under,
                        shape = { Capsule() },
                        effects = { lens(8.dp.toPx() * clear, 12.dp.toPx() * clear, chromaticAberration = true) },
                        highlight = { Highlight.Default.copy(alpha = clear) },
                        shadow = { Shadow(radius = 6.dp, color = Color.Black.copy(alpha = 0.2f)) },
                        innerShadow = { InnerShadow(radius = 6.dp * clear, alpha = clear) },
                        layerBlock = { scaleX = 1f + 0.35f * held; scaleY = 1f + 0.35f * held },
                        onDrawSurface = { drawRect(Color.White.copy(alpha = 1f - clear)) },
                    ),
                )
            },
            track = {
                // Extend the track under both ends of the thumb.
                Canvas(
                    Modifier.layout { m, c ->
                        val knob = Knob.width.roundToPx()
                        val p = m.measure(Constraints.fixed(c.maxWidth + knob, 6.dp.roundToPx()))
                        layout(c.maxWidth, p.height) { p.place(-knob / 2, 0) }
                    }.layerBackdrop(track),
                ) {
                    val knob = Knob.width.toPx()
                    fun x(at: Float) = knob / 2 + at * (size.width - knob)
                    val round = CornerRadius(size.height / 2)
                    val to = x(state.coercedValueAsFraction)
                    val from = if (range.start < 0) x(-range.start / (range.endInclusive - range.start)) else 0f
                    drawRoundRect(Color.White.copy(alpha = 0.12f), cornerRadius = round)
                    drawRoundRect(Cbs.Primary100, Offset(min(from, to), 0f), Size(abs(to - from), size.height), round)
                }
            },
        )
    }
}

@Composable
fun GlassSwitch(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val at by animateFloatAsState(if (on) 1f else 0f, spring(0.6f, Spring.StiffnessMediumLow))
    val fill by animateColorAsState(if (on) Cbs.Primary100 else Color.White.copy(alpha = 0.12f), tween(100))
    Box(
        Modifier.size(56.dp, 28.dp).background(fill, Capsule())
            .toggleable(on, remember { MutableInteractionSource() }, indication = null, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label }.padding(3.dp),
    ) {
        Box(Modifier.offset(x = lerp(0.dp, 50.dp - 32.dp, at)).size(32.dp, 22.dp).background(Color.White, Capsule()))
    }
}

package chat.weights.mic.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

/** Blur is available from Android 12 and refraction from Android 13. */
@Composable
fun Glass(
    backdrop: Backdrop,
    shape: Shape,
    tint: Color,
    modifier: Modifier = Modifier,
    frost: Dp = 12.dp,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(frost.toPx())
                lens(16.dp.toPx(), 32.dp.toPx())
            },
            layerBlock = layerBlock,
            onDrawSurface = { drawRect(tint) },
        ),
        content = content,
    )
}

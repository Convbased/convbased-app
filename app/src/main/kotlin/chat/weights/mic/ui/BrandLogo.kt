package chat.weights.mic.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

fun DrawScope.brandMark(color: Color, height: Float, at: Offset) {
    val k = height / 65f
    drawPath(Path().apply {
        moveTo(at.x + 37.59f * k, at.y + 0.25f * k)
        lineTo(at.x + 74.54f * k, at.y + 64.25f * k)
        lineTo(at.x + 0.64f * k, at.y + 64.25f * k)
        close()
    }, color)
}

@Composable
fun BrandLogo(product: String, modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition("pulse")
    val ease = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)
    val a1 by pulse.animateFloat(1f, 0.5f, infiniteRepeatable(tween(1000, easing = ease), RepeatMode.Reverse), "a1")
    val a2 by pulse.animateFloat(1f, 0.5f, infiniteRepeatable(tween(1000, easing = ease), RepeatMode.Reverse, StartOffset(300)), "a2")
    Layout(
        content = {
            Canvas(Modifier.size(40.dp, 30.dp)) {
                val u = 1.dp.toPx()
                brandMark(Cbs.Accent100, size.height, Offset.Zero)
                fun bar(cx: Float, cy: Float, half: Float, deg: Float, alpha: Float) {
                    val r = Math.toRadians(deg.toDouble())
                    val dx = half * sin(r).toFloat() * u
                    val dy = half * cos(r).toFloat() * u
                    drawLine(Cbs.Accent100.copy(alpha = alpha), Offset(cx * u - dx, cy * u - dy), Offset(cx * u + dx, cy * u + dy), 2 * u, StrokeCap.Round)
                }
                bar(31.6f, 15.4f, 13f, 30f, a1)
                bar(36.6f, 13.4f, 6f, 29f, a2)
            }
            Text(
                "Convbased",
                style = TextStyle(fontFamily = Cbs.Wordmark, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = (-0.48).sp),
                color = Cbs.Primary100,
            )
            Text(product, style = TextStyle(fontFamily = Cbs.Wordmark, fontWeight = FontWeight.Bold, fontSize = 14.sp), color = Cbs.Accent200)
        },
        modifier = modifier,
    ) { (mark, wordmark, name), _ ->
        val m = mark.measure(Constraints())
        val w = wordmark.measure(Constraints())
        val n = name.measure(Constraints())
        // Align the two text baselines along the right slope of the mark.
        val wx = 42.6.dp.roundToPx()
        val wEnd = wx + w.width
        val nEnd = wEnd + ((31.7f - 14.9f) * tan(PI / 6).toFloat()).dp.roundToPx()
        layout(maxOf(wEnd, nEnd), 30.dp.roundToPx()) {
            m.place(0, 0)
            w.place(wx, (14.9.dp.toPx() - w[FirstBaseline]).roundToInt())
            n.place(nEnd - n.width, (31.7.dp.toPx() - n[FirstBaseline]).roundToInt())
        }
    }
}

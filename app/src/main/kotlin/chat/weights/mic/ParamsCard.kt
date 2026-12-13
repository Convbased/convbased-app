package chat.weights.mic

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import chat.weights.mic.cloud.Device
import chat.weights.mic.ui.Cbs
import chat.weights.mic.ui.ErrorText
import chat.weights.mic.ui.GlassSlider
import chat.weights.mic.ui.GlassSwitch
import chat.weights.mic.ui.Panel
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToInt

private class Param(val key: String, val label: String, val min: Double, val max: Double, val decimals: Int, val default: Double) {
    val step = 10.0.pow(-decimals)

    // Quantize to the same precision used for display.
    fun fit(v: Double): Double = (v.coerceIn(min, max) / step).roundToInt() / 10.0.pow(decimals)

    fun text(v: Double): String = (if (min < 0 && v > 0) "+" else "") + "%.${decimals}f".format(v)
}

private val PARAMS = listOf(
    Param("pitch", "音调", -16.0, 16.0, 0, 12.0),
    Param("formant", "共振峰", -1.2, 1.2, 1, 0.0),
    Param("rms_mix_rate", "音量包络", 0.0, 1.0, 2, 0.3),
    Param("protect", "辅音保护", 0.0, 0.5, 2, 0.5),
)
private const val AUTOTUNE = "f0_autotune"
private val STRENGTH = Param("f0_autotune_strength", "修音强度", 0.0, 1.0, 2, 1.0)

private const val REST_MS = 300L
private const val ERROR_MS = 5000L

@Composable
fun ParamsCard(backdrop: Backdrop, device: Device, state: Device.State) {
    val saved = remember(state.profile.preferences) { JSONObject(state.profile.preferences) }
    var draft by remember(device) { mutableStateOf(emptyMap<String, Any>()) }
    var error by remember(device) { mutableStateOf("") }
    LaunchedEffect(draft) {
        val sent = draft
        if (sent.isEmpty()) {
            delay(ERROR_MS)
            error = ""
            return@LaunchedEffect
        }
        delay(REST_MS)
        error = failure { device.adjust(sent) }
        // Keep edits made while this request was in flight.
        draft = draft.filter { (k, v) -> sent[k] != v }
    }

    @Composable
    fun row(p: Param) {
        val value = draft[p.key] as Double? ?: saved.optDouble(p.key, p.default)
        val advised = state.model?.recommended?.optDouble(p.key)?.takeUnless(Double::isNaN)?.let(p::fit)
        Column {
            Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.label, style = Cbs.sm, color = Cbs.Text200)
                if (advised != null && advised != value) Advice("推荐 ${p.text(advised)}") { draft = draft + (p.key to advised) }
                Spacer(Modifier.weight(1f))
                Text(p.text(value), style = Cbs.sm.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = Cbs.Primary200)
            }
            GlassSlider(backdrop, p.label, value.toFloat(), p.min.toFloat()..p.max.toFloat(), p.step.toFloat()) {
                draft = draft + (p.key to p.fit(it.toDouble()))
            }
        }
    }

    Panel(backdrop, "变声参数") {
        for (p in PARAMS) row(p)
        val tuned = draft[AUTOTUNE] as Boolean? ?: saved.optBoolean(AUTOTUNE)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("自动修音", style = Cbs.sm, color = Cbs.Text200, modifier = Modifier.weight(1f))
            GlassSwitch("自动修音", tuned) { draft = draft + (AUTOTUNE to it) }
        }
        AnimatedVisibility(tuned) { row(STRENGTH) }
        if (error.isNotEmpty()) ErrorText(error)
    }
}

@Composable
private fun Advice(text: String, onClick: () -> Unit) {
    val round = RoundedCornerShape(6.dp)
    Text(
        text, style = Cbs.xs, color = Cbs.Primary200,
        modifier = Modifier.padding(start = 8.dp).clip(round).background(Cbs.Primary100.copy(alpha = 0.1f))
            .border(1.dp, Cbs.Primary100.copy(alpha = 0.2f), round).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

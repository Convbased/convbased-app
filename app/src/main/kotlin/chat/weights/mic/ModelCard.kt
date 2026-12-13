package chat.weights.mic

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.weights.mic.cloud.Convbased
import chat.weights.mic.cloud.Device
import chat.weights.mic.ui.Cbs
import chat.weights.mic.ui.Cover
import chat.weights.mic.ui.Credits
import chat.weights.mic.ui.ErrorText
import chat.weights.mic.ui.Glass
import chat.weights.mic.ui.Input
import chat.weights.mic.ui.MarkCard
import chat.weights.mic.ui.SecondaryButton
import chat.weights.mic.ui.Segment
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.delay

@Composable
fun ModelCard(backdrop: Backdrop, state: Device.State, onChoose: () -> Unit) {
    val m = state.model
    MarkCard(
        backdrop, { Cover(m?.cover, 44.dp) }, m?.name ?: "声音模型", if (m == null) "选择" else "更换", onChoose,
        hint = if (m == null && state.profile.modelId != null) "之前选的模型不能用了，请重新选择" else null,
    ) {
        if (m == null) Text("未选择", style = Cbs.xs, color = Cbs.Text300)
        else {
            Text(m.owner, Modifier.weight(1f, fill = false).padding(end = 10.dp), Cbs.Text400, style = Cbs.xs, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Credits(m.price, Cbs.Text300)
        }
    }
}

@Composable
fun ModelSheet(backdrop: Backdrop, device: Device, open: Boolean, onClose: () -> Unit) {
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        )
    }
    AnimatedVisibility(
        open,
        enter = slideInVertically(spring(0.8f, Spring.StiffnessMediumLow)) { it },
        exit = slideOutVertically(spring(stiffness = Spring.StiffnessMedium)) { it },
    ) {
        val shape = RoundedCornerShape(topStart = Cbs.GlassRadius, topEnd = Cbs.GlassRadius)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            // Android 10 and 11 need a more opaque background because they lack blur.
            val tint = Cbs.Bg100.copy(alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.6f else 0.95f)
            Glass(
                backdrop, shape, tint,
                // The empty pointer input keeps touches on the sheet from reaching the scrim.
                Modifier.fillMaxWidth().fillMaxHeight(0.88f).background(Cbs.Bg100, shape).pointerInput(Unit) {},
                frost = 48.dp,
            ) {
                Box(Modifier.clip(shape)) { Picker(device, onClose) }
            }
        }
    }
}

private class Search(private val api: Convbased, private val scope: Convbased.Scope, private val keyword: String) {
    val models = mutableStateListOf<Convbased.Model>()
    var more by mutableStateOf(true)
    var error by mutableStateOf("")
    private var next: String? = null

    suspend fun load() {
        var page: Convbased.Page? = null
        error = failure { page = api.models(scope, keyword, next) }
        page?.let {
            models += it.models
            next = it.next
            more = next != null
        }
    }
}

@Composable
private fun Picker(device: Device, onClose: () -> Unit) {
    val chosen = remember { device.state.value?.profile?.modelId }
    var scope by remember { mutableStateOf(Convbased.Scope.PUBLIC) }
    var typed by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    LaunchedEffect(typed) { delay(250); keyword = typed.trim() }
    val search = remember(scope, keyword) { Search(device.api, scope, keyword) }
    var taking by remember { mutableStateOf<Convbased.Model?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(taking) {
        val m = taking ?: return@LaunchedEffect
        error = failure { device.choose(m) }
        taking = null
        if (error.isEmpty()) onClose()
    }
    Column(Modifier.imePadding()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("声音模型", style = Cbs.base.copy(fontWeight = FontWeight.Medium), color = Cbs.Text100, modifier = Modifier.weight(1f))
                CloseButton(onClose)
            }
            Segment(Convbased.Scope.entries, scope, { it.label }) { scope = it }
            Input(typed, { typed = it }, "搜索模型")
            if (error.isNotEmpty()) ErrorText(error)
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        ) {
            items(search.models) { ModelRow(it, it.id == chosen, it === taking) { taking = it } }
            item {
                Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    when {
                        search.error.isNotEmpty() -> {
                            ErrorText(search.error)
                            SecondaryButton("重试") { search.error = "" }
                        }
                        search.more -> {
                            LaunchedEffect(search, search.models.size) { search.load() }
                            Spinner()
                        }
                        search.models.isEmpty() -> Text(if (keyword.isEmpty()) "还没有模型" else "未找到匹配的模型", color = Cbs.Text400)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(m: Convbased.Model, chosen: Boolean, taking: Boolean, onTake: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val round = RoundedCornerShape(Cbs.Radius * 2)
    Row(
        Modifier.fillMaxWidth().clip(round)
            .background(Color.White.copy(alpha = if (chosen) 0.16f else if (pressed) 0.085f else 0f))
            .border(1.dp, Color.White.copy(alpha = if (chosen) 0.12f else 0f), round)
            .clickable(source, indication = null, onClick = onTake).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(m.cover, 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(m.name, style = Cbs.sm.copy(fontWeight = FontWeight.Medium), color = Cbs.Text100, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.owner, style = Cbs.xs, color = Cbs.Text400, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (taking) Spinner() else Credits(m.price, Cbs.Text300)
    }
}

@Composable
private fun Spinner() = CircularProgressIndicator(Modifier.size(18.dp), Cbs.Primary100, 2.dp)

@Composable
private fun CloseButton(onClick: () -> Unit) {
    Canvas(
        Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick).semantics { contentDescription = "关闭" },
    ) {
        val r = 4.5.dp.toPx()
        for (d in listOf(1f, -1f))
            drawLine(Cbs.Text200, center + Offset(-r, -r * d), center + Offset(r, r * d), 1.75.dp.toPx(), StrokeCap.Round)
    }
}

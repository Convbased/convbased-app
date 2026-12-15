package chat.weights.mic

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import chat.weights.mic.cloud.CloudSession
import chat.weights.mic.cloud.Device
import chat.weights.mic.ui.BrandLogo
import chat.weights.mic.ui.Cbs
import chat.weights.mic.ui.Dot
import chat.weights.mic.ui.ErrorText
import chat.weights.mic.ui.Field
import chat.weights.mic.ui.Glass
import chat.weights.mic.ui.GlassSwitch
import chat.weights.mic.ui.Input
import chat.weights.mic.ui.LevelBar
import chat.weights.mic.ui.Panel
import chat.weights.mic.ui.StopButton
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalTextStyle provides Cbs.sm) { Screen() }
        }
    }
}

private val KEY = Regex("[A-Za-z0-9_-]+")

private const val TYPING_MS = 400L

@Composable
private fun Screen() {
    val ctx = LocalContext.current
    val st by MicService.state.collectAsState()
    var key by remember { mutableStateOf(Prefs.apiKey(ctx)) }
    val keyOk = KEY.matches(key)
    val device = remember(key) { Device.of(key) }
    val voice by device.state.collectAsState()
    var denoise by remember { mutableStateOf(Prefs.denoise(ctx)) }
    var monitor by remember { mutableStateOf(Prefs.monitor(ctx)) }
    var readError by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The service polls the same profile while conversion is running.
    LaunchedEffect(device, st.running) {
        readError = ""
        if (keyOk && !st.running) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(TYPING_MS)
            while (true) {
                readError = failure { device.read() }
                delay(CloudSession.POLL_MS)
            }
        }
    }
    BackHandler(choosing) { choosing = false }
    // Wait for the root prompt before showing the Shizuku alternative.
    val root by produceState<Boolean?>(null) { value = withContext(Dispatchers.IO) { ShellLink.root } }
    var shizuku by remember { mutableStateOf(ShellLink.shizuku()) }
    DisposableEffect(Unit) {
        val received = Shizuku.OnBinderReceivedListener { shizuku = ShellLink.shizuku() }
        val dead = Shizuku.OnBinderDeadListener { shizuku = ShellLink.shizuku() }
        val granted = Shizuku.OnRequestPermissionResultListener { _, _ -> shizuku = ShellLink.shizuku() }
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(granted)
        onDispose {
            Shizuku.removeBinderReceivedListener(received)
            Shizuku.removeBinderDeadListener(dead)
            Shizuku.removeRequestPermissionResultListener(granted)
        }
    }
    // Start the service even if the user declines notifications.
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { MicService.start(ctx) }
    fun start() {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        else MicService.start(ctx)
    }

    // Cards sample the background. The control bar samples the whole scrolling page.
    val scene = rememberLayerBackdrop()
    val page = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().background(Cbs.Bg100)) {
        Box(Modifier.fillMaxSize().layerBackdrop(page)) {
            Scene(Modifier.fillMaxSize().layerBackdrop(scene))
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BrandLogo("Microphone", Modifier.align(Alignment.CenterHorizontally).padding(top = 32.dp, bottom = 24.dp))

                Panel(scene, "API Key") {
                    Input(
                        key, { key = it.trim(); Prefs.setApiKey(ctx, key) }, "sk_",
                        invalid = key.isNotEmpty() && !keyOk, enabled = !st.running, secret = true,
                    )
                    if (key.isEmpty()) Text("在官网控制台创建 API Key", style = Cbs.xs, color = Cbs.Text400)
                    else if (!keyOk) ErrorText("API Key 只含英文字母、数字、_ 和 -")
                    for (e in setOf(readError, st.keyError)) if (e.isNotEmpty()) ErrorText(e)
                }

                when (root) {
                    true -> RootCard(scene)
                    false -> ShizukuCard(scene, shizuku)
                    null -> {}
                }

                AnimatedVisibility(voice != null, enter = fadeIn(), exit = fadeOut()) {
                    voice?.let {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ModelCard(scene, it) { choosing = true }
                            ParamsCard(scene, device, it)
                        }
                    }
                }

                Panel(scene, "麦克风") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("降噪", style = Cbs.sm, color = Cbs.Text200, modifier = Modifier.weight(1f))
                        GlassSwitch("降噪", denoise) { denoise = it; Prefs.setDenoise(ctx, it) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("监听", style = Cbs.sm, color = Cbs.Text200, modifier = Modifier.weight(1f))
                        GlassSwitch("监听", monitor) { monitor = it; Prefs.setMonitor(ctx, it) }
                    }
                    if (monitor) Text("请戴耳机，外放的声音会被麦克风录进去", style = Cbs.xs, color = Cbs.Text400)
                    if (st.running) {
                        Field("音量") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LevelBar(st.levelDb, Modifier.weight(1f))
                                Text("${"%.0f".format(st.levelDb)} dB", color = Cbs.Text300, modifier = Modifier.width(76.dp).padding(start = 12.dp))
                            }
                        }
                        Field("应用") {
                            Text(if (st.targets.isEmpty()) "现在没有应用在录音" else st.targets.joinToString("、"), color = Cbs.Text300)
                        }
                    }
                    if (st.micError.isNotEmpty()) ErrorText(st.micError)
                }
                Spacer(Modifier.navigationBarsPadding().height(96.dp))
            }
        }

        ControlBar(Modifier.align(Alignment.BottomCenter).imePadding(), page, st, canStart = keyOk, onStart = { start() }) { MicService.stop(ctx) }
        ModelSheet(page, device, choosing) { choosing = false }
    }
}

@Composable
private fun Scene(modifier: Modifier) {
    Box(modifier) {
        Image(painterResource(R.drawable.painting), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.3f), 0.4f to Color.Black.copy(alpha = 0.1f), 1f to Color.Black.copy(alpha = 0.55f)),
            ),
        )
    }
}

private val StartWidth = 184.dp

@Composable
private fun ControlBar(
    modifier: Modifier, backdrop: Backdrop, st: MicService.State, canStart: Boolean, onStart: () -> Unit, onStop: () -> Unit,
) {
    val bar = rememberCombinedBackdrop(backdrop, rememberCanvasBackdrop { drawRect(Cbs.GlassTint) })
    val open = remember { Animatable(if (st.running) 1f else 0f) }
    LaunchedEffect(st.running) { open.animateTo(if (st.running) 1f else 0f, spring(0.55f, Spring.StiffnessLow)) }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.96f else 1f, tween(100))
    val startTint by animateColorAsState(
        when {
            !canStart -> Cbs.Bg300.copy(alpha = 0.6f)
            pressed -> Cbs.Primary200.copy(alpha = 0.85f)
            else -> Cbs.Primary100.copy(alpha = 0.85f)
        },
        tween(100),
    )
    BoxWithConstraints(modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
        val full = maxWidth
        val p = open.value
        val shown = p.coerceIn(0f, 1f)
        val squash = (open.velocity * 0.012f).coerceIn(-0.1f, 0.1f)
        Glass(
            backdrop, Capsule(), lerp(startTint, Cbs.GlassTint, shown),
            Modifier.requiredWidth(lerp(StartWidth, full, p)).fillMaxHeight()
                .clickable(source, indication = null, enabled = canStart && !st.running, onClick = onStart),
            frost = Cbs.BarFrost,
            layerBlock = { scaleX = press; scaleY = press * (1f - squash) },
        ) {
            Text(
                "开始变声", style = Cbs.base.copy(fontWeight = FontWeight.Medium), color = if (canStart) Cbs.Text100 else Cbs.Text300,
                modifier = Modifier.align(Alignment.Center).alpha(1f - (shown * 2.5f).coerceAtMost(1f)),
            )
            // Keep the row at full width while the capsule animates.
            Box(Modifier.matchParentSize().clip(Capsule())) {
                Row(
                    Modifier.requiredWidth(full).fillMaxHeight().align(Alignment.Center).alpha(((shown - 0.4f) / 0.6f).coerceIn(0f, 1f))
                        .padding(start = 22.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dot(if (st.cloud == "变声中") Cbs.Green500 else Cbs.Amber500)
                    Text(
                        st.cloud, color = Cbs.Text300, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp, end = 12.dp),
                    )
                    StopButton(bar, "停止", onStop)
                }
            }
        }
    }
}

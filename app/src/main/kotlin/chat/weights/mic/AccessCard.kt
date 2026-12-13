package chat.weights.mic

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import chat.weights.mic.ui.Cbs
import chat.weights.mic.ui.Dot
import chat.weights.mic.ui.MarkCard
import com.kyant.backdrop.Backdrop
import rikka.shizuku.Shizuku

private const val SHIZUKU = "moe.shizuku.privileged.api"
private const val DOWNLOAD = "https://shizuku.rikka.app/download/"

private class Stand(val dot: Color, val word: String, val hint: String? = null, val button: String? = null, val act: () -> Unit = {})

@Composable
fun ShizukuCard(backdrop: Backdrop, state: ShizukuState) {
    val ctx = LocalContext.current
    var launch by remember { mutableStateOf(ctx.packageManager.getLaunchIntentForPackage(SHIZUKU)) }
    LifecycleResumeEffect(Unit) {
        launch = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU)
        onPauseOrDispose { }
    }
    val open = launch
    val s = when {
        state == ShizukuState.READY -> Stand(Cbs.Green500, "已就绪")
        state == ShizukuState.NEED_PERMISSION -> Stand(Cbs.Amber500, "未授权", "授权后本应用才能创建虚拟麦克风", "授权") { Shizuku.requestPermission(1) }
        open == null -> Stand(Cbs.Text500, "未安装", "本应用通过 Shizuku 接管麦克风，不需要 root", "下载") {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD)))
        }
        else -> Stand(Cbs.Amber500, "未运行", "打开 Shizuku，用无线调试启动服务", "打开") { ctx.startActivity(open) }
    }
    AccessCard(backdrop, { Image(painterResource(R.drawable.shizuku), null, Modifier.size(44.dp)) }, "Shizuku", s)
}

@Composable
fun RootCard(backdrop: Backdrop) = AccessCard(backdrop, {
    Box(Modifier.size(44.dp).background(Cbs.Bg300, CircleShape), contentAlignment = Alignment.Center) {
        Text("#", style = Cbs.base.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 22.sp), color = Cbs.Text100)
    }
}, "Root", Stand(Cbs.Green500, "已授权"))

@Composable
private fun AccessCard(backdrop: Backdrop, mark: @Composable () -> Unit, name: String, s: Stand) =
    MarkCard(backdrop, mark, name, s.button, s.act, s.hint) {
        Dot(s.dot, 6.dp)
        Text(s.word, style = Cbs.xs, color = Cbs.Text300, modifier = Modifier.padding(start = 6.dp))
    }

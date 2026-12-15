package chat.weights.mic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.RemoteException
import chat.weights.mic.cloud.CloudSession
import chat.weights.mic.cloud.Device
import chat.weights.mic.shell.IVirtualMic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** The foreground service stops both the microphone and the cloud session when either fails. */
class MicService : Service() {
    data class State(
        val running: Boolean = false,
        val cloud: String = "",
        val levelDb: Float = -120f,
        val targets: List<String> = emptyList(),
        val keyError: String = "",
        val micError: String = "",
    )

    private var mic: IVirtualMic? = null
    private var session: CloudSession? = null
    // Only the control thread changes this ID. Callbacks capture it when a run starts.
    @Volatile private var run = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) ctl.execute { shutdown() }
        else {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            ctl.execute { boot() }
        }
        return START_NOT_STICKY
    }

    private fun boot() {
        if (mic != null) return
        val id = ++run
        _state.value = State(running = true, cloud = "正在启动虚拟麦克风")
        try {
            val m = ShellLink.connect(this) ?: return shutdown()
            m.start()?.let { error(it) }
            mic = m
            session = CloudSession(this, Device.of(Prefs.apiKey(this)), Prefs.clientId(this), m,
                status = { s -> if (run == id) _state.update { it.copy(cloud = s) } },
                fatal = { why -> end(id, State(keyError = why)) },
            ).also { it.start() }
            tick(m, id)
        } catch (e: Exception) {
            shutdown(State(micError = (e as? IllegalStateException)?.message ?: e.brief()))
        }
    }

    // Ignore late callbacks so they cannot stop a newer run.
    private fun end(id: Int, after: State) = ctl.execute { if (run == id) shutdown(after) }

    private fun tick(m: IVirtualMic, id: Int) = thread(name = "mic-status", isDaemon = true) {
        while (run == id) {
            val j = try { JSONObject(m.status()) } catch (_: RemoteException) { end(id, State(micError = "虚拟麦克风进程退出了")); return@thread }
            if (!j.getBoolean("armed")) { end(id, State(micError = "虚拟麦克风停止了：${j.getString("error")}")); return@thread }
            val t = j.getJSONArray("targets")
            _state.update { it.copy(levelDb = j.getDouble("levelDb").toFloat(), targets = List(t.length()) { i -> t.getString(i) }) }
            Thread.sleep(500)
        }
    }

    private fun shutdown(after: State = State()) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        if (!_state.value.running && mic == null) return
        run++
        session?.stop()
        session = null
        // The shell process may have exited before this stop request.
        mic?.let { try { it.stop() } catch (_: RemoteException) { } }
        mic = null
        _state.value = after
    }

    // The notification lasts for the whole service. The app shows the current cloud status.
    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "云端变声", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, MicService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("麦克风服务运行中")
            .setContentText("打开应用查看变声状态，用完请点“停止”")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "mic"
        private const val ACTION_STOP = "stop"
        // Serialize starts, stops and failure callbacks across service instances.
        private val ctl = Executors.newSingleThreadExecutor()
        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, MicService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, MicService::class.java).setAction(ACTION_STOP))
        }
    }
}

package chat.weights.mic

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import chat.weights.mic.shell.IVirtualMic
import chat.weights.mic.shell.ShellMain
import rikka.shizuku.Shizuku
import java.io.File

enum class ShizukuState { NOT_RUNNING, NEED_PERMISSION, READY }

object ShellLink {
    // The shell process watches this binder and exits when the app process dies.
    val token = Binder()
    private val lock = Object()
    @Volatile private var mic: IVirtualMic? = null

    // The first su call can block on a root prompt. Check once, off the main thread.
    val root: Boolean by lazy {
        System.getenv("PATH")!!.split(':').any { File(it, "su").exists() } &&
            su("id -u").inputStream.bufferedReader().readText().trim() == "2000"
    }

    fun shizuku(): ShizukuState = when {
        !Shizuku.pingBinder() -> ShizukuState.NOT_RUNNING
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuState.NEED_PERMISSION
        else -> ShizukuState.READY
    }

    /** Reject a second binder while the first is alive. */
    fun offer(b: IBinder): Boolean = synchronized(lock) {
        if (mic?.asBinder()?.pingBinder() == true) return false
        b.linkToDeath({ synchronized(lock) { if (mic?.asBinder() === b) mic = null } }, 0)
        mic = IVirtualMic.Stub.asInterface(b)
        lock.notifyAll()
        true
    }

    /** Reuse a live microphone or wait up to 10 s for one. Returns null if neither launcher is available. */
    fun connect(ctx: Context): IVirtualMic? {
        mic?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        if (!root && shizuku() != ShizukuState.READY) return null
        val apk = ctx.applicationInfo.sourceDir
        val pkg = ctx.packageName
        val name = "$pkg:vmic"
        val run = "CLASSPATH='$apk' exec app_process -Djava.class.path='$apk' /system/bin --nice-name=$name ${ShellMain::class.java.name} $pkg"
        // Stop any microphone process left by a previous app instance.
        shell("for p in \$(pidof $name); do kill -9 \$p; done; setsid nohup sh -c \"$run\" >$LOG 2>&1 </dev/null &")
        val end = SystemClock.elapsedRealtime() + 10_000
        synchronized(lock) {
            while (true) {
                mic?.let { return it }
                val left = end - SystemClock.elapsedRealtime()
                check(left > 0) { "虚拟麦克风进程 10 秒内没有启动（日志 $LOG）" }
                lock.wait(left)
            }
        }
    }

    // Shizuku API 13 makes newProcess private.
    private fun shell(cmd: String) {
        val p = if (root) su(cmd) else {
            val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            m.isAccessible = true
            m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as java.lang.Process
        }
        p.waitFor()
    }

    // Run as shell (UID 2000). Recording as root can silence other apps on some phones.
    private fun su(cmd: String): java.lang.Process = ProcessBuilder("su", "2000", "-c", cmd).redirectErrorStream(true).start()

    const val LOG = "/data/local/tmp/chat.weights.mic.log"
}

package chat.weights.mic.shell

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder.AudioSource
import android.media.audiofx.AcousticEchoCanceler
import android.os.Binder
import android.os.Build
import android.os.Parcel
import android.os.Process
import chat.weights.mic.brief
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.math.log10

/**
 * The shell process owns the AudioPolicy mix. [pull] returns raw microphone audio to the app.
 * [push] queues converted audio for other apps. Both directions follow the microphone clock.
 * On underrun, inject ±2 LSB of dither. WeChat treats all-zero samples as a microphone failure.
 *
 * From MicMask InjectorService (GPL-3.0, Taocrypt/MicMask@532fc47), automatic scope only.
 */
class VirtualMic(base: Context) : IVirtualMic.Stub() {
    private val appUid = base.applicationInfo.uid
    private val ctx = ShellContext(base)
    // The default AudioManager would pair the app package name with the shell UID.
    private val am = AudioManager::class.java.getConstructor(Context::class.java).newInstance(ctx)
    private val pm = ctx.packageManager

    private val micRing = ShortRing(SR)
    private val outRing = ShortRing(SR)

    @Volatile private var running = false
    private var loop: Thread? = null
    private var watch: Thread? = null
    @Volatile private var error = ""
    @Volatile private var levelDb = -120f

    private class Taken(val policy: Any, val mix: Any, val track: AudioTrack)
    private val takenLock = Any()
    @Volatile private var taken: Taken? = null
    // Only the loop thread can release a track it may still be writing to.
    @Volatile private var retired: Taken? = null
    @Volatile private var retaking = false
    private var trackWay: String? = null
    // Without UID exclusions, reserve VOICE_PERFORMANCE for our own capture.
    private var noExclude = false

    private class Rec(val uid: Int, val pkg: String, val silenced: Boolean)
    @Volatile private var targets: List<Rec> = emptyList()
    private val labels = ConcurrentHashMap<String, String>()

    // The loop thread owns the recorder. The watchdog can interrupt a stalled read.
    private val recLock = Any()
    @Volatile private var rec: AudioRecord? = null
    @Volatile private var readSince = 0L
    @Volatile private var source = AudioSource.VOICE_COMMUNICATION
    @Volatile private var a11yOn = false

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION && Binder.getCallingUid() != appUid)
            throw SecurityException("uid ${Binder.getCallingUid()} is not the app")
        // AudioPolicy checks MODIFY_AUDIO_ROUTING against the caller's UID.
        val id = Binder.clearCallingIdentity()
        try { return super.onTransact(code, data, reply, flags) } finally { Binder.restoreCallingIdentity(id) }
    }

    @Synchronized
    override fun start(): String? {
        if (running) return null
        if (ctx.checkPermission("android.permission.MODIFY_AUDIO_ROUTING", Process.myPid(), Process.myUid()) != PackageManager.PERMISSION_GRANTED)
            return "这台设备的 shell 没有 MODIFY_AUDIO_ROUTING 权限，无法接管麦克风"
        taken = try { takeOver() } catch (t: Throwable) { return "接管麦克风失败：${t.brief()}" }
        error = ""
        micRing.clear(); outRing.clear()
        running = true
        loop = thread(name = "vmic-loop") { runLoop() }
        watch = thread(name = "vmic-watch", isDaemon = true) { runWatch() }
        return null
    }

    @Synchronized
    override fun stop() {
        running = false
        loop?.join(2000); loop = null
        watch?.interrupt(); watch = null
        release()
    }

    override fun pull(samples: Int, timeoutMs: Int): ByteArray {
        val s = ShortArray(samples)
        micRing.take(s, timeoutMs.toLong(), samples + PULL_SLACK)
        val b = ByteArray(samples * 2)
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(s)
        return b
    }

    override fun push(pcm: ByteArray) {
        val s = ShortArray(pcm.size / 2)
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s)
        outRing.write(s, 0, s.size)
        // Limit drift between WebRTC playout and the microphone clock.
        if (outRing.size() > MAX_QUEUE) outRing.trimTo(KEEP_QUEUE)
    }

    override fun status(): String = JSONObject()
        .put("armed", running)
        .put("levelDb", levelDb.toDouble())
        .put("targets", JSONArray(targets.map { label(it.pkg) }.distinct()))
        .put("error", error)
        .toString()

    private fun label(pkg: String): String = labels.getOrPut(pkg) {
        // Shared UIDs can report a name that does not resolve to an installed package.
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    private fun takeOver(): Taken {
        val int = Integer.TYPE
        val byUid = RULE.getField("RULE_MATCH_UID").getInt(null)
        val byPreset = RULE.getField("RULE_MATCH_ATTRIBUTE_CAPTURE_PRESET").getInt(null)
        fun rule(presets: IntArray, exclude: List<Int>): Any {
            val rb = RULE_B.getConstructor().newInstance()
            runCatching { RULE_B.getMethod("setTargetMixRole", int).invoke(rb, RULE.getField("MIX_ROLE_INJECTOR").getInt(null)) }
                .getOrElse { RULE_B.getMethod("setTargetMixType", int).invoke(rb, MIX.getField("MIX_TYPE_RECORDERS").getInt(null)) }
            for (p in presets) {
                val ab = AudioAttributes.Builder()
                AudioAttributes.Builder::class.java.getMethod("setCapturePreset", int).invoke(ab, p)
                RULE_B.getMethod("addMixRule", int, Any::class.java).invoke(rb, byPreset, ab.build())
            }
            for (u in exclude) RULE_B.getMethod("excludeMixRule", int, Any::class.java).invoke(rb, byUid, u)
            return RULE_B.getMethod("build").invoke(rb)
        }
        // Keep our own capture out of the injection mix.
        val own = listOf(Process.myUid(), ShellAudioRecord.REC_UID, appUid).distinct()
        val excluded = runCatching { rule(intArrayOf(0, 1, 5, 6, 7, 9, 10), own) }.getOrNull()
        noExclude = excluded == null
        val mixRule = excluded ?: rule(intArrayOf(0, 1, 5, 6, 7, 9), emptyList())

        val fmt = AudioFormat.Builder().setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        val mb = MIX_B.getConstructor(RULE).newInstance(mixRule)
        MIX_B.getMethod("setRouteFlags", int).invoke(mb, MIX.getField("ROUTE_FLAG_LOOP_BACK").getInt(null))
        MIX_B.getMethod("setFormat", AudioFormat::class.java).invoke(mb, fmt)
        val mix = MIX_B.getMethod("build").invoke(mb)
        val pb = POLICY_B.getConstructor(Context::class.java).newInstance(ctx)
        POLICY_B.getMethod("addMix", MIX).invoke(pb, mix)
        val policy = POLICY_B.getMethod("build").invoke(pb)
        val rc = AudioManager::class.java.getMethod("registerAudioPolicy", POLICY).invoke(am, policy) as Int
        check(rc == 0) { "registerAudioPolicy 返回 $rc" }
        val track = try { injectTrack(policy, mix) } catch (t: Throwable) { unregister(policy); throw t }
        track.play()
        return Taken(policy, mix, track)
    }

    // Try the last successful track configuration first.
    private fun injectTrack(policy: Any, mix: Any): AudioTrack {
        val ways = when {
            Build.VERSION.SDK_INT >= 37 -> mutableListOf("manual-LL", "manual-NO", "src")
            Build.VERSION.SDK_INT >= 34 -> mutableListOf("src", "manual-LL", "manual-NO")
            else -> mutableListOf("src")
        }
        trackWay?.let { if (ways.remove(it)) ways.add(0, it) }
        val errs = ArrayList<String>()
        for (w in ways) {
            val t = try {
                if (w == "src") POLICY.getMethod("createAudioTrackSource", MIX).invoke(policy, mix) as AudioTrack?
                else manualTrack(mix, w == "manual-LL")
            } catch (e: Exception) { errs += "$w: ${e.brief()}"; continue }
            if (t == null) { errs += "$w: null"; continue }
            if (t.state == AudioTrack.STATE_INITIALIZED) { trackWay = w; return t }
            errs += "$w: state=${t.state}"
            t.release()
        }
        error("注入通道建立失败（${errs.joinToString("；")}）")
    }

    /** Build a virtual-source track directly from the mix registration. */
    private fun manualTrack(mix: Any, lowLatency: Boolean): AudioTrack {
        val reg = MIX.getMethod("getRegistration").invoke(mix) as String?
        check(!reg.isNullOrEmpty()) { "mix 没有 registration" }
        val mf = MIX.getMethod("getFormat").invoke(mix) as AudioFormat
        val ch = if (mf.channelCount == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val tf = AudioFormat.Builder().setSampleRate(mf.sampleRate).setChannelMask(ch).setEncoding(mf.encoding).build()
        val ab = AudioAttributes.Builder().setUsage(USAGE_VIRTUAL_SOURCE)
        AudioAttributes.Builder::class.java.getMethod("addTag", String::class.java).invoke(ab, if (reg.startsWith("addr=")) reg else "addr=$reg")
        val minBuf = AudioTrack.getMinBufferSize(tf.sampleRate, ch, tf.encoding)
        val b = AudioTrack.Builder().setAudioAttributes(ab.build()).setAudioFormat(tf)
            .setBufferSizeInBytes(maxOf(minBuf, tf.sampleRate / 100 * tf.channelCount * 2 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(if (lowLatency) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY else AudioTrack.PERFORMANCE_MODE_NONE)
        AudioTrack.Builder::class.java.getMethod("setContext", Context::class.java).invoke(b, ctx)
        return b.build()
    }

    private fun unregister(policy: Any) {
        AudioManager::class.java.getMethod("unregisterAudioPolicy", POLICY).invoke(am, policy)
    }

    private fun drop(t: Taken) {
        t.track.stop()
        t.track.release()
        unregister(t.policy)
    }

    private fun release() = synchronized(takenLock) {
        retired?.let(::drop); retired = null
        taken?.let(::drop); taken = null
    }

    // Only the loop thread updates these timestamps.
    private var idleSince = 0L
    private var stallSince = 0L
    private var fullSince = 0L
    private var retakeAt = 0L

    // Drop blocks while idle. Rebuild the policy if the track stalls during recording.
    private fun inject(b: ByteArray, len: Int) {
        retired?.let { retired = null; drop(it) }
        if (retaking) return
        val t = taken?.track ?: return
        val t0 = System.nanoTime()
        val idle = targets.isEmpty()
        if (!idle && idleSince != 0L) {
            // Discard audio queued before the recording started.
            t.pause(); t.flush(); t.play()
            idleSince = 0L
        }
        val wait = if (idle || stallSince != 0L) STALL_WAIT_NS else WRITE_WAIT_NS
        var off = 0
        while (true) {
            val w = t.write(b, off, len - off, AudioTrack.WRITE_NON_BLOCKING)
            if (w < 0) { retake("注入通道写入返回 $w", t0); return }
            off += w
            if (off >= len || System.nanoTime() - t0 >= wait) break
            LockSupport.parkNanos(1_000_000L)
        }
        if (off >= len) {
            if (stallSince != 0L) {
                if (fullSince == 0L) fullSince = t0
                else if (t0 - fullSince >= RECOVER_NS) { stallSince = 0L; fullSince = 0L }
            }
            return
        }
        fullSince = 0L
        if (idle) { if (idleSince == 0L) idleSince = t0; stallSince = 0L; return }
        if (stallSince == 0L) stallSince = t0
        if (t0 - stallSince >= STALL_NS) retake("注入通道 ${(t0 - stallSince) / 1_000_000} ms 没有取声音", t0)
    }

    // Register the replacement first to keep the microphone routed. Track creation can block for seconds.
    private fun retake(why: String, now: Long) {
        if (now - retakeAt < RETAKE_GAP_NS) return
        retakeAt = now
        retaking = true
        thread(name = "vmic-retake", isDaemon = true) {
            try {
                val fresh = try { takeOver() } catch (t: Throwable) { error = "重新接管失败（$why）：${t.brief()}"; return@thread }
                synchronized(takenLock) {
                    if (!running) { drop(fresh); return@thread }
                    retired = taken
                    taken = fresh
                }
                error = ""
            } finally {
                retaking = false
            }
        }
    }

    private fun runLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val mic = ShortArray(HOP)
        val conv = ShortArray(HOP)
        val out = ByteArray(HOP * 4)
        val rnd = Random()
        val cap = Capture()
        var primed = false
        try {
            cap.begin()
            while (running) {
                val r = cap.current()
                readSince = System.nanoTime()
                val n = r.read(mic, 0, HOP)
                readSince = 0L
                if (n <= 0) { cap.broken("read=$n"); continue }
                micRing.write(mic, 0, n)
                levelDb = rmsDb(mic, n)
                if (!primed && outRing.size() >= PRIME) primed = true
                val k = if (primed) outRing.read(conv, 0, n) else 0
                if (k < n) primed = false
                for (i in 0 until n) {
                    var v = if (i < k) conv[i].toInt() else 0
                    if (v == 0) v = rnd.nextInt(5) - 2
                    val o = i * 4
                    out[o] = v.toByte(); out[o + 1] = (v shr 8).toByte()
                    out[o + 2] = out[o]; out[o + 3] = out[o + 1]
                }
                inject(out, n * 4)
                cap.tick()
            }
        } catch (t: Throwable) {
            t.printStackTrace()
            error = t.brief()
            running = false
        } finally {
            cap.end()
            release()
        }
    }

    /**
     * Speakerphone calls need echo cancellation, so they use VOICE_COMMUNICATION.
     * On vivo, enabling concurrent capture up front can mute the recorder. Wait for two seconds
     * of silenced input before switching modes. Adapted from MicMask.
     */
    private inner class Capture {
        private val vivo = Build.MANUFACTURER.equals("vivo", true) || Build.BRAND.equals("vivo", true) || Build.BRAND.equals("iqoo", true)
        private val bufBytes = maxOf(AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), SR / 50 * 2 * 2)
        private var opened = -1
        // Set after Android routes our capture into the injection mix (seen on Xiaomi).
        private var pinMic = false
        private var aec: AcousticEchoCanceler? = null
        private var fails = 0
        private var failWindow = 0L
        private var pinned = false
        private var riskSec = 0
        private var safeSec = 0
        private var silSec = 0
        private var targetAt = 0L
        private var tickAt = 0L

        fun begin() {
            source = when {
                noExclude -> AudioSource.VOICE_PERFORMANCE
                vivo || echoRisk() -> AudioSource.VOICE_COMMUNICATION
                a11y(true) -> AudioSource.VOICE_RECOGNITION
                else -> AudioSource.VOICE_COMMUNICATION
            }
        }

        fun current(): AudioRecord {
            rec?.let { if (opened == source) return it; close() }
            return open()
        }

        private fun open(): AudioRecord {
            val r = try {
                ShellAudioRecord.create(source, SR, bufBytes, ctx)
            } catch (e: IllegalStateException) {
                // Switching sources without UID exclusions would feed the mix back into itself.
                if (noExclude || source == AudioSource.MIC) throw e
                source = AudioSource.MIC
                ShellAudioRecord.create(source, SR, bufBytes, ctx)
            }
            if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(r.audioSessionId)?.apply { enabled = true }
            // Android applies our device choice to every app recording from the same source, so call apps would get raw mic audio.
            // Request the built-in mic only after Android routes our capture into the injection mix.
            if (pinMic) builtinMic()?.let { r.setPreferredDevice(it) }
            r.startRecording()
            synchronized(recLock) { rec = r }
            opened = source
            return r
        }

        fun close() {
            synchronized(recLock) {
                rec?.let { it.stop(); it.release() }
                rec = null
            }
            aec?.release(); aec = null
        }

        fun broken(why: String) {
            val now = System.currentTimeMillis()
            if (now - failWindow > 60_000L) { failWindow = now; fails = 0 }
            check(++fails <= 9) { "麦克风反复失效（$why）" }
            close()
            Thread.sleep(150)
        }

        fun tick() {
            val now = System.nanoTime()
            if (now - tickAt < 1_000_000_000L) return
            tickAt = now
            if (!pinMic && rec?.routedDevice?.type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX) {
                pinMic = true
                builtinMic()?.let { rec?.setPreferredDevice(it) }
            }
            val tg = targets
            if (tg.isNotEmpty()) targetAt = now
            if (!pinned && !a11yOn) {
                if (tg.any { it.silenced }) {
                    if (++silSec >= 2 && a11y(true)) {
                        pinned = true
                        if (!noExclude) source = AudioSource.VOICE_RECOGNITION
                    }
                    return
                }
                silSec = 0
            }
            if (pinned || noExclude || vivo) return
            if (echoRisk()) { riskSec++; safeSec = 0 } else { safeSec++; riskSec = 0 }
            if (a11yOn && riskSec >= 2) {
                a11y(false)
                source = AudioSource.VOICE_COMMUNICATION
            } else if (!a11yOn && safeSec >= (if (now - targetAt < 30_000_000_000L) 15 else 3) && a11y(true)) {
                // A target may keep recording briefly after the call ends.
                source = AudioSource.VOICE_RECOGNITION
            }
        }

        fun end() {
            close()
            if (a11yOn) a11y(false)
        }

        private fun echoRisk() = am.mode == AudioManager.MODE_IN_COMMUNICATION && !headsetOut()

        private fun headsetOut() = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADSET_OUT }

        private fun builtinMic(): AudioDeviceInfo? =
            am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
    }

    /** Update the audio service's accessibility UIDs while preserving enabled services. */
    private fun a11y(on: Boolean): Boolean {
        val sys = (ShellMain.providerCall("settings", "GET_secure", "enabled_accessibility_services", null)?.getString("value") ?: "")
            .split(':').map { it.substringBefore('/') }.filter { it.isNotBlank() }.distinct()
            .mapNotNull { p -> runCatching { pm.getPackageUid(p, 0) }.getOrNull() }
        val uids = (sys + if (on) listOf(Process.myUid(), ShellAudioRecord.REC_UID) else emptyList()).distinct()
        val ok = runCatching {
            Class.forName("android.media.AudioSystem").getDeclaredMethod("setA11yServicesUids", IntArray::class.java)
                .apply { isAccessible = true }.invoke(null, uids.toIntArray())
        }.isSuccess
        if (ok) a11yOn = on
        return ok
    }

    // Android rewrites the list when services change. Android 14 applies it on the next recording transition.
    private fun runWatch() {
        var keepAt = 0L
        try {
            while (running) {
                Thread.sleep(200)
                targets = recordings()
                val now = System.nanoTime()
                val since = readSince
                // Stopping the recorder unblocks the loop so it can reopen the device.
                if (since != 0L && now - since > READ_STALL_NS) synchronized(recLock) { readSince = 0L; rec?.stop() }
                if (a11yOn && now - keepAt >= 3_000_000_000L) {
                    keepAt = now
                    a11y(true)
                    if (targets.any { it.silenced }) runCatching { kick() }
                }
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun kick() {
        val r = ShellAudioRecord.create(source, SR, SR / 50 * 2 * 2, ctx)
        try { r.startRecording(); Thread.sleep(40); r.stop() } finally { r.release() }
    }

    // Cellular calls bypass the mix.
    private fun recordings(): List<Rec> = am.activeRecordingConfigurations.mapNotNull { c ->
        val uid = CLIENT_UID.invoke(c) as Int
        if (uid < Process.FIRST_APPLICATION_UID || uid == appUid || c.clientAudioSource in 2..4 ||
            c.audioDevice?.type == AudioDeviceInfo.TYPE_TELEPHONY) null
        else Rec(uid, CLIENT_PKG.invoke(c) as String? ?: "", c.isClientSilenced)
    }

    private fun rmsDb(s: ShortArray, n: Int): Float {
        var e = 0.0
        for (i in 0 until n) { val v = s[i] / 32768.0; e += v * v }
        return (10 * log10(e / n + 1e-12)).toFloat()
    }

    companion object {
        const val SR = 48000
        private const val HOP = SR / 100
        // Buffer converted audio at startup and after each underrun.
        private const val PRIME = SR * 60 / 1000
        private const val MAX_QUEUE = SR * 200 / 1000
        private const val KEEP_QUEUE = SR * 80 / 1000
        // Cap capture latency when the reader falls behind.
        private const val PULL_SLACK = SR * 40 / 1000
        private const val WRITE_WAIT_NS = 400_000_000L
        private const val STALL_WAIT_NS = 5_000_000L
        private const val STALL_NS = 1_000_000_000L
        private const val RECOVER_NS = 3_000_000_000L
        private const val RETAKE_GAP_NS = 5_000_000_000L
        private const val READ_STALL_NS = 600_000_000L
        private const val USAGE_VIRTUAL_SOURCE = 15
        private val HEADSET_OUT = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26 /* TYPE_BLE_HEADSET */,
        )
        private val RULE = Class.forName("android.media.audiopolicy.AudioMixingRule")
        private val RULE_B = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
        private val MIX = Class.forName("android.media.audiopolicy.AudioMix")
        private val MIX_B = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
        private val POLICY = Class.forName("android.media.audiopolicy.AudioPolicy")
        private val POLICY_B = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
        private val CLIENT_UID = AudioRecordingConfiguration::class.java.getMethod("getClientUid")
        private val CLIENT_PKG = AudioRecordingConfiguration::class.java.getMethod("getClientPackageName")
    }
}

package chat.weights.mic.cloud

import android.content.Context
import android.media.AudioAttributes
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import chat.weights.mic.Prefs
import chat.weights.mic.brief
import chat.weights.mic.shell.IVirtualMic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.AudioTrackSink
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Streams microphone audio over WebRTC and feeds the converted audio back to [mic].
 * Switching models reconnects the session. Other preferences apply live.
 * Disabling real-time conversion in the console pauses streaming.
 */
class CloudSession(
    private val context: Context,
    private val device: Device,
    private val clientId: String,
    private val mic: IVirtualMic,
    private val status: (String) -> Unit,
    private val fatal: (String) -> Unit,
) {
    private sealed interface Event {
        data object Stop : Event
        data object WsOpen : Event
        class Text(val text: String) : Event
        class Closed(val code: Int, val reason: String) : Event
        class Created(val sdp: SessionDescription) : Event
        data object LocalSet : Event
        class SdpFailed(val why: String) : Event
        class Candidate(val c: IceCandidate) : Event
        class State(val s: PeerConnection.PeerConnectionState) : Event
        data object Changed : Event
        class PollFailed(val e: Exception) : Event
    }

    /** Retry after [ms] unless [fatal] requires the user to intervene. */
    private class End(val ms: Long, val fatal: String? = null)

    @Volatile private var stopped = false
    @Volatile private var inbox = LinkedBlockingQueue<Event>()
    // Discard incoming audio until the node reports SERVICE_READY.
    @Volatile private var ready = false
    private var backoff = MIN_BACKOFF_MS
    private val api = device.api
    private val poller = Executors.newSingleThreadScheduledExecutor()
    private val scope = CoroutineScope(Dispatchers.Default)
    private var worker: Thread? = null

    private val adm = JavaAudioDeviceModule.builder(context)
        .setInputSampleRate(SR).setOutputSampleRate(SR)
        .setUseStereoInput(false).setUseStereoOutput(false)
        .setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
        // Playout drives the receiver clock and stays muted unless 监听 is on.
        // The sink sends audio to the virtual microphone.
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioBufferCallback { buf, _, _, _, _, ts -> fill(buf); ts }
        .createAudioDeviceModule()
        .apply { setAudioRecordEnabled(false); setSpeakerMute(true) }

    private val factory: PeerConnectionFactory

    init {
        initRtc(context.applicationContext)
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(adm).createPeerConnectionFactory()
    }

    fun start() {
        worker = thread(name = "cloud") { run() }
        scope.launch { device.state.drop(1).collect { inbox.put(Event.Changed) } }
    }

    fun stop() {
        stopped = true
        inbox.put(Event.Stop)
        worker?.join(5000)
        scope.cancel()
        poller.shutdownNow()
        factory.dispose()
        adm.release()
        ns?.close()
    }

    // The virtual microphone supplies 10 ms frames without a second AudioRecord.
    private fun fill(buf: ByteBuffer) {
        val pcm = try {
            mic.pull(buf.capacity() / 2, 40)
        } catch (_: RemoteException) {
            // Supply silence at the normal cadence until MicService closes the session.
            Thread.sleep(10)
            ByteArray(buf.capacity())
        }
        denoise(pcm)
        monitor()
        buf.clear()
        buf.put(pcm)
    }

    // Create the denoiser when the switch turns on and free it when it turns off so no state carries over.
    private var ns: Rnnoise? = null

    private var hearing = false

    private fun monitor() {
        val on = Prefs.monitor(context)
        if (on != hearing) { hearing = on; adm.setSpeakerMute(!on) }
    }

    private fun denoise(pcm: ByteArray) {
        val on = Prefs.denoise(context)
        when {
            on && ns == null -> ns = Rnnoise()
            !on && ns != null -> { ns!!.close(); ns = null }
        }
        ns?.process(pcm)
    }

    private val sink = AudioTrackSink { data, bits, rate, channels, frames, _ ->
        if (!ready) return@AudioTrackSink
        check(bits == 16 && rate == SR) { "remote audio is $bits bit $rate Hz" }
        val s = data.order(ByteOrder.nativeOrder()).asShortBuffer()
        val out = ByteArray(frames * 2)
        for (i in 0 until frames) {
            var acc = 0
            for (c in 0 until channels) acc += s.get(i * channels + c)
            val v = acc / channels
            out[2 * i] = v.toByte()
            out[2 * i + 1] = (v shr 8).toByte()
        }
        try { mic.push(out) } catch (_: RemoteException) { }
    }

    private fun run() {
        while (!stopped) {
            val end = try {
                attempt()
            } catch (e: Convbased.ApiError) {
                if (e.blocking) End(0, e.message) else retry(e.message!!)
            } catch (e: IOException) {
                Log.w(TAG, "network", e)
                retry("网络连接错误")
            }
            if (end.fatal != null) { fatal(end.fatal); return }
            if (pause(end.ms)) return
        }
    }

    /** Wait for the next retry, a profile change or a stop request. Returns true on stop. */
    private fun pause(ms: Long): Boolean {
        val q = LinkedBlockingQueue<Event>().also { inbox = it }
        return stopped || q.poll(ms, TimeUnit.MILLISECONDS) == Event.Stop || stopped
    }

    private fun retry(why: String): End {
        val ms = backoff
        backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        status("$why，${ms / 1000} 秒后重连")
        return End(ms)
    }

    private fun attempt(): End {
        status("正在读取模型和参数")
        val p = device.read()
        return when {
            p.modelId == null -> { status("请先选择声音模型"); End(POLL_MS) }
            !p.realtime -> { status("请在控制台开启实时变声"); End(POLL_MS) }
            else -> session(p.modelId, p.preferences)
        }
    }

    private fun session(model: String, initial: String): End {
        status("正在连接云端")
        val ice = api.ice()
        val ticket = api.ticket(clientId, model)
        val q = LinkedBlockingQueue<Event>().also { inbox = it }
        if (stopped) return End(0)
        // Recheck the profile in case it changed while we were fetching the ticket.
        q.put(Event.Changed)
        val source = factory.createAudioSource(rawAudio())
        val track = factory.createAudioTrack("mic", source)
        val pc = factory.createPeerConnection(rtcConfig(ice), observer(q))!!
        pc.addTrack(track, listOf("mic"))
        val ws = api.socket(ticket, listener(q))
        var prefs = initial
        var offer = ""
        var offered = false
        val pending = ArrayList<IceCandidate>()
        val t0 = SystemClock.elapsedRealtime()
        var pingAt = t0 + PING_MS
        val polls = poller.scheduleWithFixedDelay(
            { try { device.read() } catch (e: Exception) { q.put(Event.PollFailed(e)) } }, POLL_MS, POLL_MS, TimeUnit.MILLISECONDS,
        )
        try {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                if (!ready && now - t0 > READY_TIMEOUT_MS) return retry("云端 ${READY_TIMEOUT_MS / 1000} 秒内没有就绪")
                if (now >= pingAt) { pingAt = now + PING_MS; ws.send(msg("ping").toString()) }
                when (val e = q.poll(500, TimeUnit.MILLISECONDS) ?: continue) {
                    Event.Stop -> return End(0)
                    Event.WsOpen -> pc.createOffer(sdp(q, null), MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    })
                    is Event.Created -> {
                        offer = opusSdp(e.sdp.description)
                        pc.setLocalDescription(sdp(q, Event.LocalSet), SessionDescription(SessionDescription.Type.OFFER, offer))
                    }
                    Event.LocalSet -> {
                        val wanted = JSONObject(prefs).put("model_id", model).put("sample_rate", SR)
                        ws.send(msg("offer").put("sdp", offer).put("preferences", wanted).toString())
                        offered = true
                        status("正在加载模型")
                        for (c in pending) ws.send(candidate(c))
                        pending.clear()
                    }
                    is Event.Candidate -> if (offered) ws.send(candidate(e.c)) else pending += e.c
                    is Event.SdpFailed -> {
                        Log.w(TAG, "sdp: ${e.why}")
                        return retry("音频协商失败")
                    }
                    is Event.State -> when (e.s) {
                        PeerConnection.PeerConnectionState.FAILED, PeerConnection.PeerConnectionState.DISCONNECTED,
                        PeerConnection.PeerConnectionState.CLOSED -> return retry("音频连接中断")
                        else -> {}
                    }
                    is Event.Closed -> {
                        if (e.code == 1008) return End(0, Convbased.explain(e.reason, "云端拒绝连接"))
                        Log.w(TAG, "signaling closed: ${e.code} ${e.reason}")
                        return retry("语音服务连接断开")
                    }
                    is Event.Text -> {
                        val m = JSONObject(e.text)
                        when (m.getString("type")) {
                            "answer" -> pc.setRemoteDescription(
                                sdp(q, null), SessionDescription(SessionDescription.Type.ANSWER, m.getString("sdp")),
                            )
                            "ice_candidate" -> {
                                val c = m.getJSONObject("candidate")
                                val line = c.optString("candidate")
                                if (line.isNotEmpty()) {
                                    val mid = if (c.isNull("sdpMid")) "" else c.getString("sdpMid")
                                    pc.addIceCandidate(IceCandidate(mid, c.optInt("sdpMLineIndex"), line))
                                }
                            }
                            "ping" -> ws.send(msg("pong").toString())
                            "message", "shutdown", "error" -> served(m)?.let { return it }
                        }
                    }
                    Event.Changed -> {
                        val p = device.state.value!!.profile
                        // The outer loop handles model changes and pauses.
                        if (p.modelId != model || !p.realtime) return End(0)
                        // After the offer, defer updates until SERVICE_READY queues another Changed event.
                        if (p.preferences != prefs && (ready || !offered)) {
                            prefs = p.preferences
                            if (offered) ws.send(msg("config").put("preferences", JSONObject(prefs)).toString())
                        }
                    }
                    is Event.PollFailed -> if ((e.e as? Convbased.ApiError)?.blocking == true) throw e.e
                }
            }
        } finally {
            polls.cancel(false)
            ready = false
            // Send exit before closing the socket so billing can stop without waiting for a timeout.
            ws.send(msg("exit").toString())
            ws.close(1000, "client close")
            pc.dispose()
            track.dispose()
            source.dispose()
        }
    }

    private fun served(m: JSONObject): End? {
        // Billing refusals use string codes such as QUOTA_EXCEEDED.
        (m.opt("code") as? String)?.let { return End(0, Convbased.explain(it, "云端拒绝了这次会话")) }
        val code = m.optInt("code", -1)
        return when {
            code == SERVICE_READY -> { ready = true; backoff = MIN_BACKOFF_MS; status("变声中"); inbox.put(Event.Changed); null }
            code == 2004 -> End(0, "存在未支付的使用记录，请先在官网完成支付")
            code == 2003 -> { status("选中的声音模型不存在，请重新选择"); End(POLL_MS) }
            code == 2001 -> retry("语音服务暂时繁忙")
            // The server message is a web translation key. Show the numeric code in the app.
            code in 2000..2999 -> { Log.w(TAG, "notice $code ${m.optString("message")}"); retry("语音服务出错（$code）") }
            m.getString("type") != "message" || code == 4000 || code == 5000 -> retry("语音服务已关闭")
            else -> null
        }
    }

    private fun listener(q: LinkedBlockingQueue<Event>) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { q.put(Event.WsOpen) }
        override fun onMessage(webSocket: WebSocket, text: String) { q.put(Event.Text(text)) }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { q.put(Event.Closed(code, reason)) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { q.put(Event.Closed(response?.code ?: -1, t.brief())) }
    }

    private fun sdp(q: LinkedBlockingQueue<Event>, done: Event?) = object : SdpObserver {
        override fun onCreateSuccess(d: SessionDescription) { q.put(Event.Created(d)) }
        override fun onSetSuccess() { done?.let(q::put) }
        override fun onCreateFailure(e: String) { q.put(Event.SdpFailed(e)) }
        override fun onSetFailure(e: String) { q.put(Event.SdpFailed(e)) }
    }

    private fun observer(q: LinkedBlockingQueue<Event>) = object : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) { q.put(Event.Candidate(c)) }
        override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { q.put(Event.State(s)) }
        override fun onTrack(t: RtpTransceiver) { (t.receiver.track() as? AudioTrack)?.addSink(sink) }
        override fun onSignalingChange(s: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
        override fun onAddStream(s: MediaStream) {}
        override fun onRemoveStream(s: MediaStream) {}
        override fun onDataChannel(d: DataChannel) {}
        override fun onRenegotiationNeeded() {}
    }

    private fun msg(type: String) = JSONObject().put("type", type)

    private fun candidate(c: IceCandidate) = msg("ice_candidate")
        .put("candidate", JSONObject().put("candidate", c.sdp).put("sdpMid", c.sdpMid).put("sdpMLineIndex", c.sdpMLineIndex))
        .toString()

    companion object {
        const val SR = 48000
        private const val TAG = "CloudSession"
        private const val SERVICE_READY = 3009
        private const val PING_MS = 10_000L
        const val POLL_MS = 20_000L
        private const val READY_TIMEOUT_MS = 60_000L
        private const val MIN_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 60_000L

        private var rtcReady = false

        @Synchronized
        private fun initRtc(app: Context) {
            if (rtcReady) return
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            rtcReady = true
        }

        // Capture already runs audio processing in the shell process.
        private fun rawAudio() = MediaConstraints().apply {
            for (k in listOf("googEchoCancellation", "googAutoGainControl", "googNoiseSuppression", "googHighpassFilter"))
                mandatory.add(MediaConstraints.KeyValuePair(k, "false"))
        }

        // Also offer UDP and TCP on port 3478 for clients that cannot negotiate TURN over TLS.
        private fun rtcConfig(ice: Convbased.Ice): PeerConnection.RTCConfiguration {
            val hosts = ice.urls.filter { it.startsWith("turn") }
                .map { it.substringAfter(':').substringBefore('?').substringBeforeLast(':') }
            val urls = (ice.urls + hosts.flatMap { listOf("turn:$it:3478?transport=udp", "turn:$it:3478?transport=tcp") }).distinct()
            val server = PeerConnection.IceServer.builder(urls)
                .apply { ice.username?.let { setUsername(it) }; ice.credential?.let { setPassword(it) } }
                .createIceServer()
            return PeerConnection.RTCConfiguration(listOf(server)).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }
        }

        /** Request mono Opus at 64 kbps with in-band FEC. */
        internal fun opusSdp(sdp: String): String {
            val lines = sdp.split("\r\n").toMutableList()
            val pt = lines.firstNotNullOfOrNull { Regex("a=rtpmap:(\\d+) opus/48000/2").find(it)?.groupValues?.get(1) } ?: return sdp
            var i = lines.indexOfFirst { it.startsWith("a=fmtp:$pt") }
            if (i < 0) { lines += "a=fmtp:$pt"; i = lines.lastIndex }
            var fmtp = lines[i].replace(Regex(";\\s*stereo=\\d"), "").replace(Regex(";\\s*maxaveragebitrate=\\d+"), "")
            fmtp += "; maxaveragebitrate=64000"
            if (!fmtp.contains("useinbandfec=1")) fmtp += "; useinbandfec=1"
            lines[i] = fmtp
            return lines.joinToString("\r\n")
        }
    }
}

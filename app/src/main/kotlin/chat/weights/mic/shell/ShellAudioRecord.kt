package chat.weights.mic.shell

import android.content.AttributionSource
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Build
import android.os.Looper
import android.os.Parcel
import android.os.Process
import chat.weights.mic.brief
import java.lang.ref.WeakReference

/**
 * Some vivo builds require an app context for AudioRecord.Builder. When it fails, use the device's
 * native_setup signature to initialize the recorder directly.
 *
 * From MicMask ShellAudioRecord (GPL-3.0, Taocrypt/MicMask@532fc47), which follows
 * scrcpy Workarounds.createAudioRecord and ShizuCallRecorder ShellWorkarounds.
 */
object ShellAudioRecord {
    const val SHELL_UID = 2000

    // Recording as UID 0 can silence other apps on realme and Xiaomi devices.
    @JvmField val REC_UID: Int = Process.myUid().let { if (it == 0) SHELL_UID else it }

    @Suppress("MissingPermission")
    fun create(source: Int, sampleRate: Int, bufBytes: Int, ctx: Context): AudioRecord {
        val built = runCatching {
            val fmt = AudioFormat.Builder().setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            val b = AudioRecord.Builder().setAudioSource(source).setAudioFormat(fmt).setBufferSizeInBytes(bufBytes)
            if (Build.VERSION.SDK_INT >= 31) runCatching { b.setContext(ctx) }
            // A newer privacy-sensitive capture (e.g. a voice call) would silence this one.
            if (Build.VERSION.SDK_INT >= 30) runCatching { b.setPrivacySensitive(false) }
            b.build()
        }
        val rec = built.getOrNull()
        if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) return rec
        rec?.release()
        val why = built.exceptionOrNull()?.brief() ?: "state=${rec?.state}"
        return try {
            viaNativeSetup(source, sampleRate, bufBytes)
        } catch (t: Throwable) {
            throw IllegalStateException("录音初始化失败（builder：$why；native_setup：${t.brief()}）")
        }
    }

    private fun field(name: String) = AudioRecord::class.java.getDeclaredField(name).apply { isAccessible = true }

    private fun viaNativeSetup(source: Int, sampleRate: Int, bufBytes: Int): AudioRecord {
        val cls = AudioRecord::class.java
        val rec = cls.getDeclaredConstructor(Long::class.javaPrimitiveType).apply { isAccessible = true }.newInstance(0L)
        field("mRecordingState").setInt(rec, AudioRecord.RECORDSTATE_STOPPED)
        field("mInitializationLooper").set(rec, Looper.myLooper() ?: Looper.getMainLooper())

        val ab = AudioAttributes.Builder()
        AudioAttributes.Builder::class.java.getMethod("setInternalCapturePreset", Int::class.javaPrimitiveType).invoke(ab, source)
        val attrs = ab.build()
        field("mAudioAttributes").set(rec, attrs)

        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val chMask = AudioFormat.CHANNEL_IN_MONO
        cls.getDeclaredMethod("audioParamCheck", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(rec, source, sampleRate, encoding)

        val setup = cls.declaredMethods.filter { it.name == "native_setup" }.maxByOrNull { it.parameterTypes.size }
            ?: throw NoSuchMethodException("native_setup")
        setup.isAccessible = true
        val pt = setup.parameterTypes

        // API 37 replaced the integer channel mask with AudioFormat.ChannelMasks.
        var channelMasks: Any? = null
        val cmType = pt.firstOrNull { !it.isPrimitive && it.name.endsWith("ChannelMasks") }
        if (cmType != null) {
            channelMasks = cmType.getDeclaredConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.newInstance(chMask, AudioFormat.CHANNEL_INVALID, AudioFormat.CHANNEL_INVALID)
            runCatching { field("mChannelMask").set(rec, channelMasks) }
        } else {
            runCatching { field("mChannelCount").setInt(rec, 1) }
            runCatching { field("mChannelMask").setInt(rec, chMask) }
        }
        cls.getDeclaredMethod("audioBuffSizeCheck", Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(rec, bufBytes)

        val srArr = intArrayOf(sampleRate)
        val session = intArrayOf(AudioManager.AUDIO_SESSION_ID_GENERATE)
        val fmt = runCatching { rec.audioFormat }.getOrDefault(encoding)
        // ChannelMasks replaces the first two integers (channelMask and channelIndexMask).
        val preInts = ArrayDeque(if (cmType != null) listOf(fmt, bufBytes) else listOf(chMask, 0, fmt, bufBytes))

        var scoped: AutoCloseable? = null
        try {
            val args = arrayOfNulls<Any>(pt.size)
            var intArrays = 0
            for (i in pt.indices) {
                val t = pt[i]
                args[i] = when {
                    i == 0 -> WeakReference(rec)
                    i == 1 -> attrs
                    t == IntArray::class.java -> if (intArrays++ == 0) srArr else session
                    t == Int::class.javaPrimitiveType -> if (intArrays < 2) (preInts.removeFirstOrNull()
                        ?: throw IllegalStateException("native_setup 参数表对不上：${sig(pt)}")) else 0
                    t == Long::class.javaPrimitiveType -> 0L
                    t == String::class.java -> ShellContext.SHELL_PKG
                    t == Parcel::class.java -> {
                        val st = attributionParcelState()
                        scoped = st
                        st.javaClass.getDeclaredMethod("getParcel").apply { isAccessible = true }.invoke(st) as Parcel
                    }
                    t == cmType -> channelMasks
                    t == Boolean::class.javaPrimitiveType -> false
                    else -> throw IllegalStateException("native_setup 有未知参数类型 ${t.name}：${sig(pt)}")
                }
            }
            if (preInts.isNotEmpty()) throw IllegalStateException("native_setup 参数表对不上：${sig(pt)}")
            val r = setup.invoke(rec, *args) as Int
            check(r == AudioRecord.SUCCESS) { "native_setup 返回 $r（${sig(pt)}）" }
        } finally {
            scoped?.close()
        }
        field("mSampleRate").setInt(rec, srArr[0])
        field("mSessionId").setInt(rec, session[0])
        field("mState").setInt(rec, AudioRecord.STATE_INITIALIZED)
        return rec
    }

    /** The caller must close the returned parcel. */
    @android.annotation.SuppressLint("NewApi")
    private fun attributionParcelState(): AutoCloseable {
        val src = AttributionSource.Builder(REC_UID).setPackageName(ShellContext.SHELL_PKG).build()
        return AttributionSource::class.java.getDeclaredMethod("asScopedParcelState")
            .apply { isAccessible = true }.invoke(src) as AutoCloseable
    }

    private fun sig(pt: Array<Class<*>>) = pt.joinToString(",", "(", ")") { it.simpleName }
}

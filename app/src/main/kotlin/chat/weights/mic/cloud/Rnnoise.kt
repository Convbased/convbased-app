package chat.weights.mic.cloud

/**
 * Runs RNNoise in place on 10 ms frames of 48 kHz mono 16-bit PCM.
 * Adds 20 ms of latency and keeps per-stream state until [close].
 */
class Rnnoise : AutoCloseable {
    private val st = create()

    fun process(pcm: ByteArray) = denoise(st, pcm)

    override fun close() = destroy(st)

    private external fun create(): Long
    private external fun denoise(st: Long, pcm: ByteArray)
    private external fun destroy(st: Long)

    private companion object {
        init {
            System.loadLibrary("denoise")
        }
    }
}

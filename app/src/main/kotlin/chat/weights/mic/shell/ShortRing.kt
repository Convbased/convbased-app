package chat.weights.mic.shell

/** Thread-safe 16-bit ring buffer that drops the oldest samples when full. */
class ShortRing(capacity: Int) {
    private val buf = ShortArray(capacity)
    private var r = 0
    private var n = 0

    @Synchronized fun size() = n

    @Synchronized fun clear() { r = 0; n = 0 }

    @Synchronized fun write(src: ShortArray, off: Int, len: Int) {
        val count = minOf(len, buf.size)
        val keep = minOf(n, buf.size - count)
        r = (r + n - keep) % buf.size
        val w = (r + keep) % buf.size
        val first = minOf(count, buf.size - w)
        System.arraycopy(src, off + len - count, buf, w, first)
        System.arraycopy(src, off + len - count + first, buf, 0, count - first)
        n = keep + count
        (this as java.lang.Object).notifyAll()
    }

    /** Reads at most [len] samples, returns how many were read. */
    @Synchronized fun read(dst: ShortArray, off: Int, len: Int): Int {
        val k = minOf(len, n)
        val first = minOf(k, buf.size - r)
        System.arraycopy(buf, r, dst, off, first)
        System.arraycopy(buf, 0, dst, off + first, k - first)
        r = (r + k) % buf.size
        n -= k
        return k
    }

    /** Drops the oldest samples so that at most [keep] remain. */
    @Synchronized fun trimTo(keep: Int) {
        val drop = (n - keep).coerceAtLeast(0)
        r = (r + drop) % buf.size
        n -= drop
    }

    /** Wait up to [timeoutMs] for a full buffer and drop stale samples to bound read latency. */
    @Synchronized fun take(dst: ShortArray, timeoutMs: Long, keep: Int): Int {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (n < dst.size) {
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            (this as java.lang.Object).wait(left)
        }
        trimTo(maxOf(keep, dst.size))
        return read(dst, 0, dst.size)
    }
}

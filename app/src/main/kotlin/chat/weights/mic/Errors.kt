package chat.weights.mic

import chat.weights.mic.cloud.Convbased
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Returns an empty string on success or a message for the active card. */
suspend fun failure(call: () -> Unit): String = withContext(Dispatchers.IO) {
    try {
        call()
        ""
    } catch (e: Convbased.ApiError) {
        e.message!!
    } catch (_: IOException) {
        "网络连接错误"
    }
}

fun Throwable.brief(): String {
    val c = generateSequence(this) { it.cause }.last()
    return c.message?.let { "${c.javaClass.simpleName}: $it" } ?: c.javaClass.simpleName
}

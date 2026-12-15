package chat.weights.mic

import android.content.Context
import java.util.UUID

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("mic", Context.MODE_PRIVATE)

    fun apiKey(ctx: Context): String = sp(ctx).getString("api_key", "")!!
    fun setApiKey(ctx: Context, key: String) = sp(ctx).edit().putString("api_key", key).apply()

    fun denoise(ctx: Context): Boolean = sp(ctx).getBoolean("denoise", false)
    fun setDenoise(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("denoise", on).apply()

    fun monitor(ctx: Context): Boolean = sp(ctx).getBoolean("monitor", false)
    fun setMonitor(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("monitor", on).apply()

    fun clientId(ctx: Context): String = sp(ctx).getString("client_id", null)
        ?: "android-${UUID.randomUUID()}".also { sp(ctx).edit().putString("client_id", it).apply() }
}

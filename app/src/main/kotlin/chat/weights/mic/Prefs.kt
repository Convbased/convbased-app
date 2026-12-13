package chat.weights.mic

import android.content.Context
import java.util.UUID

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("mic", Context.MODE_PRIVATE)

    fun apiKey(ctx: Context): String = sp(ctx).getString("api_key", "")!!
    fun setApiKey(ctx: Context, key: String) = sp(ctx).edit().putString("api_key", key).apply()

    fun clientId(ctx: Context): String = sp(ctx).getString("client_id", null)
        ?: "android-${UUID.randomUUID()}".also { sp(ctx).edit().putString("client_id", it).apply() }
}

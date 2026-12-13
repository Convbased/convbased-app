package chat.weights.mic.cloud

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class Convbased(private val apiKey: String) {
    /** A [blocking] error requires user action before the session can resume. */
    class ApiError(message: String, val blocking: Boolean) : Exception(message)

    data class Profile(val modelId: String?, val preferences: String, val realtime: Boolean)

    /** [price] is in credits per hour. */
    class Model(val id: String, val name: String, val cover: String?, val owner: String, val price: Double, val recommended: JSONObject)

    class Page(val models: List<Model>, val next: String?)

    enum class Scope(val label: String) { PUBLIC("公开"), OWNED("我的"), SHARED("分享") }

    class Ice(val urls: List<String>, val username: String?, val credential: String?)

    fun profile(): Profile =
        graphql("query { myDeviceProfile { $PROFILE } }").optJSONObject("myDeviceProfile")?.let(::profile) ?: Profile(null, "{}", realtime = true)

    fun update(modelId: String? = null, preferences: JSONObject? = null): Profile {
        val input = JSONObject().putOpt("model_id", modelId).putOpt("preferences", preferences)
        val q = "mutation(\$input: UpdateMyDeviceProfileInput!) { updateMyDeviceProfile(input: \$input) { $PROFILE } }"
        return profile(graphql(q, JSONObject().put("input", input)).getJSONObject("updateMyDeviceProfile"))
    }

    private fun profile(p: JSONObject) =
        Profile(p.text("model_id"), (p.optJSONObject("preferences") ?: JSONObject()).toString(), p.getBoolean("realtime_enabled"))

    /** Returns null if the model was removed or access was revoked. */
    fun model(id: String): Model? =
        graphql("query(\$id: String!) { model(id: \$id) { $MODEL } }", JSONObject().put("id", id)).optJSONObject("model")?.let(::model)

    fun models(scope: Scope, keyword: String, after: String?): Page {
        val filter = JSONObject().put("scope", scope.name).put("sort_by", "usage_count").put("keyword", keyword)
        val q = "query(\$filter: ModelsFilter, \$after: String) { models(after: \$after, filter: \$filter) " +
            "{ edges { node { $MODEL } } pageInfo { endCursor hasNextPage } } }"
        val r = graphql(q, JSONObject().put("filter", filter).putOpt("after", after)).getJSONObject("models")
        val edges = r.getJSONArray("edges")
        val page = r.getJSONObject("pageInfo")
        return Page(
            models = List(edges.length()) { model(edges.getJSONObject(it).getJSONObject("node")) },
            next = if (page.getBoolean("hasNextPage")) page.getString("endCursor") else null,
        )
    }

    private fun model(m: JSONObject): Model {
        val owner = m.getJSONObject("owner")
        return Model(
            id = m.getString("id"),
            name = m.getString("name"),
            cover = m.text("cover_url"),
            owner = owner.text("nickname") ?: owner.text("username") ?: "未知用户",
            price = m.getDouble(if (m.isNull("display_price")) "price" else "display_price"),
            recommended = m.optJSONObject("recommended_params") ?: JSONObject(),
        )
    }

    fun ice(): Ice {
        val s = graphql("query { rtcServers { urls username credential } }").getJSONObject("rtcServers")
        val urls = s.getJSONArray("urls")
        return Ice(List(urls.length()) { urls.getString(it) }, s.text("username"), s.text("credential"))
    }

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name).ifEmpty { null }

    /** A single-use signaling ticket for [modelId], valid for a minute. */
    fun ticket(clientId: String, modelId: String): String = call(
        "$API/signaling/ticket",
        JSONObject().put("client_id", clientId).put("scopes", JSONArray().put("realtime"))
            .put("resource", JSONObject().put("type", "vc_model").put("id", modelId)),
    ).getString("ticket")

    fun socket(ticket: String, listener: WebSocketListener): WebSocket =
        http.newWebSocket(Request.Builder().url("$SIGNALING?ticket=$ticket").build(), listener)

    private fun graphql(query: String, variables: JSONObject = JSONObject()): JSONObject =
        call(GRAPHQL, JSONObject().put("query", query).put("variables", variables)).getJSONObject("data")

    private fun call(url: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url(url).header("x-api-key", apiKey).post(body.toString().toRequestBody(JSON)).build()
        http.newCall(req).execute().use { r ->
            val text = r.body.string()
            val j = try { JSONObject(text) } catch (_: JSONException) { throw ApiError("服务器返回 HTTP ${r.code}", blocking = false) }
            // GraphQL nests error codes under errors[].extensions. REST returns them at the top level.
            val gql = j.optJSONArray("errors")?.optJSONObject(0)
            if (r.isSuccessful && gql == null) return j
            val code = gql?.optJSONObject("extensions")?.optString("code") ?: j.optString("code")
            val retryable = if (gql != null) !(code.startsWith("AUTH_") || code == "UNAUTHENTICATED" || code == "FORBIDDEN")
                else j.optBoolean("retryable", r.code >= 500)
            throw ApiError(explain(code, gql?.optString("message") ?: j.optString("detail")), blocking = !retryable)
        }
    }

    companion object {
        fun explain(code: String, detail: String) = when (code) {
            "AUTH_INVALID_CREDENTIAL", "AUTH_REQUIRED", "UNAUTHENTICATED" -> "API Key 无效"
            "AUTH_REVOKED" -> "API Key 已被撤销"
            "AUTH_EXPIRED" -> "API Key 已过期"
            "AUTH_SCOPE_FORBIDDEN" -> "这个 API Key 没有实时变声权限"
            "AUTH_RESOURCE_FORBIDDEN" -> "这个 API Key 不能使用选中的声音模型"
            "API_KEY_LIMIT_EXCEEDED" -> "这个 API Key 已达到本月额度上限"
            "QUOTA_EXCEEDED" -> "订阅用量已用尽或被其他任务占用，可等待重置、调整订阅或开启额度付费"
            "ENTITLEMENT_UNAVAILABLE" -> "订阅权益不可用，请检查订阅有效期或手动续订"
            "ENTITLEMENT_MODEL_NOT_INCLUDED" -> "该模型不在订阅内实时变声用量的适用范围，请确认已开启额度付费"
            "ENTITLEMENT_AUTHORIZATION_EXPIRED" -> "本次会话的已授权时段已结束，请重新开始"
            "INSUFFICIENT_BALANCE" -> "账户可用额度不足，请充值后重试"
            "WALLET_NOT_FOUND" -> "账户额度不可用，未继续扣费"
            else -> if (code.isEmpty()) detail else "$detail（$code）"
        }

        private const val PROFILE = "model_id preferences realtime_enabled"
        private const val MODEL = "id name cover_url price display_price recommended_params owner { nickname username }"
        private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        private const val API = "https://api.weights.chat/api"
        private const val GRAPHQL = "$API/v1/graphql"
        private const val SIGNALING = "wss://api.weights.chat/api/signaling/ws"
        private val JSON = "application/json".toMediaType()
    }
}

package chat.weights.mic.cloud

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** The UI and the service share one device profile per API key. */
class Device private constructor(private val key: String) {
    val api = Convbased(key)

    data class State(val profile: Convbased.Profile, val model: Convbased.Model?)

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state

    // Serialize reads and writes so a stale response cannot overwrite an edit.
    @Synchronized
    fun read(): Convbased.Profile {
        val p = api.profile()
        val known = _state.value?.model?.takeIf { it.id == p.modelId }
        _state.value = State(p, known ?: p.modelId?.let(api::model))
        return p
    }

    @Synchronized
    fun choose(model: Convbased.Model) {
        _state.value = State(api.update(modelId = model.id), model)
    }

    // The mutation replaces the whole preferences object. Preserve fields edited in the web console.
    @Synchronized
    fun adjust(changes: Map<String, Any>) {
        val all = JSONObject(read().preferences)
        for ((k, v) in changes) all.put(k, v)
        _state.value = _state.value!!.copy(profile = api.update(preferences = all))
    }

    companion object {
        private var last: Device? = null

        @Synchronized
        fun of(key: String): Device = last?.takeIf { it.key == key } ?: Device(key).also { last = it }
    }
}

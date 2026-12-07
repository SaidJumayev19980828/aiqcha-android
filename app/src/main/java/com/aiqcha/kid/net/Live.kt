package com.aiqcha.kid.net

import com.aiqcha.kid.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Живой журнал для админки «Мишка live»: что услышал, что сказал. Раз в секунду — на сервер. */
object Live {
    private val pending = mutableListOf<JSONObject>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    @Synchronized
    fun event(kind: String, text: String? = null, data: Map<String, Any> = emptyMap()) {
        val e = JSONObject().put("kind", kind).put("data", JSONObject(data.mapValues { it.value.toString() }))
        text?.let { e.put("text", it.take(500)) }
        pending.add(e)
        if (pending.size > 120) pending.removeAt(0)
        if (!started) {
            started = true
            scope.launch { while (true) { delay(1000); flush() } }
        }
    }

    private suspend fun flush() {
        val bear = Prefs.bearId ?: synchronized(this) { pending.clear(); return }
        val batch = synchronized(this) { pending.take(60) }
        if (batch.isEmpty()) return
        val r = Http.post("${Server.HOME}/api/v1/live/$bear", JSONObject().put("events", JSONArray(batch)), mapOf("X-Aiqcha-Key" to "dev-app-key"), 5_000)
        if (r != null && r.first < 300) synchronized(this) { repeat(minOf(batch.size, pending.size)) { pending.removeAt(0) } }
    }
}

package com.aiqcha.kid.why

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// «Почему?» с картинками: сервер сайта (POST /api/why-stream) пишет маленький мультик — фон, наклейки-актёры и шаги.
// Порт WhyScene.swift: формат сцены, чтение потока событий и загрузка наклеек.

data class WhyActor(val id: String?, val sticker: String?, val emoji: String?, val x: Double?, val y: Double?, val size: Double?, val visible: Boolean?) {
    companion object {
        fun from(o: JSONObject?) = o?.let { WhyActor(it.text("id"), it.text("sticker"), it.text("emoji"), it.number("x"), it.number("y"), it.number("size"), it.flag("visible")) }
    }
}

data class WhyAction(
    val a: String?, val id: String?, val fx: String?, val toPoint: List<Double>?, val toID: String?, val from: String?,
    val dur: Double?, val path: String?, val n: Double?, val color: String?, val scale: Double?, val sticker: String?,
    val emoji: String?, val area: List<Double>?,
) {
    companion object {
        private fun numbers(o: JSONObject, key: String): List<Double>? {
            val a = o.optJSONArray(key) ?: return null
            return (0 until a.length()).mapNotNull { a.number(it) }
        }

        fun from(o: JSONObject?) = o?.let {
            WhyAction(it.text("a"), it.text("id"), it.text("fx"), numbers(it, "to"), it.opt("to") as? String, it.text("from"),
                it.number("dur"), it.text("path"), it.number("n"), it.text("color"), it.number("scale"), it.text("sticker"),
                it.text("emoji"), numbers(it, "area"))
        }
    }
}

data class WhyStep(val say: String?, val face: String?, val bear: String?, val actions: List<WhyAction>) {
    companion object {
        fun from(o: JSONObject?) = o?.let {
            val list = it.optJSONArray("do")
            WhyStep(it.text("say"), it.text("face"), it.text("bear"),
                if (list == null) emptyList() else (0 until list.length()).mapNotNull { i -> WhyAction.from(list.optJSONObject(i)) })
        }
    }
}

sealed interface WhyEvent {
    data class Head(val bg: String, val actors: List<WhyActor>) : WhyEvent
    data class Step(val step: WhyStep, val sig: String?) : WhyEvent
    data class End(val next: String, val sig: String?) : WhyEvent
    data class Failure(val reason: String) : WhyEvent
}

object WhyStream {
    private const val URL_STREAM = "https://app.aiqcha.com/api/why-stream"

    private fun actors(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull { WhyActor.from(a.optJSONObject(it)) }

    /** Вопрос ребёнка → события сцены по мере того, как сервер их пишет. Отмена сбора обрывает запрос. */
    fun events(question: String, lang: String): Flow<WhyEvent> = callbackFlow {
        val c = URL(URL_STREAM).openConnection() as HttpURLConnection
        val job = launch(Dispatchers.IO) {
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 20_000
                c.readTimeout = 60_000
                c.doOutput = true
                c.setRequestProperty("content-type", "application/json")
                c.setRequestProperty("x-ayq", "1")
                c.setRequestProperty("accept", "text/event-stream")
                val body = JSONObject().put("q", question.take(300)).put("lang", lang).put("history", JSONArray())
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode != 200) {
                    trySend(WhyEvent.Failure("http_${c.responseCode}"))
                } else {
                    c.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            if (!isActive) break
                            if (!line.startsWith("data:")) continue
                            for (e in parse(line.substring(5))) trySend(e)
                        }
                    }
                }
            } catch (e: Exception) {
                if (isActive) trySend(WhyEvent.Failure("stream"))
            }
            close()
        }
        awaitClose { job.cancel(); runCatching { c.disconnect() } }
    }.flowOn(Dispatchers.IO)

    fun parse(payload: String): List<WhyEvent> {
        val e = try { JSONObject(payload) } catch (x: Exception) { return emptyList() }
        return when (e.text("t") ?: "") {
            "head" -> listOf(WhyEvent.Head(e.text("bg") ?: "day", actors(e.optJSONArray("actors"))))
            "step" -> WhyStep.from(e.optJSONObject("step"))?.let { listOf(WhyEvent.Step(it, e.opt("sig") as? String)) } ?: emptyList()
            "end" -> listOf(WhyEvent.End((e.text("next") ?: "").take(200), e.opt("sig") as? String))
            "error" -> listOf(WhyEvent.Failure(e.text("error") ?: "error"))
            "scene" -> {
                val scene = try { JSONObject(e.text("scene") ?: e.optString("scene")) } catch (x: Exception) { return listOf(WhyEvent.Failure("bad_scene")) }
                val sigs = e.optJSONObject("sig")
                val out = mutableListOf<WhyEvent>(WhyEvent.Head(scene.text("bg") ?: "day", actors(scene.optJSONArray("actors"))))
                val steps = scene.optJSONArray("steps")
                if (steps != null) for (i in 0 until minOf(steps.length(), 9)) {
                    val step = WhyStep.from(steps.optJSONObject(i)) ?: continue
                    out += WhyEvent.Step(step, sigs?.optString((step.say ?: "").take(280))?.takeIf { it.isNotEmpty() })
                }
                val next = (scene.text("next") ?: "").take(200)
                out += WhyEvent.End(next, sigs?.optString(next)?.takeIf { it.isNotEmpty() })
                out
            }
            else -> emptyList()
        }
    }
}

/** Картинки наклеек с сайта, в памяти. Наклейка, которая не загрузилась, просто не показывается. */
object WhyStickers {
    private const val BASE = "https://app.aiqcha.com/bear/stickers/"
    val known = setOf(
        "sun", "cloud", "raincloud", "drop", "snowflake", "rainbow", "moon", "star", "wind", "seed", "sprout", "flower",
        "tree", "apple", "leaf", "grass", "wateringcan", "bee", "fish", "bird", "butterfly", "kitten", "puppy", "chick",
        "frog", "bunny", "snail", "earth", "fullmoon", "bigsun", "rocket", "saturn", "comet", "telescope", "twinkle",
        "helmet", "toothbrush", "tooth", "bed", "waterglass", "bubbles", "duck", "clock", "porridge", "heart", "wave",
        "river", "puddle", "icecube", "boat", "tap", "tea", "bucket", "umbrella",
    )

    fun name(raw: String?): String? = raw?.lowercase()?.takeIf { it in known }

    val images = mutableStateMapOf<String, Bitmap>()
    private val loading = mutableSetOf<String>()
    private val failed = mutableMapOf<String, Int>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun load(raw: String?) {
        val name = name(raw) ?: return
        if (images.containsKey(name) || name in loading || (failed[name] ?: 0) >= 3) return
        loading += name
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try {
                    val c = URL("$BASE$name.webp").openConnection() as HttpURLConnection
                    c.connectTimeout = 20_000; c.readTimeout = 20_000
                    if (c.responseCode == 200) c.inputStream.use { BitmapFactory.decodeStream(it) } else null
                } catch (e: Exception) { null }
            }
            loading -= name
            if (bmp != null) images[name] = bmp else failed[name] = (failed[name] ?: 0) + 1
        }
    }
}

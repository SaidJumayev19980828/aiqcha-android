package com.aiqcha.kid.net

import android.util.Base64
import android.util.Log
import com.aiqcha.kid.Lang
import com.aiqcha.kid.Prefs
import org.json.JSONArray
import org.json.JSONObject

/** Ответ Мишки. */
data class TalkReply(val mode: String?, val say: String?, val face: String?, val bear: String?, val show: Boolean = false)

/**
 * Наш сервер AiQcha (Railway) и сайт как запасной — то же, что BearAPI/OurTalk/VoiceLab в iOS.
 * Ключ приложения тот же: X-Aiqcha-Key.
 */
object Server {
    const val PROD = "https://aiqcha-backend-production.up.railway.app"
    /** Адрес сервера. В отладочной сборке его можно подменить (--es server http://10.0.2.2:8080) для сквозных тестов. */
    @Volatile var HOME = PROD
        private set

    fun useServer(url: String?) { HOME = url?.trim()?.trimEnd('/')?.takeIf { it.startsWith("http") } ?: PROD }
    private const val SITE = "https://app.aiqcha.com/api/bear"
    private val key = mapOf("X-Aiqcha-Key" to "dev-app-key")
    private var skipTalkUntil = 0L

    private fun history(h: List<Pair<String, String>>) = JSONArray().apply {
        h.takeLast(12).forEach { (who, text) -> put(JSONObject().put("who", who).put("text", text.take(380))) }
    }

    /** Голос Мишки: сначала наш сервер (VoiceLab), потом сайт. Звук (mp3/wav) или null. */
    suspend fun voice(text: String, lang: Lang): ByteArray? {
        val phrase = text.trim().take(300)
        if (phrase.isEmpty()) return null
        VoiceCache.get(phrase, lang)?.let { return it }
        Http.post("$HOME/api/v1/voice", JSONObject().put("text", phrase).put("lang", lang.code), key, 40_000)?.let { (code, body) ->
            if (code == 200) audio(body)?.let { VoiceCache.put(phrase, lang, it); return it }
        }
        val r = Http.post(SITE, JSONObject().put("op", "voice").put("text", phrase).put("lang", lang.code), mapOf("x-ayq" to "1"), 40_000) ?: return null
        return audio(r.second)
    }

    private fun audio(body: String): ByteArray? = try {
        val a = JSONObject(body).optString("audio")
        val comma = a.indexOf(',')
        if (comma < 0) null else Base64.decode(a.substring(comma + 1), Base64.DEFAULT).takeIf { it.size > 100 }
    } catch (e: Exception) { null }

    /** Что сказал ребёнок (запись m4a) — распознаёт сервер сайта (VoiceLab для узбекского). */
    suspend fun hear(audio: ByteArray, lang: Lang, ms: Int): String {
        val body = JSONObject().put("op", "hear").put("audio", Base64.encodeToString(audio, Base64.NO_WRAP))
            .put("mime", "audio/m4a").put("lang", lang.code).put("durationMs", ms)
        val r = Http.post(SITE, body, mapOf("x-ayq" to "1"), 60_000) ?: return ""
        return try { JSONObject(r.second).optString("text").trim() } catch (e: Exception) { "" }
    }

    /** Ответ Мишки: наш сервер (умнее, помнит ребёнка), сайт — запасной. game — что сейчас в игре. */
    suspend fun talk(text: String, lang: Lang, history: List<Pair<String, String>>, game: String? = null): TalkReply? {
        if (System.currentTimeMillis() >= skipTalkUntil) {
            val body = JSONObject().put("text", text.take(300)).put("lang", lang.code).put("history", history(history))
            Prefs.bearId?.let { body.put("bearId", it) }
            if (!game.isNullOrBlank()) body.put("game", game.take(600))
            val r = Http.post("$HOME/api/v1/talk", body, key)
            if (r != null && r.first == 200) parse(r.second)?.let { return it }
            skipTalkUntil = System.currentTimeMillis() + if (r?.first == 503) 300_000 else 60_000
            Log.i("TALK", "our server answered ${r?.first}, the site talks")
        }
        val body = JSONObject().put("op", "talk").put("text", text.take(300)).put("lang", lang.code).put("room", "chat").put("history", history(history))
        val r = Http.post(SITE, body, mapOf("x-ayq" to "1"), 40_000) ?: return null
        return parse(r.second)
    }

    private fun parse(body: String): TalkReply? = try {
        val j = JSONObject(body)
        val say = j.optString("say").trim()
        if (say.isEmpty()) null else TalkReply(j.optString("mode"), say, j.optString("face"), j.optString("bear"), j.optBoolean("show", false))
    } catch (e: Exception) { null }

    /** Готовая сказка с картинками из библиотеки сервера (POST /api/v1/why/match); нет — null. */
    suspend fun whyMatch(question: String, lang: Lang): com.aiqcha.kid.why.Story? {
        val body = JSONObject().put("question", question.take(300)).put("lang", lang.code)
        val r = Http.post("$HOME/api/v1/why/match", body, key, 6_000) ?: return null
        if (r.first != 200) return null
        return try { com.aiqcha.kid.why.Story.from(JSONObject(r.second).optJSONObject("body")) } catch (e: Exception) { null }
    }

    /** Мишка начинает разговор сам: по имени и с тем, что помнит. */
    suspend fun open(lang: Lang, topic: String?): String? {
        val bear = Prefs.bearId ?: return null
        val body = JSONObject().put("bearId", bear).put("lang", lang.code)
        if (!topic.isNullOrBlank()) body.put("topic", topic.take(200))
        val r = Http.post("$HOME/api/v1/talk/open", body, key, 8_000) ?: return null
        return if (r.first == 200) parse(r.second)?.say else null
    }

    /** Разговор закончился: сервер запоминает, о чём поболтали. */
    suspend fun close(lang: Lang, history: List<Pair<String, String>>) {
        val bear = Prefs.bearId ?: return
        if (history.none { it.first == "child" }) return
        Http.post("$HOME/api/v1/talk/close", JSONObject().put("bearId", bear).put("lang", lang.code).put("history", history(history.takeLast(30))), key, 10_000)
    }
}

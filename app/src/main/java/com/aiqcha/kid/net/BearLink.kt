package com.aiqcha.kid.net

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aiqcha.kid.Lang
import com.aiqcha.kid.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime

/** Что велел Мишке родитель из своего приложения (поле control в GET /pairing/{id}) — как BearControl в iOS. */
data class BearControl(
    val paused: Boolean = false,
    val endSessionAt: Instant? = null,
    val startNowAt: Instant? = null,
    /** «ЧЧ:мм» по часам устройства; null — времени сна нет. */
    val sleepAt: String? = null,
    val volume: Int = 80,
    val music: Boolean = true,
    /** «Только общение»: занятий нет, Мишка только разговаривает. */
    val talkOnly: Boolean = false,
) {
    /** Время сна: от sleepAt до 06:00 утра по часам устройства. */
    fun asleep(now: LocalTime = LocalTime.now()): Boolean {
        val start = minutes(sleepAt ?: return false) ?: return false
        val current = now.hour * 60 + now.minute
        val morning = 6 * 60
        return if (start >= morning) current >= start || current < morning else current in start until morning
    }

    fun toJson(): JSONObject = JSONObject().put("volume", volume).put("music", music).apply {
        sleepAt?.let { put("sleepAt", it) }
        endSessionAt?.let { put("endSessionAt", it.toString()) }
    }

    companion object {
        fun from(json: JSONObject?): BearControl {
            json ?: return BearControl()
            return BearControl(
                paused = json.optBoolean("paused", false),
                endSessionAt = instant(json.optString("endSessionAt")),
                startNowAt = instant(json.optString("startNowAt")),
                sleepAt = json.optString("sleepAt").takeIf { minutes(it) != null },
                volume = json.optInt("volume", 80).coerceIn(0, 100),
                music = json.optBoolean("music", true),
                talkOnly = json.optBoolean("talkOnly", false),
            )
        }

        fun minutes(clock: String): Int? {
            val p = clock.split(":")
            val h = p.getOrNull(0)?.toIntOrNull() ?: return null
            val m = p.getOrNull(1)?.toIntOrNull() ?: return null
            return if (h in 0..23 && m in 0..59) h * 60 + m else null
        }

        private fun instant(text: String?): Instant? =
            if (text.isNullOrBlank()) null else try { Instant.parse(text.replace(Regex("\\.\\d+"), "")) } catch (e: Exception) { null }
    }
}

/** Громкость приложения: каждый проигрыватель берёт её отсюда, когда начинает звук. */
object Loudness {
    @Volatile var level = 1f
    @Volatile var music = true
}

/**
 * Связь с сервером AiQcha — порт BearLink из iOS (Pairing.swift). Устройство просит код из 6 цифр,
 * родитель вводит его в приложении «AiQcha для родителей», и сервер сообщает, какой Мишка здесь живёт,
 * открыты ли занятия (access) и что велел родитель (control).
 */
object BearLink {
    sealed interface State {
        data object Unpaired : State
        data class Waiting(val code: String) : State
        data class Paired(val nickname: String) : State
    }

    var state by mutableStateOf<State>(State.Unpaired)
        private set
    var offline by mutableStateOf(false)
        private set
    /** DEMO — портал; PLAN — занятия по плану (подписка). */
    var access by mutableStateOf("DEMO")
        private set
    var childLang by mutableStateOf<Lang?>(null)
        private set
    var control by mutableStateOf(BearControl())
        private set

    val paired: Boolean get() = Prefs.bearId != null
    val shortBearId: String get() = Prefs.bearId?.take(8) ?: ""

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null
    private var parentsWatching = false
    private val launched = System.currentTimeMillis()

    /** Запуск приложения: восстановить связку и начать спрашивать сервер. */
    fun wake() {
        if (Prefs.bearId != null) {
            state = State.Paired(Prefs.get("pairedNickname") ?: "")
            access = Prefs.get("access") ?: "DEMO"
            childLang = Lang.entries.firstOrNull { it.code == Prefs.get("pairedLang") }
            // громкость, музыка и время сна помнятся между запусками; пауза — нет
            control = BearControl.from(Prefs.get("control")?.let { runCatching { JSONObject(it) }.getOrNull() }).copy(paused = false)
        }
        applyLoudness()
        if (loop != null) return
        loop = scope.launch {
            while (isActive) {
                check()
                val early = System.currentTimeMillis() - launched < 120_000
                delay(if (parentsWatching) 3_000 else if (paired) (if (early) 5_000 else 10_000) else 30_000)
            }
        }
    }

    /** Мишка отдыхает: пауза от родителя или время сна. */
    fun resting(): Boolean = paired && (control.paused || control.asleep())

    val talkOnly: Boolean get() = paired && control.talkOnly

    /** Родитель нажал «Начать уроки», и это нажатие ещё не обработано (не старше 10 минут и не раньше запуска). */
    fun pendingStartNow(): Instant? {
        if (!paired) return null
        val at = control.startNowAt ?: return null
        val handled = Prefs.get("startNowHandled")?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.EPOCH
        val now = Instant.now()
        if (!at.isAfter(handled) || at.isBefore(now.minusSeconds(600)) || at.isBefore(Instant.ofEpochMilli(launched).minusSeconds(120))) return null
        return at
    }

    fun startNowHandled(at: Instant) { Prefs.put("startNowHandled", at.toString()) }

    fun parentsOpened() {
        parentsWatching = true
        scope.launch { check() }
    }

    fun parentsClosed() { parentsWatching = false }

    /** «Подключить заново»: устройство забывает Мишку и сразу просит новый код. */
    fun pairAgain() {
        Log.i("PAIRING", "pair again: device forgets bear $shortBearId")
        forget()
        scope.launch { requestCode() }
    }

    private fun applyLoudness() {
        Loudness.level = if (paired) control.volume / 100f else 1f
        Loudness.music = if (paired) control.music else true
    }

    private suspend fun check() {
        val pairing = Prefs.get("pairingId")
        if (pairing.isNullOrEmpty()) {
            if (parentsWatching) requestCode()
            return
        }
        val r = call("GET", "/pairing/$pairing")
        if (r == null) { offline = true; return }
        offline = false
        val (status, json) = r
        if (status == 404) {                      // родитель отвязал устройство или удалил ребёнка
            forget()
            if (parentsWatching) requestCode()
            return
        }
        if (status != 200) return
        when (json.optString("status")) {
            "PAIRED" -> {
                val nickname = json.optString("nickname")
                val bear = json.optString("bearId")
                if (bear.length == 36) Prefs.bearId = bear
                Prefs.put("pairedNickname", nickname)
                state = State.Paired(nickname)
                access = json.optString("access").ifEmpty { "DEMO" }
                Prefs.put("access", access)
                Lang.entries.firstOrNull { it.code == json.optString("lang").lowercase() }?.let {
                    childLang = it
                    Prefs.put("pairedLang", it.code)
                }
                val told = BearControl.from(json.optJSONObject("control"))
                if (told != control) control = told
                applyLoudness()
                Prefs.put("control", told.toJson().toString())
            }
            "WAITING" -> state = State.Waiting(json.optString("code"))
            else -> {                               // код устарел
                forget()
                if (parentsWatching) requestCode()
            }
        }
    }

    private suspend fun requestCode() {
        val r = call("POST", "/pairing", JSONObject().put("platform", "ANDROID").put("deviceKind", "Android"))
        if (r == null) { offline = true; return }
        offline = false
        val (status, json) = r
        val id = json.optString("pairingId")
        val code = json.optString("code")
        if (status != 201 || id.isEmpty() || code.isEmpty()) return
        Prefs.put("pairingId", id)
        state = State.Waiting(code)
    }

    private fun forget() {
        listOf("pairingId", "pairedNickname", "access", "pairedLang", "control").forEach { Prefs.put(it, null) }
        Prefs.bearId = null
        childLang = null
        access = "DEMO"
        control = BearControl()
        state = State.Unpaired
        applyLoudness()
    }

    private suspend fun call(method: String, path: String, body: JSONObject? = null): Pair<Int, JSONObject>? {
        val url = "${Server.HOME}/api/v1$path"
        val key = mapOf("X-Aiqcha-Key" to "dev-app-key")
        val r = if (method == "GET") Http.get(url, key, 6_000) else Http.post(url, body ?: JSONObject(), key, 6_000)
        r ?: return null
        val json = runCatching { JSONObject(r.second) }.getOrElse { JSONObject() }
        return r.first to json
    }
}

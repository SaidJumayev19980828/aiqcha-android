package com.aiqcha.kid

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiqcha.kid.audio.Ear
import com.aiqcha.kid.audio.VoicePlayer
import com.aiqcha.kid.net.BearLink
import com.aiqcha.kid.net.Live
import com.aiqcha.kid.net.Server
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Порталы полянки — как в iOS (Portal). center — центр портала на world.jpg (доли ширины и высоты). */
enum class Portal(val background: String, val clip: String, val cx: Float, val cy: Float) {
    GAMES("playroom.jpg", "Cheer_with_Both_Hands", 0.145f, 0.47f),
    CARTOONS("room.jpg", "Happy_Sway_Standing", 0.380f, 0.47f),
    LESSONS("classroom.jpg", "Talk_with_Right_Hand_Open", 0.620f, 0.47f),
    WHY("", "Confused_Scratch", 0.854f, 0.47f),
    CHAT("room.jpg", "Listening_Gesture", -1f, -1f);

    val voice: String get() = "p_" + name.lowercase()
}

sealed interface Screen {
    data object Language : Screen
    data object Glade : Screen
    data class Room(val portal: Portal) : Screen
    /** Мишка отдыхает: пауза от родителя или время сна. */
    data object Rest : Screen
}

/** Состояние детского приложения — порт AppModel.swift (по частям). */
class AppModel : ViewModel() {
    var screen by mutableStateOf<Screen>(Screen.Language)
        private set
    var lang by mutableStateOf(Lang.UZ)
        private set
    /** Клип 3D-мишки (имя анимации в bear.glb). */
    var clip by mutableStateOf("Idle_9")
    var listening by mutableStateOf(false)
        private set
    /** Видео-мишка на экране языка: idle, wave, happy. */
    var stageClip by mutableStateOf("idle")
    /** Открыт экран «Для родителей». */
    var parentsOpen by mutableStateOf(false)

    private lateinit var voice: VoicePlayer
    private lateinit var ear: Ear
    private var talkJob: Job? = null

    fun attach(context: Context) {
        if (::voice.isInitialized) return
        voice = VoicePlayer(context)
        ear = Ear(context)
        Prefs.lang?.let { lang = it }
        BearLink.wake()
        // раз в секунду: что велел родитель — пауза и сон, «только общение», язык ребёнка
        viewModelScope.launch {
            while (isActive) {
                follow()
                delay(1000)
            }
        }
    }

    private var talkOnlyOn = false

    private fun follow() {
        BearLink.childLang?.let { if (it != lang && screen != Screen.Language) { lang = it; Prefs.lang = it } }
        if (BearLink.resting()) {
            if (screen != Screen.Rest) {
                stopTalking(); voice.stop(); talkOnlyOn = false
                go(Screen.Rest)
            }
            return
        }
        if (screen == Screen.Rest) {
            go(if (Prefs.lang == null) Screen.Language else Screen.Glade)
            stageClip = "idle"
            clip = "Idle_9"
        }
        if (BearLink.talkOnly) {
            if (screen != Screen.Room(Portal.CHAT) && screen != Screen.Language) enterTalkOnly()
            return
        }
        if (talkOnlyOn) {                       // родитель выключил «только общение» — снова порталы
            talkOnlyOn = false
            Live.event("state", "только общение выключено")
            if (screen == Screen.Room(Portal.CHAT)) backToGlade()
        }
    }

    /** Родитель включил «только общение»: сразу в комнату разговора, порталов нет. */
    private fun enterTalkOnly() {
        Live.event("state", "только общение")
        talkOnlyOn = true
        voice.stop()
        go(Screen.Room(Portal.CHAT))
        clip = Portal.CHAT.clip
        startTalking()
    }

    // MARK: голос

    suspend fun say(text: String) {
        Live.event("say", text)
        val data = Server.voice(text, lang) ?: return
        voice.play(data)
    }

    private suspend fun sayAsset(base: String) = voice.asset("${lang.code}_$base.mp3")

    // MARK: переходы

    fun pick(l: Lang) {
        lang = l
        Prefs.lang = l
        stageClip = "wave"
        viewModelScope.launch {
            sayAsset("hello")
            go(Screen.Glade)
            sayAsset("where")
        }
    }

    fun enter(p: Portal) {
        voice.stop()
        go(Screen.Room(p))
        clip = p.clip
        viewModelScope.launch { sayAsset(p.voice) }
        if (p == Portal.CHAT) startTalking()
    }

    fun backToGlade() {
        if (BearLink.talkOnly) return            // «только общение»: из разговора не уходим
        stopTalking()
        voice.stop()
        clip = "Idle_9"
        go(Screen.Glade)
    }

    private fun go(s: Screen) {
        screen = s
        Live.event("screen", s.toString())
    }

    // MARK: разговор (комната «поболтать») — как talkLoop в iOS

    private fun startTalking() {
        talkJob?.cancel()
        talkJob = viewModelScope.launch {
            val history = mutableListOf<Pair<String, String>>()
            val opener = Server.open(lang, null)
                ?: if (lang == Lang.UZ) "Keling, gaplashamiz! Menga biror narsa ayt!" else "Давай поболтаем! Расскажи мне что-нибудь!"
            delay(1200)
            clip = "Talk_with_Hands_Open"
            say(opener)
            history += "bear" to opener
            var exchanges = 0
            var quietSince = System.currentTimeMillis()
            while (isActive && screen == Screen.Room(Portal.CHAT)) {
                clip = "Listening_Gesture"
                listening = true
                val heard = ear.listen(wait = 25.0)
                listening = false
                if (!isActive) break
                if (heard == null) {
                    if (System.currentTimeMillis() - quietSince > 25_000) {
                        if (!BearLink.talkOnly) break
                        // «только общение»: Мишка не уходит, а изредка зовёт поболтать
                        quietSince = System.currentTimeMillis()
                        clip = "Wave_One_Hand"
                        say(if (lang == Lang.UZ) "Men shu yerdaman! Gaplashgim kelsa, ayt-chi!" else "Я тут! Захочешь поболтать — скажи!")
                    }
                    continue
                }
                val text = Server.hear(heard.first, lang, heard.second)
                Live.event(if (text.isEmpty()) "silence" else "stt", text.ifEmpty { "не разобрал слов" }, mapOf("room" to "chat"))
                if (text.isEmpty()) {
                    say(if (lang == Lang.UZ) "Voy, eshitmay qoldim! Yana bir marta ayt-chi." else "Ой, я не расслышал! Скажи ещё раз!")
                    continue
                }
                quietSince = System.currentTimeMillis()
                clip = "Confused_Scratch"
                val reply = Server.talk(text, lang, history)
                val line = reply?.say ?: (if (lang == Lang.UZ) "Voy, qiziq! Yana ayt-chi!" else "Ой, как интересно! Расскажи ещё!")
                history += "child" to text
                history += "bear" to line
                clip = gesture(reply?.bear)
                say(line)
                exchanges++
                if (exchanges >= 10 && !BearLink.talkOnly) break
            }
            listening = false
            viewModelScope.launch { Server.close(lang, history) }
            if (screen == Screen.Room(Portal.CHAT) && !BearLink.talkOnly) {
                say(if (lang == Lang.UZ) "Gaplashganimiz zo‘r bo‘ldi! Endi o‘ynaymiz!" else "Здорово поболтали! Пойдём играть!")
                backToGlade()
            }
        }
    }

    private fun stopTalking() {
        talkJob?.cancel(); talkJob = null
        listening = false
    }

    private fun gesture(bear: String?): String = when (bear) {
        "wow", "joy", "cheer" -> "Cheer_with_Both_Hands"
        "nod" -> "Agree_Gesture"
        "shrug" -> "Shrug"
        "dance" -> "Joyful_Dance_with_Hand_Sway"
        "jazz" -> "Jazz_Hands"
        "wave" -> "Wave_One_Hand"
        "think" -> "Confused_Scratch"
        "heart" -> "Happy_Sway_Standing"
        else -> "Talk_with_Hands_Open"
    }

    override fun onCleared() {
        stopTalking()
        if (::voice.isInitialized) voice.stop()
        Log.i("AiQcha", "model cleared")
    }
}

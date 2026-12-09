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
import com.aiqcha.kid.why.Story
import com.aiqcha.kid.why.StoryLibrary
import com.aiqcha.kid.why.WhyEvent
import com.aiqcha.kid.why.WhyStage
import com.aiqcha.kid.why.WhyStep
import com.aiqcha.kid.why.WhyStickers
import com.aiqcha.kid.why.WhyStoryState
import com.aiqcha.kid.why.WhyStream
import com.aiqcha.kid.why.WhyTile
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.coroutineContext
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
    /** Демо на сегодня закончилось: «Мёд закончился» (см. ui/Honey.kt). */
    data object Honey : Screen
    /** Программа (подписка): Мишка ждёт следующего занятия, порталов нет. */
    data object Wait : Screen
    /** Идёт занятие по плану. */
    data class Plan(val session: com.aiqcha.kid.plan.PlanSessionData) : Screen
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
        app = context.applicationContext
        com.aiqcha.kid.ui.DemoHoney.init(app)
        voice = VoicePlayer(context)
        ear = Ear(context)
        Prefs.lang?.let { lang = it }
        StoryLibrary.init(context)
        BearLink.wake()
        if (planAccess && Prefs.lang != null) { BearLink.childLang?.let { lang = it }; screen = Screen.Wait }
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
            go(if (planAccess) Screen.Wait else if (Prefs.lang == null) Screen.Language else Screen.Glade)
            stageClip = "idle"
            clip = "Idle_9"
        }
        if (BearLink.talkOnly) {
            if (screen != Screen.Room(Portal.CHAT) && screen != Screen.Language && screen !is Screen.Plan) enterTalkOnly()
            return
        }
        if (talkOnlyOn) {                       // родитель выключил «только общение» — снова порталы или программа
            talkOnlyOn = false
            Live.event("state", "только общение выключено")
            if (screen == Screen.Room(Portal.CHAT)) { stopTalking(); if (planAccess) enterProgram() else backToGlade() }
            return
        }
        // «Начать уроки» действует только на экране ожидания: в другое время нажатие гасится
        if (screen != Screen.Wait) BearLink.pendingStartNow()?.let { BearLink.startNowHandled(it) }
        if (planAccess) {
            // подписка есть: демо заканчивается; из комнаты ребёнка не выдёргиваем — ждём, пока он выйдет на полянку
            if (screen == Screen.Glade || screen == Screen.Honey || (screen == Screen.Language && Prefs.lang != null)) {
                honeyAskParents = false
                enterProgram()
            }
        } else if (screen == Screen.Wait) {
            go(Screen.Language)                 // подписки больше нет или устройство отвязали: снова демо
        } else {
            followHoney()
        }
    }

    // MARK: горшочек мёда — 20 минут демо в сутки (как followHoney в iOS)

    /** Взрослый нажал «Оформить подписку» на привязанном устройстве: подсказка про приложение родителей. */
    var honeyAskParents by mutableStateOf(false)
    private var honeyEmptySince = 0L
    private var lastHoneyTick = 0L

    private var honeySynced = 0L
    private var honeySyncing = false

    /** Раз в 10 секунд игры (и раз в 30 секунд на экране мёда) — сверка с сервером: время считает он. */
    private fun syncHoney(playing: Boolean) {
        val now = System.currentTimeMillis()
        if (honeySyncing || now - honeySynced < (if (playing) 10_000 else 30_000)) return
        honeySyncing = true; honeySynced = now
        viewModelScope.launch { com.aiqcha.kid.ui.DemoHoney.sync(playing); honeySyncing = false }
    }

    private fun followHoney() {
        val now = System.currentTimeMillis()
        val step = if (lastHoneyTick == 0L) 1L else ((now - lastHoneyTick) / 1000).coerceIn(0, 5)
        lastHoneyTick = now
        when (screen) {
            Screen.Glade, is Screen.Room -> {
                syncHoney(true)
                com.aiqcha.kid.ui.DemoHoney.spend(step)
                if (!com.aiqcha.kid.ui.DemoHoney.empty) { honeyEmptySince = 0; return }
                if (screen is Screen.Room) {
                    if (honeyEmptySince == 0L) honeyEmptySince = now
                    if (now - honeyEmptySince < com.aiqcha.kid.ui.DemoHoney.GRACE_MS) return
                }
                enterHoney()
            }
            Screen.Honey -> if (com.aiqcha.kid.ui.DemoHoney.empty) syncHoney(false) else {
                honeyAskParents = false
                stopTalking()
                go(if (Prefs.lang == null) Screen.Language else Screen.Glade)
            }
            else -> {}
        }
    }

    private fun enterHoney() {
        honeyEmptySince = 0
        stopTalking(); voice.stop()
        clip = "Idle_9"
        Live.event("state", "демо на сегодня закончилось (мёд)")
        go(Screen.Honey)
        talkJob = viewModelScope.launch {
            delay(800)
            if (screen == Screen.Honey) say(com.aiqcha.kid.ui.DemoHoney.bearLine(lang))
        }
    }

    // MARK: программа (занятия по плану) — как enterProgram / startPlan / leavePlan в iOS

    val planAccess get() = BearLink.paired && BearLink.access == "PLAN"
    /** Раньше этого времени следующее занятие не начинается: у ребёнка перерыв. */
    var planBreakUntil = 0L
        private set
    var greeted = false
    val doneToday get() = Prefs.get("planDoneDay") == java.time.LocalDate.now().toString()

    private fun enterProgram() {
        Live.event("state", "программа")
        stopTalking()
        BearLink.childLang?.let { lang = it }
        clip = "Idle_9"
        go(Screen.Wait)
    }

    fun startPlan(session: com.aiqcha.kid.plan.PlanSessionData) {
        if (screen != Screen.Wait || BearLink.talkOnly) return
        voice.stop()
        go(Screen.Plan(session))
    }

    fun leavePlan(breakMinutes: Double) {
        Prefs.put("planDoneDay", java.time.LocalDate.now().toString())
        planBreakUntil = System.currentTimeMillis() + (breakMinutes * 60_000).toLong()
        clip = "Idle_9"
        whyStage = null; whyStory = null
        if (screen is Screen.Plan) go(if (planAccess) Screen.Wait else Screen.Language)
    }

    /** Занятие-пример без сервера (для проверки в облачной сборке). */
    fun planDemo() {
        greeted = true
        Prefs.lang?.let { lang = it }
        go(Screen.Plan(com.aiqcha.kid.plan.PlanSessionData.sample()))
    }

    suspend fun sayLine(text: String) = say(text)
    suspend fun hello() = sayAsset("hello")

    /** Родитель включил «только общение»: сразу в комнату разговора, порталов нет. */
    private fun enterTalkOnly() {
        Live.event("state", "только общение")
        talkOnlyOn = true
        voice.stop()
        go(Screen.Room(Portal.CHAT))
        clip = Portal.CHAT.clip
        startTalking(Portal.CHAT)
    }

    // MARK: голос

    suspend fun say(text: String) {
        Live.event("say", text)
        speakingNow = true; facing = 0f
        try {
            val data = Server.voice(text, lang) ?: return
            voice.play(data)
        } finally { speakingNow = false }
    }

    // MARK: Мишка сам ходит по комнате разговора (как startRoaming в iOS)

    /** Где Мишка стоит в комнате разговора (доля ширины), насколько ушёл вглубь (0…1), куда повёрнут (градусы). */
    var roamX by mutableStateOf(0.5f)
        private set
    var roamDepth by mutableStateOf(0f)
        private set
    var roamMs by mutableStateOf(400)
        private set
    var facing by mutableStateOf(0f)
        private set
    var bearHidden by mutableStateOf(false)
        private set
    private var speakingNow = false
    private var roamJob: Job? = null

    private data class RoomSpot(val name: String, val x: Float, val depth: Float, val face: Float, val clip: String, val seconds: Long, val hide: Boolean = false)

    private val spots = listOf(
        RoomSpot("окно", 0.5f, 1f, 180f, "Look_Around_Dumbfounded", 4000),
        RoomSpot("домик", 0.27f, 0.62f, 160f, "walk", 3500, hide = true),
        RoomSpot("ковёр", 0.47f, 0.32f, 0f, "happy_jump_m", 2600),
        RoomSpot("игрушки", 0.82f, 0.55f, 120f, "Confused_Scratch", 3500),
        RoomSpot("кроватка", 0.76f, 0.8f, 150f, "Shrug", 3000),
        RoomSpot("полка", 0.13f, 0.42f, -110f, "Look_Around_Dumbfounded", 3500),
        RoomSpot("танец", 0.5f, 0.15f, 0f, "Joyful_Dance_with_Hand_Sway", 4000),
    )

    private val calm get() = !speakingNow && whyStage == null && whyStory == null && clip in setOf("Idle_9", "Listening_Gesture", "Happy_Sway_Standing")

    private fun startRoaming() {
        roamJob?.cancel()
        roamX = 0.5f; roamDepth = 0f; facing = 0f; bearHidden = false
        roamJob = viewModelScope.launch {
            delay(4000)
            var last = ""
            while (isActive && screen == Screen.Room(Portal.CHAT)) {
                delay((6000L..11000L).random())
                if (screen != Screen.Room(Portal.CHAT)) return@launch
                if (!calm) continue
                if (kotlin.random.Random.nextBoolean()) {
                    Live.event("walk", "гуляет по комнате")
                    if (!walk(0.3f + kotlin.random.Random.nextFloat() * 0.4f, kotlin.random.Random.nextFloat() * 0.45f)) continue
                    facing = 0f
                } else {
                    var spot = spots.random()
                    if (spot.name == last) spot = spots.first { it.name != last }
                    last = spot.name
                    Live.event("walk", "идёт: " + spot.name)
                    if (!walk(spot.x, spot.depth)) continue
                    facing = spot.face
                    if (spot.hide) {
                        bearHidden = true
                        delay(spot.seconds)
                        facing = 0f
                        bearHidden = false
                        clip = "Big_Wave_Hello"
                        delay(2400)
                    } else {
                        delay(450)
                        clip = spot.clip
                        delay(spot.seconds)
                    }
                    if (!(calm || clip == spot.clip || clip == "Big_Wave_Hello")) continue
                    walk(0.38f + kotlin.random.Random.nextFloat() * 0.24f, kotlin.random.Random.nextFloat() * 0.12f)
                    facing = 0f
                }
                if ((clip == "walk" || !calm) && !speakingNow) clip = if (listening) "Listening_Gesture" else "Idle_9"
            }
        }
    }

    /** Пройти по полу к точке. false — по пути заговорил, прогулка оборвана. */
    private suspend fun walk(x: Float, depth: Float): Boolean {
        val dx = x - roamX; val dd = depth - roamDepth
        val distance = kotlin.math.sqrt(dx * dx + dd * dd * 0.45f)
        if (distance <= 0.03f) return true
        facing = Math.toDegrees(kotlin.math.atan2(dx.toDouble(), -dd * 0.7)).toFloat()
        clip = "walk"
        delay(280)
        val ms = (distance * 6500).toLong()
        roamMs = ms.toInt()
        roamX = x; roamDepth = depth
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            delay(150)
            if (speakingNow) { return false }
        }
        return true
    }

    private fun stopRoaming() {
        roamJob?.cancel(); roamJob = null
        facing = 0f; bearHidden = false
        if (clip == "walk") clip = "Idle_9"
        roamMs = 400; roamX = 0.5f; roamDepth = 0f
    }

    // MARK: для игр

    private lateinit var app: Context

    /** Файл из assets или null. */
    fun assetBytes(name: String): ByteArray? = try { app.assets.open(name).use { it.readBytes() } } catch (e: Exception) { null }

    /** Голос Мишки по тексту (кэш, потом сервер), без воспроизведения. */
    suspend fun voiceData(text: String): ByteArray? = Server.voice(text, lang)

    suspend fun playVoice(data: ByteArray) = voice.play(data)

    fun stopVoice() = voice.stop()

    /** Слушает ребёнка в игре: текст или null. */
    suspend fun hearChild(wait: Double, pause: Double, longest: Double): String? {
        listening = true
        val heard = try { ear.listen(wait = wait, pause = pause, longest = longest) } finally { listening = false }
        heard ?: return null
        return Server.hear(heard.first, lang, heard.second).trim().ifEmpty { null }
    }

    private suspend fun sayAsset(base: String) = voice.asset("${lang.code}_$base.mp3")

    // MARK: переходы

    fun pick(l: Lang) {
        lang = l
        Prefs.lang = l
        stageClip = "wave"
        greeted = true
        viewModelScope.launch {
            sayAsset("hello")
            if (planAccess) { enterProgram(); return@launch }
            com.aiqcha.kid.ui.DemoHoney.sync(false)          // после переустановки на устройстве горшочек «полный»: спросим сервер
            if (com.aiqcha.kid.ui.DemoHoney.empty) { enterHoney(); return@launch }   // мёд на сегодня уже съеден
            go(Screen.Glade)
            sayAsset("where")
        }
    }

    fun enter(p: Portal) {
        voice.stop()
        go(Screen.Room(p))
        clip = p.clip
        viewModelScope.launch { sayAsset(p.voice) }
        if (p == Portal.CHAT || p == Portal.WHY) startTalking(p)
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

    // MARK: разговор (комната «поболтать» и «Почему?») — как talkLoop в iOS

    /** Мультик «Почему?» на экране (сцена с наклейками), сказка с картинками и картинки-вопросы. */
    var whyStage by mutableStateOf<WhyStage?>(null)
        private set
    var whyStory by mutableStateOf<WhyStoryState?>(null)
        private set
    var whyIdeas by mutableStateOf<List<WhyTile>>(emptyList())
        private set
    private var storyPicked: Int? = null
    private var gestureJob: Job? = null

    private fun startTalking(room: Portal = Portal.CHAT, first: String? = null) {
        talkJob?.cancel()
        talkJob = viewModelScope.launch { talkLoop(room, first) }
        if (room == Portal.CHAT) startRoaming()
    }

    /** Ребёнок нажал на картинку-вопрос: Мишка перестаёт слушать и рассказывает про неё. */
    fun askIdea(tile: WhyTile) {
        if (screen != Screen.Room(Portal.WHY)) return
        talkJob?.cancel()
        voice.stop(); listening = false
        whyIdeas = emptyList()
        startTalking(Portal.WHY, tile.q)
    }

    /** Ребёнок нажал на картинку в вопросе-проверке. */
    fun storyPick(n: Int) {
        if (whyStory?.quiz == true && whyStory?.picked == null) storyPicked = n
    }

    private suspend fun talkLoop(room: Portal, first: String?) {
        val uz = lang == Lang.UZ
        val why = room == Portal.WHY
        var queued = first
        if (queued == null) delay(1400)                // «Почему?» / «Bolalar xonasi!» договорено
        val history = mutableListOf<Pair<String, String>>()
        if (queued == null) {
            val opener = if (why) {
                if (uz) "Mendan xohlagan narsangni so‘ra! Nega osmon ko‘k? Nega mushuk xurillaydi?" else "Спроси меня о чём хочешь! Почему небо голубое? Почему кошка мурлычет?"
            } else {
                Server.open(lang, null) ?: if (uz) "Keling, gaplashamiz! Menga biror narsa ayt!" else "Давай поболтаем! Расскажи мне что-нибудь!"
            }
            if (why) whyIdeas = WhyTile.starters(lang)
            clip = "Talk_with_Hands_Open"
            say(opener)
            if (!why) history += "bear" to opener
        }
        val patience = if (why) 60_000L else 40_000L
        var exchanges = 0
        var misses = 0
        var quietSince = System.currentTimeMillis()
        while (coroutineContext.isActive && screen == Screen.Room(room)) {
            var text: String
            val q = queued
            if (q != null) {
                queued = null; text = q; clip = "Confused_Scratch"
            } else {
                if (System.currentTimeMillis() - quietSince > patience) {
                    if (why || !BearLink.talkOnly) break
                    // «только общение»: Мишка не уходит, а изредка зовёт поболтать
                    quietSince = System.currentTimeMillis()
                    clip = "Wave_One_Hand"
                    say(if (uz) "Men shu yerdaman! Gaplashgim kelsa, ayt-chi!" else "Я тут! Захочешь поболтать — скажи!")
                    continue
                }
                if (why && whyIdeas.isEmpty()) whyIdeas = WhyTile.starters(lang)
                clip = "Listening_Gesture"
                listening = true
                val heard = ear.listen(wait = 25.0)
                listening = false
                if (!coroutineContext.isActive) break
                heard ?: continue
                clip = "Confused_Scratch"
                text = Server.hear(heard.first, lang, heard.second)
                Live.event(if (text.isEmpty()) "silence" else "stt", text.ifEmpty { "не разобрал слов" }, mapOf("room" to room.name.lowercase()))
                quietSince = System.currentTimeMillis()
            }
            text = text.trim()
            if (text.length < 2) {
                misses++
                if (misses == 1) say(if (uz) "Voy, eshitmay qoldim! Yana bir marta ayt-chi?" else "Ой, я не расслышал! Скажи ещё разочек?")
                else if (misses >= 3) {
                    misses = 0
                    say(if (why) (if (uz) "Mendan so‘rab ko‘r: nega yomg‘ir yog‘adi?" else "Спроси меня: почему идёт дождь?")
                        else (if (uz) "Sen qaysi hayvonni yaxshi ko‘rasan?" else "А какое животное ты любишь?"))
                }
                quietSince = System.currentTimeMillis()
                continue
            }
            misses = 0
            Live.event("heard", text, mapOf("lang" to lang.code))
            if (why) {
                whyIdeas = emptyList()
                // на частые вопросы есть готовая сказка с картинками; иначе — мультик с сервера
                val book = StoryLibrary.match(text)
                if (book != null) { tellStory(book); break }
                when (explain(text)) {
                    WhyResult.TOLD -> break
                    WhyResult.TIRED -> {
                        say(if (uz) "Bugun ko‘p gaplashdik, men biroz charchadim. Ertaga yana so‘ra!" else "Мы сегодня много говорили, я немножко устал. Спроси меня завтра!")
                        break
                    }
                    WhyResult.FAILED -> {}
                }
            }
            val reply = Server.talk(text, lang, history)
            val line = reply?.say ?: (if (uz) "Voy, adashib ketdim! Yana bir marta ayt." else "Ой, я запутался! Скажи ещё разок.")
            history += "child" to text
            history += "bear" to line
            Live.event("reply", line, mapOf("mode" to (reply?.mode ?: "-")))
            clip = gesture(reply?.bear)
            com.aiqcha.kid.ui.BearFace.feel(reply?.face, 8.0)
            say(line)
            exchanges++
            // «Почему небо голубое?» — Мишка сказал «сейчас покажу» и показывает картинками, потом разговор продолжается
            if (!why && reply?.show == true && showPicture(text)) {
                val more = if (uz) "Yana nimani bilmoqchisan?" else "А что ещё ты хочешь узнать?"
                history += "bear" to more
                clip = "Talk_with_Hands_Open"
                say(more)
                quietSince = System.currentTimeMillis()
            }
            if (why) break                                  // в «Почему?» один рассказ — и на полянку
            if (exchanges >= 10 && !BearLink.talkOnly) break
        }
        listening = false
        if (!why && history.any { it.first == "child" }) viewModelScope.launch { Server.close(lang, history) }
        if (screen == Screen.Room(room) && !(room == Portal.CHAT && BearLink.talkOnly)) {
            say(if (why) (if (uz) "Zo‘r savol edi! Endi boshqa joyga boramiz!" else "Отличный был вопрос! Пойдём дальше!")
                else (if (uz) "Gaplashganimiz zo‘r bo‘ldi! Endi o‘ynaymiz!" else "Здорово поболтали! Пойдём играть!"))
            backToGlade()
        }
    }

    // MARK: «Покажу!» — картинками: готовая сказка (в приложении или на сервере), иначе Мишка рисует мультик

    suspend fun showPicture(question: String): Boolean {
        Live.event("show", question)
        StoryLibrary.match(question)?.let { tellStory(it, quiz = false); return coroutineContext.isActive }
        Server.whyMatch(question, lang)?.let { tellStory(it, quiz = false); return coroutineContext.isActive }
        return explain(question) == WhyResult.TOLD
    }

    /** Сказка с картинками: страницы листаются, пока Мишка рассказывает; в конце вопрос с двумя картинками. */
    private suspend fun tellStory(book: Story, quiz: Boolean = true) = coroutineScope {
        val uz = lang == Lang.UZ
        val lang = lang
        val texts = book.pages.map { it.text.of(uz) } + listOf(book.quiz.ask.of(uz), book.quiz.yes.of(uz), book.quiz.no.of(uz))
        // голос всех страниц запрашиваем сразу, чтобы между страницами не было пауз
        val voices = texts.map { t -> async { Server.voice(t, lang) } }
        try {
            for (n in book.pages.indices) {
                whyStory = WhyStoryState(book, n)
                storyLine(texts[n], voices[n], if (n % 2 == 0) "Talk_with_Right_Hand_Open" else "Talk_with_Hands_Open")
                delay(600)
            }
            if (quiz) {
                val count = book.pages.size
                storyPicked = null
                whyStory = whyStory?.copy(quiz = true)
                storyLine(texts[count], voices[count], "Confused_Scratch")
                clip = "Listening_Gesture"
                var waited = 0L
                while (storyPicked == null && waited < 25_000) { delay(120); waited += 120 }
                storyPicked?.let { pick ->
                    whyStory = whyStory?.copy(picked = pick)
                    if (pick == book.quiz.right) storyLine(texts[count + 1], voices[count + 1], "Cheer_with_Both_Hands")
                    else storyLine(texts[count + 2], voices[count + 2], "Talk_with_Hands_Open")
                    delay(700)
                }
            }
        } finally {
            voices.forEach { it.cancel() }
            whyStory = null
            storyPicked = null
            clip = "Idle_9"
        }
    }

    private suspend fun storyLine(text: String, voiceJob: kotlinx.coroutines.Deferred<ByteArray?>, clip: String) {
        Live.event("say", text)
        this.clip = clip
        val data = voiceJob.await()
        if (data != null) voice.play(data) else delay(1200L + text.length * 50L)
    }

    private enum class WhyResult { TOLD, TIRED, FAILED }

    /** Один вопрос: открывает поток сцены и играет её шаг за шагом (голос каждого шага запрашивается сразу). */
    private suspend fun explain(question: String): WhyResult = coroutineScope {
        val lang = lang
        var head: WhyEvent.Head? = null
        val steps = mutableListOf<WhyStep>()
        val voices = mutableListOf<kotlinx.coroutines.Deferred<ByteArray?>>()
        var done = false
        var error: String? = null
        var ended = false
        val reader = launch {
            WhyStream.events(question, lang.code).collect { e ->
                when (e) {
                    is WhyEvent.Head -> if (head == null) { head = e; e.actors.take(8).forEach { WhyStickers.load(it.sticker) } }
                    is WhyEvent.Step -> if (steps.size < 9) {
                        WhyStage.preload(e.step.actions)
                        val text = (e.step.say ?: "").take(280)
                        // не больше двух запросов голоса сразу
                        val before = if (voices.size >= 2) voices[voices.size - 2] else null
                        voices += async { before?.await(); if (text.isEmpty()) null else Server.voice(text, lang) }
                        steps += e.step
                    }
                    is WhyEvent.End -> ended = true
                    is WhyEvent.Failure -> if (error == null) error = e.reason
                }
            }
            done = true
        }
        var stage: WhyStage? = null
        var index = 0
        var waited = 0L
        try {
            while (true) {
                val h = head
                if (stage == null && h != null) { stage = WhyStage(h.bg, h.actors); whyStage = stage }
                if (index < steps.size && index < voices.size) {
                    val current = stage ?: WhyStage("day", emptyList()).also { stage = it; whyStage = it }
                    val last = (done || ended) && index == steps.size - 1
                    playStep(steps[index], index, last, voices[index], current)
                    index++
                    waited = 0
                    continue
                }
                if (done || error != null || index >= 9) break
                delay(60)
                waited += 60
                if (waited > (if (index == 0) 25_000 else 60_000)) break
            }
        } finally {
            reader.cancel()
            voices.forEach { it.cancel() }
            gestureJob?.cancel(); gestureJob = null
        }
        if (index == 0) {
            whyStage = null
            return@coroutineScope if (error == "demo_limit") WhyResult.TIRED else WhyResult.FAILED
        }
        clip = "Idle_9"
        whyStage = null
        delay(400)
        WhyResult.TOLD
    }

    private suspend fun playStep(step: WhyStep, index: Int, last: Boolean, voiceJob: kotlinx.coroutines.Deferred<ByteArray?>, stage: WhyStage) {
        val text = (step.say ?: "").take(280)
        whyGesture(step.bear ?: WhyGesture.fallback(index, last))
        Live.event("say", text)
        val started = System.currentTimeMillis()
        val acting = stage.run(step.actions)
        val data = voiceJob.await()
        val spoke = System.currentTimeMillis()
        if (data != null) voice.play(data)
        if (System.currentTimeMillis() - spoke < 400) delay(if (text.isEmpty()) 800L else 1200L + text.length * 50L)
        val left = (acting * 1000).toLong() - (System.currentTimeMillis() - started)
        if (left > 0) delay(left)
        delay(300)
    }

    private fun whyGesture(name: String) {
        gestureJob?.cancel(); gestureJob = null
        val key = WhyGesture.key(name)
        val wanted = WhyGesture.clips[key] ?: WhyGesture.TALK
        clip = wanted
        val length = WhyGesture.once[key] ?: return
        gestureJob = viewModelScope.launch {
            delay((length * 1000).toLong())
            if (clip == wanted) clip = WhyGesture.TALK
        }
    }

    private fun stopTalking() {
        stopRoaming()
        talkJob?.cancel(); talkJob = null
        gestureJob?.cancel(); gestureJob = null
        listening = false
        whyIdeas = emptyList()
        whyStory = null; storyPicked = null
        whyStage = null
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

/** Жесты из сцены → клипы bear.glb (как CL и ALIAS в bear.ts на сайте). */
object WhyGesture {
    const val TALK = "Talk_with_Hands_Open"
    val clips = mapOf(
        "talk" to "Talk_with_Hands_Open", "point" to "Talk_with_Right_Hand_Open", "nod" to "Agree_Gesture",
        "think" to "Confused_Scratch", "wow" to "Jazz_Hands", "shrug" to "Shrug", "cheer" to "Cheer_with_Both_Hands",
        "dance" to "Joyful_Dance_with_Hand_Sway", "jazz" to "Jazz_Hands", "listen" to "Listening_Gesture",
        "wave" to "Wave_One_Hand", "joy" to "Hop_with_Arms_Raised", "idle" to "Idle_9", "sway" to "Happy_Sway_Standing",
    )
    val once = mapOf("joy" to 2.0, "wave" to 3.75, "shrug" to 1.65, "wow" to 2.4, "jazz" to 2.4, "cheer" to 2.55)
    private val alias = mapOf("open" to "talk", "happy" to "joy", "heart" to "cheer", "rest" to "idle")
    private val order = listOf("talk", "point", "nod", "wow", "talk", "point", "cheer", "talk")
    fun key(name: String): String { val lower = name.lowercase(); return alias[lower] ?: lower }
    fun fallback(index: Int, last: Boolean) = if (last) "joy" else if (index == 0) "talk" else order[index % order.size]
}

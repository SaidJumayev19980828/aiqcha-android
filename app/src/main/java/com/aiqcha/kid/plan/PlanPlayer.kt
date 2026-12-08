package com.aiqcha.kid.plan

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.games.GameSound
import com.aiqcha.kid.games.GamesVoiceBox
import com.aiqcha.kid.games.Sparks
import com.aiqcha.kid.net.BearLink
import com.aiqcha.kid.net.Live
import com.aiqcha.kid.net.Server
import com.aiqcha.kid.why.Story
import com.aiqcha.kid.why.StoryLibrary
import com.aiqcha.kid.why.StoryPage
import com.aiqcha.kid.why.StoryPicture
import com.aiqcha.kid.why.nowSeconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

// Ход занятия — порт PlanPlayer из PlanSession.swift. Блоки по порядку, Мишка сам ведёт занятие:
// разминка, урок, игра, сказка, проверка (или шаги сценария SAY, CALM, WHY, TALK, GAME bazaar/dress).
// Результат каждого блока уходит на сервер. Ребёнок занятие остановить не может — только родитель.

sealed interface PlanStage {
    data object Waiting : PlanStage
    data class Move(val key: String, val times: Int, val count: Int) : PlanStage
    data class Question(val q: PlanQuestion) : PlanStage
    data class StoryPg(val page: StoryPage, val started: Double, val total: Int, val digit: Boolean) : PlanStage
    data object Cartoon : PlanStage
    data class Calm(val started: Double) : PlanStage
    data class WhyQuiz(val options: List<StoryPicture>, val right: Int, val picked: Int?, val started: Double) : PlanStage
    data class Talk(val listening: Boolean) : PlanStage
    data class Bazaar(val count: Int, val game: String) : PlanStage
    data class Tale(val image: String) : PlanStage
    data class TaleQuiz(val options: List<String>, val right: Int, val picked: Int?) : PlanStage
    data object Finished : PlanStage
}

/** Реплики занятия: загружаются заранее, по одной; нет голоса — пауза. */
class PlanVoice(private val model: AppModel, scope: CoroutineScope) {
    private val ready = mutableMapOf<String, ByteArray>()
    private val loading = mutableSetOf<String>()
    private val box = GamesVoiceBox(model, scope).apply { preload(listOf("g_n1", "g_n2", "g_n3")) }
    private val scope = scope
    private val jobs = mutableListOf<Job>()

    init { preload(PlanWords.praises(model.lang)) }

    fun preload(texts: List<String>) {
        jobs += scope.launch {
            for (t in texts) {
                if (t.isEmpty() || ready.containsKey(t) || t in loading) continue
                loading += t
                val d = model.voiceData(t)
                loading -= t
                if (d != null) ready[t] = d
            }
        }
    }

    suspend fun text(t: String, patience: Double): ByteArray? {
        if (t.isEmpty()) return null
        ready[t]?.let { return it }
        if (t !in loading) preload(listOf(t))
        var waited = 0.0
        while (ready[t] == null && waited < patience) {
            if (waited > 0.3 && t !in loading) break
            delay(80); waited += 0.08
        }
        return ready[t]
    }

    suspend fun count(n: Int): ByteArray? = if (n <= 3) box.data("g_n$n", 1.0) else text(PlanArt.word(n, model.lang), 1.0)

    fun cancel() { jobs.forEach { it.cancel() }; jobs.clear() }
}

class PlanPlayer(private val model: AppModel, private val sound: GameSound, private val scope: CoroutineScope) {
    var stage by mutableStateOf<PlanStage>(PlanStage.Waiting)
    val lit = mutableStateListOf<Boolean>()
    var background by mutableStateOf("playroom.jpg")
    var aside by mutableStateOf(false)
    var answered by mutableStateOf<Int?>(null)
    var hint by mutableStateOf(false)
    val shakes = mutableStateMapOf<Int, Int>()
    var round by mutableIntStateOf(0)
    val sparks = Sparks()
    /** Адрес мультика темы, пока он идёт. */
    var cartoonUrl by mutableStateOf<String?>(null)
    var cartoonEnded = false
    var cartoonFailed = false

    private lateinit var voice: PlanVoice
    private var index = 0
    private var current: Job? = null
    private var talk: Job? = null
    private var skipped = false
    private var unsupported = false
    private var completed = false
    private var firstTry: Boolean? = null
    private var whyPicked: Int? = null
    private var talePicked: Int? = null
    private var stopByParent = false
    private var pick: Int? = null
    private var praised = 0
    private var achieved = 0
    private var scripted = false
    private var clock = PlanClock()
    private var variety: PlanVariety? = null
    private var bazaarDone = false
    private val gold = Color(0xFFFFD54A)
    private val lang get() = model.lang

    private suspend fun live() = coroutineContext.isActive

    suspend fun run(session: PlanSessionData) = coroutineScope {
        voice = PlanVoice(model, this)
        val blocks = session.blocks
        lit.clear(); repeat(blocks.size) { lit += false }
        achieved = 0
        scripted = session.scripted
        launch { PlanContent.refresh() }
        Log.i("PLAN", "session starts: ${blocks.size} blocks, scripted $scripted")
        val texts = blocks.flatMap { b ->
            if (scripted) when (b.kind) {
                "CALM" -> emptyList()
                "WHY" -> listOf(b.task.spoken(lang)) + whyLines(b.payload?.why)
                "TALK" -> listOf(b.task.spoken(lang), pair(PlanWords.talkBye))
                else -> listOf(b.task.spoken(lang))
            } else listOf(pair(PlanWords.opening(b.kind)), b.task.spoken(lang))
        }.toMutableList()
        val most = blocks.maxOfOrNull { maxOf(it.payload?.times ?: 0, it.payload?.topicNumber ?: 0, it.payload?.right ?: 0) } ?: 0
        texts += (4..(most + 2).coerceIn(5, 10)).map { PlanArt.word(it, lang) }
        voice.preload(texts)

        val began = Instant.now()
        val known = BearLink.control.endSessionAt
        PlanClient.report("/plan/sessions/${session.id}/start")
        val ticker = launch { while (isActive) { delay(200); clock.tick() } }
        val parent = launch {
            while (isActive) {
                delay(1000)
                val at = BearLink.control.endSessionAt
                if (BearLink.paired && at != null && (known == null || at.isAfter(known)) && at.isAfter(began.minusSeconds(120))) { halt(); return@launch }
            }
        }
        model.clip = "Wave_One_Hand"
        delay(700)
        if (scripted) script(session) else lesson(session)
        ticker.cancel(); parent.cancel()
        if (!isActive) return@coroutineScope
        PlanClient.report("/plan/sessions/${session.id}/finish")
        Log.i("PLAN", "session finished, by parent $stopByParent, blocks done $achieved")
        finale(stopByParent || achieved == 0)
        model.leavePlan(20.0)
    }

    private suspend fun lesson(session: PlanSessionData) {
        val blocks = session.blocks
        val budget = PlanBudget(session)
        val v = PlanVariety(session)
        variety = v
        var lastBreak = 0.0
        loop@ for ((n, block) in blocks.withIndex()) {
            if (!live() || stopByParent) break
            index = n
            val share = budget.share(n, clock.elapsed)
            val blockStart = clock.elapsed
            val (oRu, oUz) = PlanWords.opening(block.kind)
            attempt(PlanTask("SAY", oRu, oUz))
            if (!live() || stopByParent) break
            var outcome = "DONE"
            var kind = block.kind
            var previous = block.task
            val firsts = mutableListOf<Boolean>()
            when (val end = attempt(block.task)) {
                is Ending.Done -> end.right?.let { firsts += it }
                Ending.Skipped -> {
                    if (stopByParent) break@loop
                    val other = block.replacement
                    if (other != null && attempt(other) is Ending.Done) { outcome = "REFUSED"; kind = other.kind; previous = other }
                    else if (stopByParent) break@loop else outcome = "SKIPPED"
                }
            }
            if (!live()) return
            if (outcome != "SKIPPED") {
                var silent = 0
                var next = v.next(kind, previous)
                voice.preload(listOf(next.spoken(lang)))
                while (live() && !stopByParent && clock.elapsed - blockStart < share) {
                    val left = share - (clock.elapsed - blockStart)
                    if (kind != "WARMUP" && clock.elapsed - lastBreak >= PlanBudget.BREAK_EVERY && left > 25) {
                        if (kind != "GAME") attempt(PlanTask("BREAK", PlanWords.breakUp.first, PlanWords.breakUp.second, PlanPayload(move = "stretch", times = 2)))
                        if (!stopByParent) attempt(PlanTask("CALM", "", ""))
                        lastBreak = clock.elapsed
                        continue
                    }
                    val task = next
                    next = v.next(kind, task)
                    voice.preload(listOf(next.spoken(lang)))
                    val r = attempt(task)
                    previous = task
                    if (r is Ending.Done) { silent = 0; r.right?.let { firsts += it } }
                    else if (!stopByParent) { silent += 1; if (silent >= 2) break }
                }
            }
            if (!live()) return
            if (outcome != "SKIPPED") achieved += 1
            val body = JSONObject().put("outcome", outcome)
            if (outcome == "DONE") {
                val correct = if (firsts.isEmpty()) null else firsts.count { it } * 2 >= firsts.size
                if (block.kind == "CHECK") body.put("correct", correct ?: false) else correct?.let { body.put("correct", it) }
            }
            PlanClient.report("/plan/blocks/${block.id}/result", body)
        }
    }

    private suspend fun script(session: PlanSessionData) {
        variety = null
        for ((n, block) in session.blocks.withIndex()) {
            if (!live() || stopByParent) break
            index = n
            val task = block.task.copy(unit = block.task.unit ?: session.unit, seconds = block.seconds)
            val body = JSONObject().put("outcome", "DONE")
            when (val end = attempt(task)) {
                is Ending.Done -> {
                    achieved += 1
                    if (n < lit.size && !lit[n]) lit[n] = true
                    if (block.kind == "CHECK") body.put("correct", end.right ?: false) else end.right?.let { body.put("correct", it) }
                }
                Ending.Skipped -> { if (stopByParent) break; body.put("outcome", "SKIPPED") }
            }
            PlanClient.report("/plan/blocks/${block.id}/result", body)
        }
    }

    fun shutdown() {
        current?.cancel(); talk?.cancel()
        if (::voice.isInitialized) voice.cancel()
        sound.stop()
        model.stopVoice()
        cartoonUrl = null
    }

    fun tap(option: Int) { if (stage is PlanStage.Question && answered == null) pick = option }
    fun talePick(n: Int) { val s = stage; if (s is PlanStage.TaleQuiz && s.picked == null && talePicked == null) talePicked = n }
    fun whyPick(n: Int) { val s = stage; if (s is PlanStage.WhyQuiz && s.picked == null && whyPicked == null) whyPicked = n }
    fun bazaarFinished() { bazaarDone = true }

    private fun halt() {
        if (stopByParent || stage == PlanStage.Finished) return
        Log.i("PLAN", "parent ended the session")
        stopByParent = true; skipped = true
        current?.cancel(); talk?.cancel(); sound.stop(); model.stopVoice()
    }

    private sealed interface Ending { data class Done(val right: Boolean?) : Ending; data object Skipped : Ending }

    private suspend fun attempt(task: PlanTask): Ending = coroutineScope {
        if (stopByParent) return@coroutineScope Ending.Skipped
        skipped = false; unsupported = false; completed = false; firstTry = null
        val job: Deferred<Boolean?> = async { perform(task) }
        current = job
        val right = try { job.await() } catch (e: Exception) { null }
        current = null
        talk?.cancel(); talk = null
        when {
            completed -> Ending.Done(firstTry)
            skipped || unsupported || stopByParent -> Ending.Skipped
            else -> Ending.Done(right)
        }
    }

    private suspend fun perform(task: PlanTask): Boolean? {
        val step = task.kind + task.spoken(lang).take(60).let { if (it.isEmpty()) "" else ": $it" }
        Live.event("block", step, mapOf("step" to task.kind))
        when {
            task.kind == "SAY" -> {
                scene("playroom.jpg", false); stage = PlanStage.Waiting
                model.clip = "Talk_with_Hands_Open"
                say(task.spoken(lang))
                model.clip = "Idle_9"
                completed = true
                delay(300)
            }
            task.kind == "CALM" -> calm()
            task.kind == "GAME" && (task.payload?.game == "bazaar" || task.payload?.game == "dress") -> bazaar(task)
            task.kind in listOf("WARMUP", "GAME", "BREAK") -> if (task.payload?.move == null) unsupported = true else move(task)
            task.kind == "LESSON" || task.kind == "CHECK" -> return question(task)
            task.kind == "STORY" -> story(task)
            task.kind == "WHY" -> whyStory(task)
            task.kind == "TALK" -> chat(task)
            else -> unsupported = true
        }
        if (unsupported) Log.w("PLAN", "block UNSUPPORTED ${task.kind} ${task.payload}")
        return null
    }

    private suspend fun bazaar(task: PlanTask) {
        val asked = task.payload?.count ?: task.payload?.topicNumber ?: task.unit ?: 3
        val game = task.payload?.game ?: "bazaar"
        val rounds = if (game == "dress") (task.payload?.count ?: 3).coerceIn(1, 3) else asked.coerceIn(1, 6)
        bazaarDone = false
        stage = PlanStage.Bazaar(rounds, game)
        val deadline = System.currentTimeMillis() + (maxOf(task.seconds ?: 150.0, 60.0) * 3 * 1000).toLong()
        while (live() && !bazaarDone && System.currentTimeMillis() < deadline) delay(200)
        completed = bazaarDone
        stage = PlanStage.Waiting
        delay(400)
    }

    private suspend fun move(task: PlanTask) {
        val key = task.payload?.move ?: "jump"
        val times = (task.payload?.times ?: 1).coerceIn(1, 10)
        scene("playroom.jpg", false)
        stage = PlanStage.Move(key, times, 0)
        sound.chime()
        model.clip = "Talk_with_Hands_Open"
        say(task.spoken(lang))
        model.clip = "Idle_9"
        delay(300)
        val (clip, ms) = PlanArt.clip(key)
        val steady = key == "clap"
        if (steady) { model.clip = clip; delay(350) }
        for (rep in 1..times) {
            if (!live()) return
            sound.boom()
            stage = PlanStage.Move(key, times, rep)
            sparks.sparkle(if (rep % 2 == 0) 0.2 else 0.8, 0.55, 14)
            coroutineScope {
                launch { count(rep) }
                if (steady) delay(1070) else { model.clip = clip; delay(ms); model.clip = "Idle_9" }
            }
            delay(if (key in PlanVariety.CALM) 900 else 350)
        }
        if (steady) model.clip = "Idle_9"
        completed = true
        praise()
    }

    private suspend fun question(task: PlanTask): Boolean? {
        val q = PlanQuestion.from(task) ?: run { unsupported = true; return null }
        scene("classroom.jpg", true)
        answered = null; hint = false; shakes.clear(); pick = null
        round += 1
        stage = PlanStage.Question(q)
        sound.chime()
        val title = task.spoken(lang)
        ask(title)
        var misses = 0; var idle = 0.0; var asks = 1
        while (live()) {
            val option = pick
            if (option != null) {
                pick = null; idle = 0.0; asks = 1
                if (option == q.right) break
                misses += 1
                shakes[option] = (shakes[option] ?: 0) + 1
                sound.bump()
                if (misses >= 2) hint = true
            }
            delay(50); idle += 0.05
            if (idle >= 14) {
                idle = 0.0; asks += 1
                if (asks > 4) { skipped = true; talk?.cancel(); model.stopVoice(); return null }
                if (asks >= 3) hint = true
                ask(title)
            }
        }
        if (!live()) return null
        completed = true
        firstTry = misses == 0
        talk?.cancel(); model.stopVoice()
        answered = q.right
        sparks.sparkle(0.6, 0.6, 30, gold)
        praise()
        delay(500)
        return misses == 0
    }

    private suspend fun cartoon(task: PlanTask): Boolean {
        val unit = task.unit ?: task.payload?.topicNumber ?: return false
        PlanContent.refresh()
        val url = PlanContent.cartoon(unit, lang) ?: return false
        Log.i("PLAN", "cartoon for unit $unit plays from the server")
        cartoonEnded = false; cartoonFailed = false
        model.clip = "Idle_9"
        clock.holdOn()
        cartoonUrl = url
        stage = PlanStage.Cartoon
        while (live() && !cartoonEnded && !cartoonFailed) delay(250)
        clock.holdOff()
        cartoonUrl = null
        return cartoonEnded
    }

    private suspend fun story(task: PlanTask) {
        val slug = task.payload?.storySlug
        if (task.payload?.cartoon != true && slug != null) FairyTales.named(slug)?.let { fairyTale(it, task); return }
        val v = variety
        val wantsCartoon = if (scripted) task.payload?.cartoon == true else task.payload?.scene == null && v?.storyShown != true
        if (wantsCartoon && cartoon(task)) {
            v?.storyShown = true; v?.storyObject = null
            completed = true
            scene("room.jpg", true); stage = PlanStage.Waiting
            praise()
            return
        }
        if (!live()) return
        val total = (task.payload?.topicNumber ?: task.payload?.count ?: (if (scripted) task.unit else null) ?: 1).coerceIn(1, 10)
        val drawn = task.payload?.scene ?: PlanStory.scene(total)
        v?.storyShown = true; v?.storyObject = PlanStory.obj(drawn)
        val empty = PlanStory.page(total, emptyList(), drawn) ?: run { unsupported = true; return }
        val started = nowSeconds()
        val shown = mutableListOf<Double>()
        scene("room.jpg", true)
        stage = PlanStage.StoryPg(empty, started, total, false)
        sound.chime()
        model.clip = "Talk_with_Hands_Open"
        say(task.spoken(lang))
        delay(400)
        for (n in 1..total) {
            if (!live()) return
            sound.boom()
            shown += nowSeconds() - started
            PlanStory.page(total, shown, drawn)?.let { stage = PlanStage.StoryPg(it, started, total, false) }
            model.clip = if (n % 2 == 1) "Talk_with_Right_Hand_Open" else "Talk_with_Hands_Open"
            count(n)
            delay(800)
        }
        PlanStory.page(total, shown, drawn)?.let { stage = PlanStage.StoryPg(it, started, total, true) }
        completed = true
        praise()
        delay(1200)
    }

    private fun whyLines(id: String?): List<String> {
        val book = StoryLibrary.named(id ?: "") ?: return emptyList()
        return (book.pages.map { it.text } + listOf(book.quiz.ask, book.quiz.yes, book.quiz.no)).map { it.of(lang == Lang.UZ) }
    }

    private suspend fun fairyTale(tale: FairyTale, task: PlanTask) {
        val lines = tale.lines(lang)
        val count = tale.pages.size
        voice.preload(listOf(task.spoken(lang)) + lines)
        scene("room.jpg", true); stage = PlanStage.Waiting
        sound.chime()
        model.clip = "Talk_with_Hands_Open"
        task.spoken(lang).takeIf { it.isNotEmpty() }?.let { say(it) }
        for (n in 0 until count) {
            if (!live()) return
            stage = PlanStage.Tale(tale.pages[n].first)
            model.clip = if (n % 2 == 0) "Talk_with_Right_Hand_Open" else "Talk_with_Hands_Open"
            say(lines[n]); delay(800)
        }
        talePicked = null
        stage = PlanStage.TaleQuiz(tale.options, tale.right, null)
        model.clip = "Confused_Scratch"
        say(lines[count])
        model.clip = "Listening_Gesture"
        var waited = 0.0
        while (live() && talePicked == null && waited < 25) { delay(120); waited += 0.12 }
        if (!live()) return
        completed = true
        talePicked?.let { p ->
            stage = PlanStage.TaleQuiz(tale.options, tale.right, p)
            if (p == tale.right) { sparks.sparkle(0.6, 0.4, 40, gold); model.clip = "Cheer_with_Both_Hands_Up"; say(lines[count + 1]) }
            else { model.clip = "Talk_with_Hands_Open"; say(lines[count + 2]) }
            delay(700)
        }
        talePicked = null
        stage = PlanStage.Waiting
        praise()
    }

    private suspend fun whyStory(task: PlanTask) {
        val id = task.payload?.why ?: ""
        val book: Story = StoryLibrary.named(id) ?: run { unsupported = true; return }
        val lines = whyLines(id)
        val count = book.pages.size
        if (lines.size != count + 3) { unsupported = true; return }
        voice.preload(lines)
        scene("room.jpg", true); stage = PlanStage.Waiting
        sound.chime()
        model.clip = "Confused_Scratch"
        task.spoken(lang).takeIf { it.isNotEmpty() }?.let { say(it) }
        for (n in 0 until count) {
            if (!live()) return
            stage = PlanStage.StoryPg(book.pages[n], nowSeconds(), 0, false)
            model.clip = if (n % 2 == 0) "Talk_with_Right_Hand_Open" else "Talk_with_Hands_Open"
            say(lines[n]); delay(600)
        }
        whyPicked = null
        val started = nowSeconds()
        val right = book.quiz.right
        stage = PlanStage.WhyQuiz(book.quiz.options, right, null, started)
        model.clip = "Confused_Scratch"
        say(lines[count])
        model.clip = "Listening_Gesture"
        var waited = 0.0
        while (live() && whyPicked == null && waited < 25) { delay(120); waited += 0.12 }
        if (!live()) return
        completed = true
        whyPicked?.let { p ->
            stage = PlanStage.WhyQuiz(book.quiz.options, right, p, started)
            if (p == right) { sparks.sparkle(0.6, 0.4, 40, gold); model.clip = "Cheer_with_Both_Hands_Up"; say(lines[count + 1]) }
            else { model.clip = "Talk_with_Hands_Open"; say(lines[count + 2]) }
            delay(700)
        }
        whyPicked = null
        stage = PlanStage.Waiting
        praise()
    }

    /** Разговор: Мишка начинает сам (сервер знает имя и что он помнит), слушает и отвечает; гибкое время. */
    private suspend fun chat(task: PlanTask) = coroutineScope {
        val uz = lang == Lang.UZ
        val topic = ((if (uz) task.payload?.topicUz ?: task.payload?.topic else task.payload?.topic ?: task.payload?.topicUz) ?: "").trim()
        val ours = async { Server.open(lang, topic.ifEmpty { null }) }
        val planned = task.spoken(lang)
        val bye = pair(PlanWords.talkBye)
        voice.preload(listOf(planned, bye))
        scene("playroom.jpg", false)
        stage = PlanStage.Talk(false)
        sound.chime()
        model.clip = "Wave_One_Hand"
        val own = ours.await()?.trim() ?: ""
        val opening = own.ifEmpty { planned }
        model.clip = "Talk_with_Hands_Open"
        if (opening.isNotEmpty()) say(opening)
        val started = System.currentTimeMillis()
        val longest = 8 * 60_000L
        var deadline = started + (maxOf(task.seconds ?: 120.0, 60.0) * 1000).toLong()
        val history = mutableListOf<Pair<String, String>>()
        if (topic.isNotEmpty()) history += "bear" to topic
        if (opening.isNotEmpty()) history += "bear" to opening
        var exchanges = 0; var quiet = 0
        while (isActive && exchanges < 16) {
            val left = deadline - System.currentTimeMillis()
            if (left < 4000) break
            stage = PlanStage.Talk(true)
            model.clip = "Listening_Gesture"
            val text = model.hearChild(((left - 2000) / 1000.0).coerceIn(3.0, 20.0), 1.2, 14.0) ?: ""
            stage = PlanStage.Talk(false)
            if (text.length < 2) {
                quiet += 1
                if (quiet >= 2 || deadline - System.currentTimeMillis() < 8000) break
                model.clip = "Talk_with_Hands_Open"
                say(opening.ifEmpty { if (uz) "Menga biror narsa ayt!" else "Расскажи мне что-нибудь!" })
                continue
            }
            quiet = 0
            Live.event("stt", text, mapOf("room" to "занятие"))
            if (text.split(" ").size >= 3) deadline = minOf(maxOf(deadline, System.currentTimeMillis() + 45_000), started + longest)
            model.clip = "Confused_Scratch"
            clock.holdOn()
            val reply = Server.talk(text, lang, history)
            clock.holdOff()
            val said = reply?.say?.takeIf { it.isNotBlank() } ?: break
            history += "child" to text; history += "bear" to said
            exchanges += 1
            model.clip = if (exchanges % 2 == 1) "Talk_with_Hands_Open" else "Talk_with_Right_Hand_Open"
            com.aiqcha.kid.ui.BearFace.feel(reply.face, 8.0)
            clock.holdOn()
            val data = model.voiceData(said)
            clock.holdOff()
            if (data != null) model.playVoice(data) else delay(1200L + said.length * 50L)
            if (reply.show) {
                val t0 = System.currentTimeMillis()
                clock.holdOn()
                val shown = model.showPicture(text)
                clock.holdOff()
                deadline += System.currentTimeMillis() - t0
                if (shown) {
                    val more = if (uz) "Yana nimani bilmoqchisan?" else "А что ещё ты хочешь узнать?"
                    history += "bear" to more
                    model.clip = "Talk_with_Hands_Open"
                    say(more)
                }
            }
        }
        launch { Server.close(lang, history) }
        completed = true
        stage = PlanStage.Talk(false)
        sparks.sparkle(0.5, 0.3, 40, gold)
        model.clip = "Cheer_with_Both_Hands_Up"
        say(bye)
        model.clip = "Idle_9"
        delay(300)
        stage = PlanStage.Waiting
    }

    private suspend fun calm() {
        scene("room.jpg", false)
        stage = PlanStage.Calm(nowSeconds())
        model.clip = "Talk_with_Hands_Open"
        say(pair(PlanWords.calm))
        repeat(2) {
            if (!live()) return
            model.clip = "Happy_Sway_Standing"; say(pair(PlanWords.breatheIn)); delay(1800)
            model.clip = "Idle_9"; say(pair(PlanWords.breatheOut)); delay(1800)
        }
        completed = true
        model.clip = "Cheer_with_Both_Hands_Up"
        say(pair(PlanWords.afterBreak))
        model.clip = "Idle_9"
    }

    private suspend fun finale(quiet: Boolean) = coroutineScope {
        scene("playroom.jpg", false)
        stage = PlanStage.Finished
        sound.chime()
        if (quiet) { model.clip = "Wave_One_Hand"; delay(2600); return@coroutineScope }
        model.clip = "Cheer_with_Both_Hands_Up"
        val phrase = if (lang == Lang.UZ) "Barakalla! Bugun juda zo‘r mashq qilding!" else "Молодец! Сегодня было отличное занятие!"
        launch { voice.text(phrase, 3.0)?.let { model.playVoice(it) } }
        val colors = listOf(Color(0xFFFFD54A), Color(0xFFFF8FB1), Color(0xFF6EE07A), Color(0xFF5AB8FF))
        for (k in 0 until 6) { sparks.sparkle(Random.nextDouble(0.15, 0.85), Random.nextDouble(0.2, 0.6), 60, colors[k % 4]); delay(280) }
        model.clip = "Happy_Sway_Standing"
        for (k in 0 until 5) { sparks.sparkle(Random.nextDouble(0.15, 0.85), Random.nextDouble(0.2, 0.6), 40, colors[k % 4]); delay(800) }
    }

    private fun scene(name: String, aside: Boolean) { background = name; this.aside = aside }

    private suspend fun praise() {
        if (index < lit.size) lit[index] = true
        praised += 1
        sparks.sparkle(0.5, 0.12, 50, gold)
        sound.chime()
        model.clip = "Cheer_with_Both_Hands_Up"
        val phrases = PlanWords.praises(lang)
        val d = voice.text(phrases[(praised - 1) % phrases.size], 3.0)
        if (d != null) model.playVoice(d) else delay(1400)
        model.clip = "Idle_9"
        delay(300)
    }

    private fun ask(text: String) {
        talk?.cancel()
        talk = scope.launch {
            model.clip = "Talk_with_Right_Hand_Open"
            say(text)
            model.clip = "Idle_9"
        }
    }

    private suspend fun say(text: String) {
        Live.event("say", text)
        clock.holdOn()
        val d = voice.text(text, 6.0)
        clock.holdOff()
        if (d == null) { delay(1000); return }
        model.playVoice(d)
    }

    private suspend fun count(n: Int) { voice.count(n)?.let { model.playVoice(it) } }

    private fun pair(p: Pair<String, String>) = if (lang == Lang.UZ) p.second else p.first
}

package com.aiqcha.kid.games

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Portal
import com.aiqcha.kid.Screen
import com.aiqcha.kid.net.Live
import com.aiqcha.kid.net.Server
import com.aiqcha.kid.ui.AssetImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// «Наряди» — порт DressGame.swift: Мишка просит надеть шапку на зверька. Ребёнок берёт шапку и нажимает на зверька
// или отвечает голосом. Если молчит — подсказки ступеньками (голос → подсветка → палец). Вопрос по игре отвечает наш сервер.

enum class DressAnimal { LAMB, PUPPY, KITTEN }
enum class DressHat(val key: String) { DOPPI("doppi"), CROWN("crown"), SUNHAT("sunhat") }

class DressGame(private val model: AppModel, private val sound: GameSound, private val scope: CoroutineScope) {
    var wantHat by mutableStateOf(DressHat.CROWN)
    var target by mutableStateOf(DressAnimal.KITTEN)
    var picked by mutableStateOf<DressHat?>(null)
    val wearing = mutableStateMapOf<DressAnimal, DressHat>()
    var stars by mutableIntStateOf(0)
    var rounds by mutableIntStateOf(3)
    var shaking by mutableStateOf<DressAnimal?>(null)
    var shakingHat by mutableStateOf<DressHat?>(null)
    var hopping by mutableStateOf<DressAnimal?>(null)
    var glowHat by mutableStateOf<DressHat?>(null)
    var glowAnimal by mutableStateOf<DressAnimal?>(null)
    var pointAt by mutableStateOf<String?>(null)
    var finished by mutableStateOf(false)
    var bearHappy by mutableStateOf(false)

    private val voice = GameVoice(model, scope, "dress")
    private val ru get() = voice.ru
    private var onDone: (() -> Unit)? = null
    private var tasks = listOf<Pair<DressHat, DressAnimal>>()
    private var round = 0
    private var busy = false
    private var hintLevel = 0
    private var lastAction = System.currentTimeMillis()
    private val history = mutableListOf<Pair<String, String>>()
    private var loop: Job? = null
    private var helper: Job? = null

    suspend fun start(count: Int?, onDone: (() -> Unit)?) {
        this.onDone = onDone
        rounds = (count ?: 3).coerceIn(1, 3)
        tasks = DressHat.entries.shuffled().zip(DressAnimal.entries.shuffled()).take(rounds)
        Live.event("block", "игра «Наряди»", mapOf("step" to "dress"))
        say("Давай наряжать зверят! Я скажу, кому какую шапку надеть.", "Keling, hayvonchalarni kiyintiramiz! Men kimga qaysi bosh kiyimni kiygizishni aytaman.")
        nextRound()
        loop = scope.launch { listenLoop() }
        helper = scope.launch { hintLoop() }
    }

    fun shutdown() { loop?.cancel(); helper?.cancel(); voice.hush(); sound.stop() }

    // MARK: слова

    fun name(a: DressAnimal, dative: Boolean = false) = when (a) {
        DressAnimal.LAMB -> if (ru) (if (dative) "ягнёнка" else "ягнёнок") else (if (dative) "qo‘zichoqqa" else "qo‘zichoq")
        DressAnimal.PUPPY -> if (ru) (if (dative) "щенка" else "щенок") else (if (dative) "kuchukchaga" else "kuchukcha")
        DressAnimal.KITTEN -> if (ru) (if (dative) "котёнка" else "котёнок") else (if (dative) "mushukchaga" else "mushukcha")
    }

    fun name(h: DressHat, accusative: Boolean = false) = when (h) {
        DressHat.DOPPI -> if (ru) (if (accusative) "тюбетейку" else "тюбетейка") else (if (accusative) "do‘ppini" else "do‘ppi")
        DressHat.CROWN -> if (ru) (if (accusative) "корону" else "корона") else (if (accusative) "tojni" else "toj")
        DressHat.SUNHAT -> if (ru) (if (accusative) "панамку" else "панамка") else (if (accusative) "shlyapani" else "shlyapa")
    }

    private fun voiceOf(a: DressAnimal) = when (a) {
        DressAnimal.LAMB -> if (ru) "бе-е" else "ma-a"
        DressAnimal.PUPPY -> if (ru) "гав-гав" else "vov-vov"
        DressAnimal.KITTEN -> if (ru) "мяу" else "miyov"
    }

    private fun look(a: DressAnimal) = when (a) {
        DressAnimal.LAMB -> if (ru) "беленький и пушистый" else "oppoq va momiq"
        DressAnimal.PUPPY -> if (ru) "рыженький, с длинными ушками" else "sarg‘ish, uzun quloqli"
        DressAnimal.KITTEN -> if (ru) "серенький, с белым животиком" else "kulrang, qorni oppoq"
    }

    private fun look(h: DressHat) = when (h) {
        DressHat.DOPPI -> if (ru) "чёрная, с белыми узорами" else "qora, oq naqshli"
        DressHat.CROWN -> if (ru) "золотая, с камушками" else "oltin rangli, toshchali"
        DressHat.SUNHAT -> if (ru) "розовая, с цветочком" else "pushti, gulchali"
    }

    private fun String.cap() = replaceFirstChar { it.uppercase() }

    // MARK: голос

    private suspend fun say(ruText: String, uzText: String) {
        voice.say(ruText, uzText)
        history += "bear" to (if (ru) ruText else uzText)
    }

    private fun speak(ruText: String, uzText: String) = voice.speak(ruText, uzText)

    private fun prompt() = speak(
        "Надень ${name(wantHat, true)} на ${name(target, true)}!",
        "${name(wantHat, true).cap()} ${name(target, true)} kiygiz!",
    )

    fun repeatTask() { if (finished) return; lastAction = System.currentTimeMillis(); prompt() }

    // MARK: ход игры

    private fun nextRound() {
        if (round >= tasks.size) { scope.launch { finale() }; return }
        wantHat = tasks[round].first; target = tasks[round].second
        picked = null; glowHat = null; glowAnimal = null; pointAt = null
        hintLevel = 0
        lastAction = System.currentTimeMillis()
        prompt()
    }

    fun tapHat(h: DressHat) {
        if (busy || finished || h in wearing.values) return
        lastAction = System.currentTimeMillis()
        picked = h
        if (h == wantHat) {
            sound.chime()
            glowHat = null
            if (pointAt == "hat") pointAt = "animal"
            speak("Да, это ${name(h)}! А теперь — на ${name(target, true)}!", "Ha, bu ${name(h)}! Endi — ${name(target, true)}!")
        } else {
            shakingHat = h
            scope.launch { delay(500); if (shakingHat == h) shakingHat = null }
            speak("Это ${name(h)}. А нам нужна ${name(wantHat)} — она ${look(wantHat)}!", "Bu ${name(h)}. Bizga ${name(wantHat)} kerak — u ${look(wantHat)}!")
        }
    }

    fun tapAnimal(a: DressAnimal) {
        if (busy || finished || wearing[a] != null) return
        lastAction = System.currentTimeMillis()
        val hat = picked ?: run { speak("Сначала возьми ${name(wantHat, true)}!", "Avval ${name(wantHat, true)} ol!"); return }
        when {
            a == target && hat == wantHat -> success(a)
            a != target -> {
                oops(a)
                speak("Это ${name(a)}, ${voiceOf(a)}! А где ${name(target)}? ${voiceOf(target).cap()}!",
                    "Bu ${name(a)}, ${voiceOf(a)}! ${name(target).cap()} qani? ${voiceOf(target).cap()}!")
            }
            else -> {
                oops(a)
                speak("${name(target).cap()} хочет ${name(wantHat, true)}! Возьми её.", "${name(target).cap()} ${name(wantHat, true)} xohlayapti! Uni ol.")
            }
        }
    }

    private fun success(a: DressAnimal) {
        busy = true
        sound.chime()
        wearing[a] = wantHat
        picked = null; glowHat = null; glowAnimal = null; pointAt = null
        bearHappy = true
        hop(a)
        Live.event("game", "надел ${wantHat.key} на ${a.name.lowercase()} (подсказок: $hintLevel)", mapOf("step" to "dress"))
        voice.hush()
        scope.launch {
            val i = (0..2).random()
            say(listOf("Ура! ${name(a).cap()} такой красивый!", "Молодец! Как ему идёт!", "Правильно! Посмотри, как он рад!")[i],
                listOf("Ura! ${name(a).cap()} juda chiroyli!", "Barakalla! Unga juda yarashibdi!", "To‘g‘ri! Qara, qanday xursand!")[i])
            stars += 1
            bearHappy = false
            round += 1
            delay(300)
            busy = false
            nextRound()
        }
    }

    private fun oops(a: DressAnimal) {
        shaking = a
        scope.launch { delay(500); if (shaking == a) shaking = null }
    }

    private fun hop(a: DressAnimal) {
        hopping = a
        scope.launch { delay(1400); if (hopping == a) hopping = null }
    }

    private suspend fun finale() {
        finished = true
        loop?.cancel(); helper?.cancel()
        sound.chime()
        bearHappy = true
        say("Все зверята нарядные! Ты лучший помощник! Держи звезду!", "Hamma hayvonchalar chiroyli kiyindi! Sen eng zo‘r yordamchisan! Mana senga yulduz!")
        delay(2500)
        onDone?.let { it(); return }
        if (model.screen == Screen.Room(Portal.GAMES)) model.backToGlade()
    }

    // MARK: подсказки ступеньками: 8 с — голосом, 16 с — подсветка, 26 с — палец

    private suspend fun hintLoop() {
        while (scope.isActive && !finished) {
            delay(1000)
            if (busy || voice.speaking) continue
            val idle = (System.currentTimeMillis() - lastAction) / 1000.0
            when {
                hintLevel == 0 && idle > 8 -> hint(1)
                hintLevel == 1 && idle > 16 -> hint(2)
                hintLevel == 2 && idle > 26 -> hint(3)
            }
        }
    }

    fun hint(level: Int) {
        if (finished) return
        hintLevel = maxOf(hintLevel, level)
        val needHat = picked != wantHat
        Live.event("game", "подсказка $level", mapOf("step" to "dress"))
        when (level) {
            1 -> if (needHat) speak("Подсказка: ${name(wantHat)} — ${look(wantHat)}.", "Yordam: ${name(wantHat)} — ${look(wantHat)}.")
                 else speak("${name(target).cap()} — ${look(target)}, говорит «${voiceOf(target)}»!", "${name(target).cap()} — ${look(target)}, «${voiceOf(target)}» deydi!")
            2 -> {
                if (needHat) glowHat = wantHat else glowAnimal = target
                speak(if (needHat) "Смотри, вот она светится!" else "Смотри, вот он светится!", "Qara, mana u yaltirayapti!")
            }
            else -> {
                pointAt = if (needHat) "hat" else "animal"
                glowHat = if (needHat) wantHat else null
                glowAnimal = if (needHat) null else target
                speak("Нажми сюда, я покажу!", "Mana bu yerni bos, men ko‘rsataman!")
            }
        }
    }

    // MARK: голос ребёнка

    private suspend fun listenLoop() {
        while (scope.isActive && !finished) {
            if (voice.speaking || busy) { delay(300); continue }
            val text = model.hearChild(10.0, 1.0, 6.0) ?: continue
            if (finished || voice.speaking) continue
            Live.event("stt", text, mapOf("room" to "dress"))
            lastAction = System.currentTimeMillis()
            history += "child" to text
            understand(text.lowercase())
        }
    }

    private fun has(t: String, words: List<String>) = words.any { t.contains(it) }

    private fun animalIn(t: String) = when {
        has(t, listOf("котён", "котен", "кот", "киса", "кис", "мяу", "mushuk", "miyov", "myau")) -> DressAnimal.KITTEN
        has(t, listOf("щен", "собач", "гав", "kuchuk", "vov", " it")) -> DressAnimal.PUPPY
        has(t, listOf("ягн", "бараш", "овеч", "бе-е", "qo‘zi", "qo'zi", "qozi", "qo`zi", "ma-a")) -> DressAnimal.LAMB
        else -> null
    }

    private fun hatIn(t: String) = when {
        has(t, listOf("корон", "toj")) -> DressHat.CROWN
        has(t, listOf("тюбет", "дупп", "do‘ppi", "do'ppi", "doppi", "duppi")) -> DressHat.DOPPI
        has(t, listOf("панам", "шляп", "shlyapa", "panama")) -> DressHat.SUNHAT
        else -> null
    }

    private suspend fun understand(t: String) {
        if (has(t, listOf("ещё", "еще", "повтор", "что", "не понял", "yana", "qayta", "nima", "tushunmadim")) && t.length < 20) { prompt(); return }
        if (has(t, listOf("помоги", "не знаю", "подскажи", "трудно", "yordam", "bilmayman", "qiyin"))) { hint(minOf(hintLevel + 1, 3)); return }
        val a = animalIn(t); val h = hatIn(t)
        if (a != null) {
            if (a == target) {
                if (picked == null || picked == wantHat || h == wantHat) {
                    speak("Да, ${name(a, true)}! Надеваю!", "Ha, ${name(a, true)}! Kiygizaman!")
                    delay(900)
                    picked = wantHat
                    success(a)
                    return
                }
            } else {
                oops(a)
                speak("${name(a).cap()} говорит «${voiceOf(a)}». А нам нужен тот, кто говорит «${voiceOf(target)}»!",
                    "${name(a).cap()} «${voiceOf(a)}» deydi. Bizga «${voiceOf(target)}» deydigani kerak!")
                return
            }
        }
        if (h != null) { tapHat(h); return }
        val hatName = if (wantHat == DressHat.SUNHAT) "pink sun hat" else wantHat.key
        val game = "Dress-up game. On the screen: three hats on top (black Uzbek doppi with white pattern, golden crown, pink sun hat with a flower) " +
            "and three animals below (white fluffy lamb, ginger puppy with long ears, grey kitten with a white tummy). " +
            "Task now: put the $hatName on the ${target.name.lowercase()}. Done so far: $stars of $rounds. " +
            "The child has ${picked?.let { "picked the ${it.key}" } ?: "not picked a hat yet"}."
        val line = Server.talk(t, model.lang, history, game)?.say
        if (line.isNullOrBlank()) { speak("Ой, не расслышал! Скажи ещё раз!", "Voy, eshitmay qoldim! Yana ayt-chi!"); return }
        speak(line, line)
    }
}

@Composable
fun DressGameView(model: AppModel, count: Int? = null, onDone: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sound = remember { GameSound(context) }
    val game = remember { DressGame(model, sound, scope) }
    LaunchedEffect(Unit) { game.start(count, onDone) }
    DisposableEffect(Unit) { onDispose { game.shutdown() } }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "p")
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(0f, -4f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "b")

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        val s = minOf(w.value / 844f, h.value / 390f)
        fun u(v: Float): Dp = (v * s).dp
        AssetImage("k_bg_dress.jpg", Modifier.fillMaxSize(), ContentScale.Crop)
        fun hatX(hat: DressHat) = w * listOf(0.34f, 0.5f, 0.66f)[hat.ordinal]
        fun animalX(a: DressAnimal) = w * listOf(0.22f, 0.44f, 0.66f)[a.ordinal]

        for (hat in DressHat.entries) {
            val worn = hat in game.wearing.values
            val chosen = game.picked == hat
            val glow = game.glowHat == hat
            if (!worn) Box(
                Modifier.at(hatX(hat), u(66f), u(100f), u(86f))
                    .scale(if (chosen) 1.08f else if (glow) 1f + 0.06f * pulse else 1f)
                    .rotate(if (game.shakingHat == hat) -10f else 0f)
                    .shadow(if (glow) (6 + 12 * pulse).dp else 6.dp, RoundedCornerShape(u(20f)))
                    .clip(RoundedCornerShape(u(20f)))
                    .background(Color(0xFFFFF8EC).copy(alpha = if (chosen) 1f else 0.6f))
                    .border(if (chosen) 4.dp else if (glow) 5.dp else 0.dp, if (chosen) Color(0xFFF5A623) else Color.White, RoundedCornerShape(u(20f)))
                    .clickable { game.tapHat(hat) }
                    .padding(u(8f)),
            ) { AssetImage("k_${hat.key}.png", Modifier.fillMaxSize()) }
        }

        val heights = mapOf(DressAnimal.LAMB to 210f, DressAnimal.PUPPY to 220f, DressAnimal.KITTEN to 210f)
        val hatTop = mapOf(DressAnimal.LAMB to 0.06f, DressAnimal.PUPPY to 0.02f, DressAnimal.KITTEN to 0.08f)
        for (a in DressAnimal.entries) {
            val height = u(heights.getValue(a))
            val glow = game.glowAnimal == a
            Box(
                Modifier.at(animalX(a), h - height / 2 - u(12f), height * 0.9f, height)
                    .clickable(remember { MutableInteractionSource() }, null) { game.tapAnimal(a) }
            ) {
                if (glow) Box(Modifier.align(Alignment.Center).size(height * 0.8f).alpha(0.25f + 0.35f * pulse).clip(CircleShape).background(Color.White))
                Hero("k_${a.name.lowercase()}.png", game.shaking == a, game.hopping == a, Modifier.fillMaxSize())
                game.wearing[a]?.let { hat ->
                    AssetImage("k_${hat.key}.png", Modifier.align(Alignment.TopCenter).offset(y = height * (hatTop.getValue(a) - 0.08f)).size(height * 0.46f))
                }
            }
        }

        // Мишка-ведущий в правом нижнем углу; когда слушает — «ушко»
        Box(Modifier.at(w - u(92f), h - u(118f) + bob.dp, u(200f), u(250f))) {
            AssetImage(if (game.bearHappy) "move_muscle.png" else "move_wave.png", Modifier.fillMaxSize())
            if (model.listening) Box(
                Modifier.offset(u(-6f), u(30f)).scale(0.92f + 0.2f * pulse).size(u(44f)).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) { Text("👂", fontSize = (24 * s).sp) }
        }

        game.pointAt?.let { at ->
            val px = if (at == "hat") hatX(game.wantHat) else animalX(game.target)
            val py = if (at == "hat") u(92f) else h - u(150f)
            Box(Modifier.at(px, py, u(60f), u(60f)).scale(0.7f + 0.8f * pulse).alpha(0.9f * (1 - pulse)).border(4.dp, Color.White, CircleShape))
            Text("👆", fontSize = (44 * s).sp, modifier = Modifier.offset(px - u(8f), py))
        }

        if (game.finished) {
            for (i in 0 until 14) {
                val fall by rememberInfiniteTransition(label = "c$i").animateFloat(-0.05f, 0.85f, infiniteRepeatable(tween(2200, delayMillis = i * 120)), label = "f")
                Text(if (i % 3 == 0) "🎉" else "⭐", fontSize = 28.sp, modifier = Modifier.offset(w * (i / 14f) + 20.dp, h * fall))
            }
        }

        GameTopBar(game.stars, game.rounds) { game.repeatTask() }
    }
}

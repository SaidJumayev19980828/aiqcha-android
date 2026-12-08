package com.aiqcha.kid.rooms

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.Screen
import com.aiqcha.kid.games.GameSound
import com.aiqcha.kid.games.SparkLayer
import com.aiqcha.kid.games.Sparks
import com.aiqcha.kid.net.Live
import com.aiqcha.kid.why.WhyStickers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.math.sin
import kotlin.random.Random

// «Уроки» — порт LessonsRoom.swift: Мишка спрашивает голосом, на экране три большие картинки. Ответ — тап или слово вслух.
// Верно: звёздочка и объяснение. Неверно: «это собачка, попробуй ещё»; после двух промахов правильная светится.
// Кнопок нет: в конце (или после минуты тишины) Мишка сам ведёт на полянку.

data class LessonsQuestion(val key: String, val options: List<String>, val answer: String, val icon: String,
                           val ru: String, val uz: String, val yesRu: String, val yesUz: String) {
    fun ask(l: Lang) = if (l == Lang.UZ) uz else ru
    fun yes(l: Lang) = if (l == Lang.UZ) yesUz else yesRu
}

object LessonsContent {
    val questions = listOf(
        LessonsQuestion("cat", listOf("kitten", "puppy", "duck"), "kitten", "🐱", "Кто говорит «мяу»?", "Kim «miyov» deydi?",
            "Правильно! Котёнок говорит: мяу!", "To‘g‘ri! Mushukcha miyov deydi!"),
        LessonsQuestion("dog", listOf("frog", "kitten", "puppy"), "puppy", "🐶", "Кто говорит «гав-гав»?", "Kim «vov-vov» deydi?",
            "Ура! Собачка говорит: гав-гав!", "Ura! Kuchukcha vov-vov deydi!"),
        LessonsQuestion("duck", listOf("duck", "bee", "puppy"), "duck", "🦆", "Кто говорит «кря-кря»?", "Kim «g‘aq-g‘aq» deydi?",
            "Молодец! Уточка говорит: кря-кря!", "Barakalla! O‘rdakcha g‘aq-g‘aq deydi!"),
        LessonsQuestion("frog", listOf("kitten", "frog", "fish"), "frog", "🐸", "Кто говорит «ква-ква»?", "Kim «vaq-vaq» deydi?",
            "Умница! Лягушка говорит: ква-ква!", "Barakalla! Qurbaqa vaq-vaq deydi!"),
        LessonsQuestion("sun", listOf("moon", "star", "sun"), "sun", "☀️", "Что светит днём и греет нас?", "Kunduzi nima porlab, bizni isitadi?",
            "Правильно! Солнышко светит днём и греет нас!", "To‘g‘ri! Quyosh kunduzi porlab, bizni isitadi!"),
        LessonsQuestion("rain", listOf("sun", "raincloud", "flower"), "raincloud", "🌧️", "Откуда идёт дождик?", "Yomg‘ir qayerdan yog‘adi?",
            "Да! Дождик идёт из тучки!", "Ha! Yomg‘ir bulutdan yog‘adi!"),
        LessonsQuestion("moon", listOf("sun", "rainbow", "moon"), "moon", "🌙", "Что видно ночью на небе?", "Kechasi osmonda nima ko‘rinadi?",
            "Да! Ночью на небе светит луна!", "Ha! Kechasi osmonda oy porlaydi!"),
    )

    private val names = mapOf(
        "kitten" to ("котёнок" to "mushukcha"), "puppy" to ("собачка" to "kuchukcha"), "duck" to ("уточка" to "o‘rdakcha"),
        "frog" to ("лягушка" to "qurbaqa"), "bee" to ("пчёлка" to "asalari"), "fish" to ("рыбка" to "baliqcha"),
        "sun" to ("солнышко" to "quyosh"), "moon" to ("луна" to "oy"), "star" to ("звёздочка" to "yulduzcha"),
        "raincloud" to ("тучка" to "bulut"), "flower" to ("цветочек" to "gulcha"), "rainbow" to ("радуга" to "kamalak"),
    )

    private val hear = mapOf(
        "kitten" to "(кот|кош|мяу|mushuk|miyov)", "puppy" to "(соба|пёс|пес|гав|kuchuk|it\\b|vov)",
        "duck" to "(утк|уточ|кря|o.?rdak|g.?aq)", "frog" to "(лягу|ква|qurbaqa|vaq)", "bee" to "(пчел|пчёл|asalari)",
        "fish" to "(рыб|baliq)", "sun" to "(солн|quyosh)", "moon" to "(лун|месяц|\\boy\\b)", "star" to "(звезд|звёзд|yulduz)",
        "raincloud" to "(туч|облак|bulut)", "flower" to "(цвет|gul)", "rainbow" to "(радуг|kamalak)",
    )

    val emoji = mapOf(
        "kitten" to "🐱", "puppy" to "🐶", "duck" to "🦆", "frog" to "🐸", "bee" to "🐝", "fish" to "🐟",
        "sun" to "☀️", "moon" to "🌙", "star" to "⭐️", "raincloud" to "🌧️", "flower" to "🌸", "rainbow" to "🌈",
    )

    val stickerKeys get() = questions.flatMap { it.options }.distinct()

    fun intro(l: Lang) = if (l == Lang.UZ) "Darsga xush kelibsan! Men so‘rayman, sen rasmni bos!" else "Добро пожаловать на урок! Я спрашиваю, а ты нажимай на картинку!"
    fun end(l: Lang) = if (l == Lang.UZ) "Sen aqllisan! Hammasini bilasan!" else "Ты умница! Ты всё знаешь!"
    fun no(key: String, l: Lang) = names[key].let { if (l == Lang.UZ) "Bu ${it?.second}! Yana urinib ko‘r!" else "Это ${it?.first}! Попробуй ещё!" }

    fun heardKey(text: String, options: List<String>): String? {
        val t = text.lowercase()
        return options.firstOrNull { k -> hear[k]?.let { Regex(it).containsMatchIn(t) } == true }
    }
}

class LessonsFlow(private val model: AppModel, private val sound: GameSound, private val scope: CoroutineScope) {
    var index by mutableIntStateOf(-1)
    var showQuestion by mutableStateOf(false)
    val options = mutableStateListOf<String>()
    var stars by mutableIntStateOf(0)
    var right by mutableStateOf<String?>(null)
    var hint by mutableStateOf<String?>(null)
    val shakes = mutableStateMapOf<String, Int>()
    val sparks = Sparks()

    private var home: Screen? = null
    private var pick: CompletableDeferred<String>? = null
    private var busy = true
    private var listenJob: Job? = null
    private var speech: Job? = null
    private val cache = mutableMapOf<String, ByteArray>()

    val question get() = LessonsContent.questions.getOrNull(index)
    private val alive get() = model.screen == home

    suspend fun run() {
        home = model.screen
        delay(900)                                       // «Darslar!» с полянки договорено
        if (!alive) return
        warm()
        play()
        if (alive) model.backToGlade()
    }

    fun shutdown() { listenJob?.cancel(); speech?.cancel(); model.stopVoice(); sound.stop() }

    fun tap(key: String) {
        if (busy || right != null) return
        val p = pick ?: return
        busy = true
        p.complete(key)
    }

    private suspend fun play() {
        val lang = model.lang
        Live.event("block", "урок", mapOf("room" to "lessons"))
        model.clip = "Wave_One_Hand"
        say(LessonsContent.intro(lang), null)
        for ((n, q) in LessonsContent.questions.withIndex()) {
            if (!alive) return
            right = null; hint = null; shakes.clear()
            index = n; options.clear(); options.addAll(q.options); showQuestion = true
            if (!ask(q, lang) || !alive) return
            stars = n + 1
            say(q.yes(lang), null)
            if (!alive) return
            delay(500)
            options.clear()
        }
        showQuestion = false
        model.clip = "Hop_with_Arms_Raised"
        val colors = listOf(Color(0xFFFFD54A), Color(0xFFFF8FB1), Color(0xFF6EE07A), Color(0xFF5AB8FF))
        scope.launch { for (k in 0 until 5) { sparks.sparkle(Random.nextDouble(0.15, 0.85), Random.nextDouble(0.2, 0.6), 40, colors[k % 4]); delay(280) } }
        say(LessonsContent.end(lang), null)
        model.clip = "Happy_Sway_Standing"
        delay(1600)
    }

    /** Три картинки; true — выбрана правильная; false — около минуты тишины. */
    private suspend fun ask(q: LessonsQuestion, lang: Lang): Boolean {
        var miss = 0
        speech = scope.launch {
            say(q.ask(lang), "Talk_with_Right_Hand_Open")
            if (right == null && !busy) { model.clip = "Idle_9"; listen(q) }
        }
        while (coroutineContext.isActive && alive) {
            val p = CompletableDeferred<String>()
            pick = p
            busy = false
            val key = withTimeoutOrNull(60_000) { p.await() } ?: run { pick = null; return false }
            pick = null
            listenJob?.cancel(); speech?.cancel(); model.stopVoice()
            if (key == q.answer) {
                right = key
                sound.chime()
                sparks.sparkle(0.5 + 0.22 * (q.options.indexOf(key) - 1), 0.5, 30, Color(0xFFFFD54A))
                model.clip = "Hop_with_Arms_Raised"
                return true
            }
            miss += 1
            shakes[key] = (shakes[key] ?: 0) + 1
            sound.bump()
            say(LessonsContent.no(key, lang), "Shrug")
            if (!alive) return false
            if (miss >= 2) hint = q.answer
            model.clip = "Idle_9"
            listen(q)
        }
        return false
    }

    /** 15 секунд слушает ответ вслух. */
    private fun listen(q: LessonsQuestion) {
        listenJob?.cancel()
        listenJob = scope.launch {
            val until = System.currentTimeMillis() + 15_000
            while (isActive && alive && right == null && !busy) {
                val left = (until - System.currentTimeMillis()) / 1000.0
                if (left < 1) break
                val text = model.hearChild(left, 1.0, 5.0) ?: continue
                Live.event("stt", text, mapOf("room" to "lessons"))
                LessonsContent.heardKey(text, q.options)?.let { tap(it); return@launch }
            }
        }
    }

    private fun warm() {
        val lang = model.lang
        val lines = listOf(LessonsContent.intro(lang)) + LessonsContent.questions.flatMap { listOf(it.ask(lang), it.yes(lang)) } + LessonsContent.end(lang)
        scope.launch { for (line in lines) { if (!alive) return@launch; data(line) } }
    }

    private suspend fun data(text: String): ByteArray? = cache[text] ?: model.voiceData(text)?.also { cache[text] = it }

    private suspend fun say(text: String, clip: String?) {
        if (!alive) return
        clip?.let { model.clip = it }
        Live.event("say", text, mapOf("room" to "lessons"))
        val d = data(text)
        if (!alive) return
        if (d != null) model.playVoice(d) else delay(1200L + text.length * 50L)
    }
}

/** Класс: звёзды, вопрос сверху, три картинки справа от Мишки (Мишка стоит на 15% ширины). */
@Composable
fun LessonsRoomView(model: AppModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sound = remember { GameSound(context) }
    val flow = remember { LessonsFlow(model, sound, scope) }
    LaunchedEffect(Unit) {
        LessonsContent.stickerKeys.forEach { WhyStickers.load(it) }
        flow.run()
    }
    DisposableEffect(Unit) { onDispose { flow.shutdown() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        val pillFont = minOf(w.value * 0.032f, h.value * 0.052f).coerceIn(18f, 40f)
        val pillTop = maxOf(h.value * 0.04f, 10f)
        val top = pillTop + pillFont * 2.3f + 8
        val room = maxOf(h.value - top - 20, 90f)
        val left = w.value * 0.30f
        val span = w.value * 0.67f
        val tile = maxOf(minOf(minOf(w.value * 0.20f, h.value * 0.38f).coerceIn(100f, 250f), room - 26, span / 3 - 14), 70f)
        val midY = top + room / 2

        Row(Modifier.padding(start = 90.dp, top = 28.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            LessonsContent.questions.indices.forEach { n ->
                Text("★", fontSize = 24.sp, fontWeight = FontWeight.Black, color = if (n < flow.stars) Color(0xFFFFD54A) else Color.White.copy(alpha = 0.35f))
            }
        }

        val q = flow.question
        if (flow.showQuestion && q != null) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = pillTop.dp, end = (w.value * 0.06f).dp).widthIn(max = w * 0.6f)
                    .shadow(16.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(Color(0xFFFFF7E0))
                    .padding(start = (pillFont * 0.45f).dp, end = (pillFont * 0.8f).dp, top = (pillFont * 0.25f).dp, bottom = (pillFont * 0.25f).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((pillFont * 0.35f).dp),
            ) {
                Text(q.icon, fontSize = (pillFont * 1.4f).sp)
                Text(q.ask(model.lang), fontSize = pillFont.sp, fontWeight = FontWeight.Black, color = Color(0xFF2F5A2A), maxLines = 2)
            }
        }

        flow.options.forEachIndexed { n, k ->
            key("${flow.index}-$k") {
                val cx = left + span * (n * 2 + 1) / 6
                LessonsTile(k, tile, n, flow.right == k, flow.hint == k && flow.right == null, flow.shakes[k] ?: 0,
                    Modifier.offset((cx - tile / 2).dp, (midY - tile / 2).dp)) { flow.tap(k) }
            }
        }
        SparkLayer(flow.sparks)
    }
}

@Composable
private fun LessonsTile(key: String, size: Float, order: Int, isRight: Boolean, isHint: Boolean, shakes: Int, modifier: Modifier, onTap: () -> Unit) {
    val appear = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { delay(order * 120L); appear.animateTo(1f, spring(0.6f)) }
    val grow by animateFloatAsState(if (isRight) 1.12f else 1f, label = "g")
    val shake = remember { Animatable(0f) }
    LaunchedEffect(shakes) { if (shakes > 0) { shake.snapTo(0f); shake.animateTo(1f, tween(500)) } }
    val ring by rememberInfiniteTransition(label = "ring").animateFloat(1f, 14f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "r")
    val radius = minOf(28f, size * 0.2f).dp
    val shape = RoundedCornerShape(radius)
    Box(
        modifier.size(size.dp)
            .graphicsLayer {
                val sc = appear.value * grow
                scaleX = sc; scaleY = sc
                alpha = ((appear.value - 0.3f) / 0.7f).coerceIn(0f, 1f)
                translationX = (10 * sin(shake.value * Math.PI * 6)).toFloat() * density
            }
            .shadow(14.dp, shape).clip(shape).background(Color(0xFFFFFDF6))
            .then(if (isRight) Modifier.border(8.dp, Color(0xFF6EE07A), shape) else if (isHint) Modifier.border(ring.dp, Color(0xE6FFD54A), shape) else Modifier)
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = WhyStickers.images[key]
        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size((size * 0.78f).dp))
        else Text(LessonsContent.emoji[key] ?: "", fontSize = (size * 0.5f).sp)
    }
}

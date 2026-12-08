package com.aiqcha.kid.games

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.Portal
import com.aiqcha.kid.Screen
import com.aiqcha.kid.ui.AssetImage
import com.aiqcha.kid.why.frameClock
import com.aiqcha.kid.why.nowSeconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// Комната «Игры» — порт GamesRoom.swift: выбор игры (Базар, Наряди, Повторяй за Мишкой) и сама «Повторяй за Мишкой».

/** Движения «Повторяй за Мишкой» (GMOVES с сайта). reps — сколько раз под счёт; loop — сколько секунд без остановки. */
data class GamesMove(val key: String, val icon: String, val reps: Int = 0, val loop: Double = 0.0, val tune: Boolean = false) {
    companion object {
        val all = listOf(
            GamesMove("jump", "🐰", reps = 3), GamesMove("up", "🙌", reps = 3), GamesMove("squat", "🐸", reps = 3),
            GamesMove("muscle", "💪", reps = 2), GamesMove("dance", "💃", loop = 7.0, tune = true),
        )
    }
}

object GamesLines {
    val text = mapOf(
        "uz_g_intro" to "Keling, o‘ynaymiz! Menga qara va takrorla!", "ru_g_intro" to "Давай играть! Смотри на меня и повторяй!",
        "uz_g_jump" to "Quyonchadek sakraymiz!", "ru_g_jump" to "Прыгаем, как зайчик!",
        "uz_g_up" to "Qo‘llarni tepaga! Osmonga cho‘zilamiz!", "ru_g_up" to "Ручки вверх! Тянемся до неба!",
        "uz_g_squat" to "O‘tirib turamiz! Pastga va tepaga!", "ru_g_squat" to "Приседаем! Вниз и вверх!",
        "uz_g_muscle" to "Qanchalik kuchli ekaningni ko‘rsat!", "ru_g_muscle" to "Покажи, какой ты сильный!",
        "uz_g_dance" to "Endi raqs tushamiz!", "ru_g_dance" to "А теперь танцуем!",
        "ru_g_n1" to "Раз!", "ru_g_n2" to "Два!", "ru_g_n3" to "Три!",
        "uz_g_p1" to "Barakalla!", "uz_g_p2" to "Ura! Zo‘r!", "uz_g_p3" to "Juda yaxshi chiqdi!",
        "ru_g_p1" to "Молодец!", "ru_g_p2" to "Ура! Здорово!", "ru_g_p3" to "Отлично получилось!",
        "uz_g_bye" to "Sen zo‘rsan! Haqiqiy sportchisan!", "ru_g_bye" to "Ты молодец! Настоящий спортсмен!",
    )
    val order = listOf("g_intro", "g_jump", "g_n1", "g_n2", "g_n3", "g_p1", "g_up", "g_p2", "g_squat", "g_p3", "g_muscle", "g_dance", "g_bye")
}

/**
 * Реплики игры: узбекские — готовые mp3 с сайта (/bear/uz_g_*.mp3, «Ikki/Uch» лежат в приложении),
 * остальные — голос Мишки с сервера по точному тексту (эти фразы уже в кэше сервера).
 */
class GamesVoiceBox(private val model: AppModel, private val scope: CoroutineScope) {
    private val ready = mutableMapOf<String, Deferred<ByteArray?>>()

    fun preload(keys: List<String>) {
        var before: Deferred<ByteArray?>? = null
        for (key in keys) {
            val prev = before
            val job = ready.getOrPut(key) { scope.async { prev?.await(); download(key) } }
            before = job
        }
    }

    suspend fun data(key: String, patience: Double): ByteArray? {
        val job = ready.getOrPut(key) { scope.async { download(key) } }
        var waited = 0.0
        while (!job.isCompleted && waited < patience) { delay(80); waited += 0.08 }
        return if (job.isCompleted) job.await() else null
    }

    private suspend fun download(key: String): ByteArray? {
        val name = "${model.lang.code}_$key"
        model.assetBytes("$name.mp3")?.let { return it }
        if (model.lang == Lang.UZ) {
            val got = withContext(Dispatchers.IO) {
                try {
                    val c = URL("https://app.aiqcha.com/bear/$name.mp3").openConnection() as HttpURLConnection
                    c.connectTimeout = 20_000; c.readTimeout = 20_000
                    if (c.responseCode == 200) c.inputStream.use { it.readBytes() }.takeIf { it.size > 500 } else null
                } catch (e: Exception) { null }
            }
            if (got != null) return got
        }
        val text = GamesLines.text[name] ?: return null
        return model.voiceData(text)
    }
}

/** Искры (sparkle на сайте): вспышки точек, разлетаются и падают. */
class Sparks {
    data class Spark(val vx: Double, val vy: Double, val life: Double, val radius: Double)
    data class Burst(val born: Double, val x: Double, val y: Double, val color: Color, val sparks: List<Spark>)

    val bursts = mutableStateListOf<Burst>()

    fun sparkle(x: Double, y: Double, count: Int, color: Color = Color(0xFFFFF6C8)) {
        val now = nowSeconds()
        bursts.removeAll { now - it.born >= 1.7 }
        val sparks = List(count) {
            val angle = Random.nextDouble(0.0, 2 * Math.PI)
            val speed = 80 + Random.nextDouble(0.0, 380.0)
            Spark(cos(angle) * speed, sin(angle) * speed - 60, 0.7 + Random.nextDouble(0.0, 0.9), 2 + Random.nextDouble(0.0, 4.0))
        }
        bursts += Burst(now, x, y, color, sparks)
    }
}

@Composable
fun SparkLayer(sparks: Sparks, modifier: Modifier = Modifier) {
    if (sparks.bursts.isEmpty()) return
    val now = frameClock()
    Canvas(modifier.fillMaxSize()) {
        for (burst in sparks.bursts) {
            val t = now - burst.born
            if (t < 0) continue
            val frames = t * 60
            val glide = (1 - 0.97.pow(frames)) / 0.03
            for (s in burst.sparks) {
                if (t >= s.life) continue
                val x = burst.x * size.width + s.vx * glide / 60
                val y = burst.y * size.height + (s.vy * glide + (2 / 0.03) * (frames - glide)) / 60
                val alpha = 1 - t / s.life
                drawCircle(burst.color.copy(alpha = alpha.toFloat().coerceIn(0f, 1f)), (s.radius * (0.5 + alpha)).toFloat(), Offset(x.toFloat(), y.toFloat()))
            }
        }
    }
}

// MARK: - «Повторяй за Мишкой»

class MovesGame(private val model: AppModel, private val sound: GameSound, scope: CoroutineScope) {
    var card by mutableStateOf<GamesMove?>(null)
    var stars by mutableIntStateOf(0)
    val sparks = Sparks()
    private val box = GamesVoiceBox(model, scope)
    private var jumpFlip = Random.nextBoolean()
    private val gold = Color(0xFFFFD54A)

    suspend fun run(onDone: (() -> Unit)?) {
        box.preload(GamesLines.order)
        delay(900)                                         // «O‘yinlar!» договорено
        play()
        if (!coroutineContext.isActive) return
        delay(800)
        if (onDone != null) onDone() else if (model.screen == Screen.Room(Portal.GAMES)) model.backToGlade()
    }

    private suspend fun play() {
        stars = 0; card = null
        model.clip = "Wave_One_Hand"
        voice("g_intro")
        model.clip = "Idle_9"
        delay(300)
        GamesMove.all.forEachIndexed { n, move ->
            if (!coroutineContext.isActive) return
            card = move
            sound.chime()
            model.clip = "Talk_with_Hands_Open"
            voice("g_${move.key}")
            if (move.loop > 0) {
                if (move.tune) sound.tune(move.loop)
                model.clip = if (move.key == "dance" && Random.nextBoolean()) "g_ymca" else clip(move.key)
                val began = System.currentTimeMillis()
                var count = 0
                while (coroutineContext.isActive && System.currentTimeMillis() - began < move.loop * 1000) {
                    count = count % 3 + 1
                    if (!move.tune) sound.boom()
                    val side = if (Random.nextBoolean()) Random.nextDouble(0.15, 0.30) else Random.nextDouble(0.70, 0.85)
                    sparks.sparkle(side, 0.5, 10)
                    voiceAlong("g_n$count", 1100)
                }
                model.clip = "Idle_9"
            } else {
                for (rep in 0 until move.reps) {
                    if (!coroutineContext.isActive) return
                    sound.boom()
                    sparks.sparkle(if (rep % 2 == 1) 0.2 else 0.8, 0.55, 14)
                    voiceAlong("g_n${rep + 1}", 0)
                    rep1(move.key)
                    delay(450)
                }
            }
            stars = n + 1
            sparks.sparkle(0.5, 0.1, 50, gold)
            sound.chime()
            model.clip = "Talk_with_Hands_Open"
            voice("g_p${1 + n % 3}")
            delay(400)
        }
        card = null
        val joy = listOf("happy_jump_m" to 3200L, "Hop_with_Arms_Raised" to 2200L, "Cheer_with_Both_Hands_Up" to 1800L).random()
        model.clip = joy.first
        for (k in 0 until 5) {
            sparks.sparkle(Random.nextDouble(0.15, 0.85), Random.nextDouble(0.2, 0.6), 60, listOf(Color(0xFFFFD54A), Color(0xFFFF8FB1), Color(0xFF6EE07A), Color(0xFF5AB8FF))[k % 4])
        }
        voice("g_bye")
        model.clip = "Idle_9"
    }

    /** Счёт под движение: звук не ждёт дольше секунды, а пауза длится сколько нужно движению. */
    private suspend fun voiceAlong(key: String, pauseMs: Long) {
        val data = box.data(key, 1.0)
        if (pauseMs > 0) {
            val started = System.currentTimeMillis()
            if (data != null) model.playVoice(data)
            val left = pauseMs - (System.currentTimeMillis() - started)
            if (left > 0) delay(left)
        } else if (data != null) model.playVoice(data)
    }

    private suspend fun rep1(key: String) {
        when (key) {
            "jump" -> { jumpFlip = !jumpFlip; if (jumpFlip) once("happy_jump_m", 3200) else once("Hop_with_Arms_Raised", 2200) }
            "up", "squat", "muscle" -> once(clip(key), 1800)
            else -> once(clip(key), 1100)
        }
    }

    private suspend fun once(clip: String, ms: Long) {
        model.clip = clip
        delay(ms)
        model.clip = "Idle_9"
    }

    private suspend fun voice(key: String) {
        val data = box.data(key, 6.0)
        if (data != null) model.playVoice(data)
        else delay(1000L + (GamesLines.text["${model.lang.code}_$key"]?.length ?: 10) * 50L)
    }

    companion object {
        fun clip(key: String) = when (key) {
            "jump" -> "Hop_with_Arms_Raised"
            "up" -> "Cheer_with_Both_Hands_Up"
            "squat" -> "g_airsquat"
            "muscle" -> "g_muscle"
            "dance" -> "Joyful_Dance_with_Hand_Sway"
            else -> "Idle_9"
        }
    }
}

@Composable
fun MovesGameView(model: AppModel, onDone: (() -> Unit)? = null) {
    val context = LocalContext.current
    val sound = remember { GameSound(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val game = remember { MovesGame(model, sound, scope) }
    LaunchedEffect(Unit) { game.run(onDone) }
    DisposableEffect(Unit) { onDispose { sound.stop(); model.stopVoice() } }
    Box(Modifier.fillMaxSize()) {
        SparkLayer(game.sparks)
        Row(Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GamesMove.all.indices.forEach { i ->
                Text("★", fontSize = 30.sp, color = if (i < game.stars) Color(0xFFFFD54A) else Color.White.copy(alpha = 0.35f))
            }
        }
        game.card?.let { move ->
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).shadow(14.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50))
                .background(Color(0xFFFFF7E0)).padding(horizontal = 26.dp, vertical = 8.dp)) {
                Text(move.icon, fontSize = 54.sp)
            }
        }
    }
}

// MARK: - Выбор игры

enum class GamePick { BAZAAR, DRESS, MOVES }

/** Комната игр: сначала ребёнок выбирает игру — «Базар», «Наряди» или «Повторяй за Мишкой». */
@Composable
fun GamesRoomView(model: AppModel, bear: @Composable () -> Unit) {
    var pick by rememberSaveable { mutableStateOf<GamePick?>(null) }
    when (pick) {
        GamePick.BAZAAR -> BazaarGameView(model)
        GamePick.DRESS -> DressGameView(model)
        GamePick.MOVES -> { bear(); MovesGameView(model) }
        null -> {
            bear()
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = maxWidth; val h = maxHeight
                val d = minOf(w * 0.22f, h * 0.48f)
                val d2 = d * 0.78f
                Choice(d, Modifier.offset(w * 0.19f - d / 2, h * 0.42f - d / 2), 0, { pick = GamePick.BAZAAR }) {
                    AssetImage("bz_noon.jpg", Modifier.fillMaxSize(), ContentScale.Crop)
                    AssetImage("bz_non.png", Modifier.fillMaxSize().padding(d * 0.2f).offset(y = d * 0.1f))
                }
                Choice(d2, Modifier.offset(w * 0.5f - d2 / 2, h * 0.2f - d2 / 2), 200, { pick = GamePick.DRESS }) {
                    AssetImage("k_bg_dress.jpg", Modifier.fillMaxSize(), ContentScale.Crop)
                    AssetImage("k_crown.png", Modifier.fillMaxSize().padding(d2 * 0.24f))
                }
                Choice(d, Modifier.offset(w * 0.81f - d / 2, h * 0.42f - d / 2), 400, { pick = GamePick.MOVES }) {
                    Box(Modifier.fillMaxSize().background(Color(0xFFF5A623)))
                    AssetImage("move_jump.png", Modifier.fillMaxSize().padding(d * 0.1f))
                }
            }
        }
    }
}

@Composable
private fun Choice(d: Dp, modifier: Modifier, delayMs: Int, onTap: () -> Unit, inner: @Composable () -> Unit) {
    val bob by rememberInfiniteTransition(label = "choice").animateFloat(0f, -6f, infiniteRepeatable(tween(1500, delayMillis = delayMs), RepeatMode.Reverse), label = "b")
    Box(
        modifier.offset(y = bob.dp).size(d).shadow(14.dp, CircleShape).clip(CircleShape).border(6.dp, Color.White, CircleShape)
            .clickable(remember { MutableInteractionSource() }, null, onClick = onTap)
    ) { inner() }
}

/** Верхняя полоса игр: 🔊 — повторить задание, справа звёзды. */
@Composable
fun GameTopBar(stars: Int, total: Int, onRepeat: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.TopStart).padding(start = 84.dp, top = 14.dp).size(52.dp).shadow(6.dp, CircleShape).clip(CircleShape)
                .background(Color(0xF2FFF4DC)).clickable(onClick = onRepeat),
            contentAlignment = Alignment.Center,
        ) { Text("🔊", fontSize = 22.sp) }
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 84.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.25f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0 until total) Text("⭐", fontSize = 22.sp, modifier = Modifier.alpha(if (i < stars) 1f else 0.28f))
        }
    }
}


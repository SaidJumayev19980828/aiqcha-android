package com.aiqcha.kid.games

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Portal
import com.aiqcha.kid.Screen
import com.aiqcha.kid.ui.AssetImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// «Лавка на базаре» — порт BazaarGame.swift. Утро: зайчик просит N гранатов (выбрать тарелку),
// полдень: ёжик просит N лепёшек (нажать N раз), вечер: утёнок платит монетками (посчитать и найти цифру), финал — звезда.

enum class BazaarScene { BUNNY, HEDGEHOG, DUCK, FINALE }

class BazaarGame(private val model: AppModel, private val sound: GameSound, private val scope: CoroutineScope) {
    var scene by mutableStateOf(BazaarScene.BUNNY)
    var n by mutableIntStateOf(3)
    var stars by mutableIntStateOf(0)
    val plates = mutableStateListOf<Int>()
    var plateOK by mutableStateOf<Int?>(null)
    val breads = mutableStateListOf<Int>()
    val flying = mutableStateListOf<Int>()
    val landed = mutableStateListOf<Int>()
    var given by mutableIntStateOf(0)
    var coinDrop by mutableStateOf(false)
    val counted = mutableStateMapOf<Int, Int>()
    val choices = mutableStateListOf<Int>()
    var pickedOK by mutableStateOf<Int?>(null)
    var shaking by mutableStateOf<String?>(null)
    var hopping by mutableStateOf<String?>(null)

    private val voice = GameVoice(model, scope, "bazaar")
    private var busy = false
    private var onDone: (() -> Unit)? = null

    suspend fun start(count: Int?, onDone: (() -> Unit)?) {
        this.onDone = onDone
        n = (count ?: 3).coerceIn(1, 6)
        voice.say("Мы открываем лавку на базаре! Помоги мне продавать!", "Biz bozorda do‘kon ochamiz! Menga sotishga yordam ber!")
        setupBunny()
    }

    fun shutdown() { voice.hush(); sound.stop() }

    fun repeatTask() = when (scene) {
        BazaarScene.BUNNY -> promptBunny()
        BazaarScene.HEDGEHOG -> promptHedgehog()
        BazaarScene.DUCK -> if (counted.size < n) promptDuck() else promptChoose()
        BazaarScene.FINALE -> {}
    }

    private fun plural(k: Int, one: String, few: String, many: String): String {
        val t = k % 100; val u = k % 10
        return when { t in 11..14 -> many; u == 1 -> one; u in 2..4 -> few; else -> many }
    }

    private suspend fun praise() {
        val i = (0..2).random()
        voice.say(listOf("Правильно! Спасибо!", "Молодец! Спасибо!", "Ура! Всё верно!")[i], listOf("To‘g‘ri! Rahmat!", "Barakalla! Rahmat!", "Ura! Hammasi to‘g‘ri!")[i])
    }

    private fun oops(who: String) {
        shaking = who
        scope.launch { delay(500); if (shaking == who) shaking = null }
        voice.speak("Посчитай ещё раз!", "Yana bir sanab ko‘r!")
    }

    private fun hop(who: String) {
        hopping = who
        scope.launch { delay(1400); if (hopping == who) hopping = null }
    }

    private fun others(count: Int) = listOf(n - 1, n + 1, n + 2, n - 2).filter { it in 1..6 }.distinct().shuffled().take(count)

    // утро — зайчик
    private fun setupBunny() {
        scene = BazaarScene.BUNNY
        plates.clear(); plates.addAll((listOf(n) + others(2)).shuffled())
        plateOK = null
        promptBunny()
    }

    private fun promptBunny() = voice.speak(
        "Зайчик просит $n ${plural(n, "гранат", "граната", "гранатов")}. Нажми на тарелку, где столько гранатов!",
        "Quyoncha $n ta anor so‘rayapti. Shuncha anor bor likopchani bos!",
    )

    fun tapPlate(index: Int) {
        if (scene != BazaarScene.BUNNY || busy || plateOK != null) return
        if (plates[index] == n) {
            busy = true; plateOK = index
            sound.chime(); hop("bunny"); voice.hush()
            scope.launch { praise(); stars += 1; delay(400); busy = false; setupHedgehog() }
        } else oops("bunny")
    }

    // полдень — ёжик
    private fun setupHedgehog() {
        scene = BazaarScene.HEDGEHOG
        breads.clear(); breads.addAll(0 until minOf(n + 2, 6))
        flying.clear(); landed.clear(); given = 0; coinDrop = false
        promptHedgehog()
    }

    private fun promptHedgehog() = voice.speak(
        "Ёжик хочет $n ${plural(n, "лепёшку", "лепёшки", "лепёшек")}. Дай ему!",
        "Tipratikan $n ta non so‘rayapti. Unga ber!",
    )

    fun tapBread(id: Int) {
        if (scene != BazaarScene.HEDGEHOG || busy || id in flying) return
        if (given >= n) { oops("hedgehog"); return }
        sound.boom()
        flying += id
        scope.launch {
            delay(560)
            landed += id
            given += 1
            val k = given
            if (k < n) voice.speak("$k", "$k")
            else {
                busy = true
                sound.chime(); hop("hedgehog"); coinDrop = true; voice.hush()
                voice.say("$k!", "$k!")
                praise(); stars += 1; delay(400); busy = false; setupDuck()
            }
        }
    }

    // вечер — утёнок
    private fun setupDuck() {
        scene = BazaarScene.DUCK
        counted.clear(); choices.clear(); pickedOK = null
        promptDuck()
    }

    private fun promptDuck() = voice.speak("Утёнок платит монетками. Посчитай их — нажимай на каждую!", "O‘rdakcha tangalar bilan to‘layapti. Har biriga bosib sanab chiq!")
    private fun promptChoose() = voice.speak("Сколько монеток? Найди такую цифру!", "Nechta tanga? Shu raqamni top!")

    fun tapCoin(index: Int) {
        if (scene != BazaarScene.DUCK || busy || counted[index] != null) return
        sound.boom()
        val k = counted.size + 1
        counted[index] = k
        if (k < n) voice.speak("$k", "$k")
        else {
            busy = true; voice.hush()
            scope.launch {
                voice.say("$k!", "$k!")
                choices.clear(); choices.addAll((listOf(n) + others(2)).shuffled())
                busy = false
                promptChoose()
            }
        }
    }

    fun tapDigit(value: Int) {
        if (scene != BazaarScene.DUCK || busy || choices.isEmpty() || pickedOK != null) return
        if (value == n) {
            busy = true; pickedOK = value
            sound.chime(); hop("duck"); voice.hush()
            scope.launch { praise(); stars += 1; delay(300); busy = false; finale() }
        } else oops("duck")
    }

    private suspend fun finale() {
        scene = BazaarScene.FINALE
        sound.chime()
        voice.say("Лавка закрыта! Ты отлично торговал! Держи звезду!", "Do‘kon yopildi! Sen zo‘r sotuvchisan! Mana senga yulduz!")
        delay(2500)
        onDone?.let { it(); return }
        if (model.screen == Screen.Room(Portal.GAMES)) model.backToGlade()
    }
}

@Composable
fun BazaarGameView(model: AppModel, count: Int? = null, onDone: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sound = remember { GameSound(context) }
    val game = remember { BazaarGame(model, sound, scope) }
    LaunchedEffect(Unit) { game.start(count, onDone) }
    DisposableEffect(Unit) { onDispose { game.shutdown() } }
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(0f, -4f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "b")

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        val s = minOf(w.value / 844f, h.value / 390f)
        val bg = when (game.scene) { BazaarScene.BUNNY -> "bz_morning.jpg"; BazaarScene.HEDGEHOG -> "bz_noon.jpg"; else -> "bz_evening.jpg" }
        AssetImage(bg, Modifier.fillMaxSize().alpha(if (game.scene == BazaarScene.FINALE) 0.85f else 1f), ContentScale.Crop)
        if (game.scene == BazaarScene.FINALE) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f)))
        when (game.scene) {
            BazaarScene.BUNNY -> Bunny(game, w, h, s)
            BazaarScene.HEDGEHOG -> Hedgehog(game, w, h, s, bob)
            BazaarScene.DUCK -> Duck(game, w, h, s, bob)
            BazaarScene.FINALE -> Finale(game, w, h, s)
        }
        GameTopBar(game.stars, 3) { game.repeatTask() }
    }
}

private fun u(v: Float, s: Float): Dp = (v * s).dp

@Composable
private fun Digit(value: Int, size: Dp) {
    Box {
        Text("$value", fontSize = (size.value).sp, fontWeight = FontWeight.Black, color = Color(0xFFC97F0E), modifier = Modifier.offset(y = size * 0.06f))
        Text("$value", fontSize = (size.value).sp, fontWeight = FontWeight.Black, color = Color.White)
    }
}

@Composable
private fun OrderBubble(game: BazaarGame, item: String, s: Float, modifier: Modifier, filled: Int? = null) {
    Row(
        modifier.shadow(12.dp, RoundedCornerShape(u(22f, s))).clip(RoundedCornerShape(u(22f, s))).background(Color.White)
            .padding(horizontal = u(12f, s), vertical = u(8f, s)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(8f, s)),
    ) {
        Digit(game.n, u(34f, s))
        AssetImage(item, Modifier.size(u(42f, s)))
        if (filled != null) {
            Box(Modifier.width(2.dp).height(u(30f, s)).background(Color(0xFFEAD9B5)))
            for (i in 0 until game.n) {
                val done = i < filled
                Box(
                    Modifier.size(u(30f, s)).clip(CircleShape).background(if (done) Color(0xFF3FA35B) else Color(0xFFF6EEDC))
                        .border(2.dp, Color(0xFFD9C39B), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (done) Text("✓", fontSize = (16 * s).sp, fontWeight = FontWeight.Bold, color = Color.White) }
            }
        }
    }
}

@Composable
private fun Bunny(game: BazaarGame, w: Dp, h: Dp, s: Float) {
    val counter = h * 0.6f
    Hero("bz_bunny.png", game.shaking == "bunny", game.hopping == "bunny", Modifier.at(w * 0.47f, counter - u(82f, s), u(140f, s), u(175f, s)))
    Box(Modifier.offset(w * 0.66f - u(80f, s), h * 0.17f - u(30f, s))) { OrderBubble(game, "bz_pomegranate.png", s, Modifier) }
    game.plates.forEachIndexed { index, count ->
        val ok = game.plateOK == index
        Box(
            Modifier.at(w * (0.2f + 0.3f * index), counter + u(4f, s), u(190f, s), u(110f, s))
                .clickable(remember { MutableInteractionSource() }, null) { game.tapPlate(index) },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                Modifier.size(u(180f, s), u(66f, s)).shadow(if (ok) 18.dp else 8.dp, RoundedCornerShape(50))
                    .clip(RoundedCornerShape(50)).background(Brush.radialGradient(listOf(Color.White, Color(0xFFE9DCC6))))
                    .then(if (ok) Modifier.border(5.dp, Color(0xFFFFD678), RoundedCornerShape(50)) else Modifier)
            )
            Row(Modifier.padding(bottom = u(22f, s)), horizontalArrangement = Arrangement.spacedBy(u(-10f, s))) {
                repeat(count) { AssetImage("bz_pomegranate.png", Modifier.size(u(50f, s))) }
            }
            if (ok) Box(
                Modifier.offset(u(80f, s), u(-60f, s)).size(u(40f, s)).clip(CircleShape).background(Color(0xFF3FA35B)).border(3.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("✓", fontSize = (22 * s).sp, fontWeight = FontWeight.Bold, color = Color.White) }
        }
    }
    AssetImage("move_wave.png", Modifier.at(u(70f, s), h - u(70f, s), u(160f, s), u(200f, s)))
}

@Composable
private fun BearBehindCounter(x: Dp, top: Dp, counter: Dp, height: Dp, happy: Boolean, bob: Float) {
    Box(Modifier.offset(x - height * 0.35f, top).size(height * 0.7f, (counter - top).coerceAtLeast(1.dp)).clip(RoundedCornerShape(0.dp))) {
        AssetImage(if (happy) "move_muscle.png" else "brand_bear_full.png", Modifier.offset(y = bob.dp).size(height * 0.7f, height), ContentScale.Fit)
    }
}

@Composable
private fun Hedgehog(game: BazaarGame, w: Dp, h: Dp, s: Float, bob: Float) {
    val counter = h * 0.70f
    BearBehindCounter(w * 0.76f, h * 0.14f, counter, u(300f, s), game.coinDrop, bob)
    val basketX = w * 0.11f; val basketY = h * 0.70f
    for (id in game.breads) {
        val fly = id in game.flying
        val x by animateDpAsState(if (fly) basketX else w * (0.33f + 0.1f * id), tween(550), label = "x")
        val y by animateDpAsState(if (fly) basketY else counter - u(22f, s), tween(550), label = "y")
        val sc by animateFloatAsState(if (fly) 0.45f else 1f, tween(550), label = "s")
        if (id !in game.landed) Box(
            Modifier.at(x, y, u(92f, s), u(72f, s)).scale(sc)
                .clickable(remember { MutableInteractionSource() }, null) { game.tapBread(id) }
        ) { AssetImage("bz_non.png", Modifier.fillMaxSize()) }
    }
    Hero("bz_hedgehog.png", game.shaking == "hedgehog", game.hopping == "hedgehog", Modifier.at(w * 0.12f, h - u(112f, s), u(180f, s), u(220f, s)))
    Box(Modifier.offset(w * 0.3f - u(120f, s), h * 0.2f - u(30f, s))) { OrderBubble(game, "bz_non.png", s, Modifier, filled = game.given) }
    if (game.coinDrop) AssetImage("bz_coin.png", Modifier.at(w * 0.25f, counter - u(30f, s), u(64f, s), u(64f, s)))
}

@Composable
private fun Duck(game: BazaarGame, w: Dp, h: Dp, s: Float, bob: Float) {
    val counter = h * 0.72f
    BearBehindCounter(w * 0.22f, h * 0.16f, counter, u(300f, s), game.pickedOK != null, bob)
    Hero("bz_duck.png", game.shaking == "duck", game.hopping == "duck", Modifier.at(w * 0.86f, h - u(112f, s), u(180f, s), u(220f, s)))
    for (i in 0 until game.n) {
        val k = game.counted[i]
        Box(
            Modifier.at(w * 0.42f + u(82f * i, s), counter - u(30f, s), u(80f, s), u(100f, s))
                .clickable(remember { MutableInteractionSource() }, null) { game.tapCoin(i) },
            contentAlignment = Alignment.BottomCenter,
        ) {
            AssetImage("bz_coin.png", Modifier.size(u(66f, s)).shadow(if (k == null) 10.dp else 4.dp, CircleShape))
            if (k != null) Box(
                Modifier.align(Alignment.TopCenter).size(u(32f, s)).clip(CircleShape).background(Color(0xFFF5A623)),
                contentAlignment = Alignment.Center,
            ) { Text("$k", fontSize = (18 * s).sp, fontWeight = FontWeight.Bold, color = Color.White) }
        }
    }
    if (game.choices.isNotEmpty()) {
        Row(
            Modifier.offset(w * 0.5f - u(140f, s), h - u(100f, s)).clip(RoundedCornerShape(50)).background(Color(0x8C3B2A1A))
                .padding(horizontal = u(16f, s), vertical = u(8f, s)),
            horizontalArrangement = Arrangement.spacedBy(u(16f, s)),
        ) {
            for (value in game.choices) {
                Box(
                    Modifier.size(u(74f, s)).clip(CircleShape).background(if (game.pickedOK == value) Color(0xFFF5A623) else Color(0xFFFFF4DC))
                        .clickable { game.tapDigit(value) },
                    contentAlignment = Alignment.Center,
                ) { Digit(value, u(38f, s)) }
            }
        }
    }
}

@Composable
private fun Finale(game: BazaarGame, w: Dp, h: Dp, s: Float) {
    Hero("bz_hedgehog.png", false, false, Modifier.at(w * 0.1f, h - u(90f, s), u(140f, s), u(170f, s)))
    Hero("bz_bunny.png", false, false, Modifier.at(w * 0.25f, h - u(95f, s), u(145f, s), u(180f, s)))
    AssetImage("move_muscle.png", Modifier.at(w * 0.47f, h - u(130f, s), u(220f, s), u(280f, s)))
    Hero("bz_duck.png", false, false, Modifier.at(w * 0.69f, h - u(90f, s), u(140f, s), u(170f, s)))
    Column(Modifier.offset(w * 0.87f - u(80f, s), h * 0.36f - u(80f, s)), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("⭐", fontSize = (96 * s).sp)
        Row(horizontalArrangement = Arrangement.spacedBy(u(4f, s))) { repeat(game.n) { AssetImage("bz_coin.png", Modifier.size(u(34f, s))) } }
    }
}

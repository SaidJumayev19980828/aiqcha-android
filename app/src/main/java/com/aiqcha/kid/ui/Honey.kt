package com.aiqcha.kid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.Prefs
import com.aiqcha.kid.net.BearLink
import com.aiqcha.kid.why.frameClock
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

// «Горшочек мёда» — время демо (порт Honey.swift). В демо ребёнок играет до 20 минут в сутки: пока он на полянке
// и в комнатах, Мишка понемногу ест мёд, горшочек в углу полянки пустеет. Мёд кончился — экран «Мёд закончился»:
// Мишка с пустым горшочком, а для взрослого карточка — оформить подписку или вернуться через сутки.

// Учёт ведёт сервер (POST /api/v1/demo/tick): раз в 10 секунд игры устройство говорит «ребёнок играет», время между
// сообщениями считает сам сервер. Номер устройства — ANDROID_ID: он не меняется при переустановке приложения.
// Без связи горшочек считается на устройстве, с первым ответом сервера снова берётся его счёт.
object DemoHoney {
    private var deviceId: String = ""

    fun init(context: android.content.Context) {
        deviceId = runCatching {
            android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifEmpty { Prefs.get("deviceId") ?: java.util.UUID.randomUUID().toString().also { Prefs.put("deviceId", it) } }
    }

    /** Ответ сервера — главный: остаток и когда новый горшочек. */
    private fun adopt(leftSeconds: Long, refillInSeconds: Long) {
        used = (DAILY_SECONDS - leftSeconds).coerceIn(0, DAILY_SECONDS)
        if (refillInSeconds > 0) started = System.currentTimeMillis() + refillInSeconds * 1000 - REFILL_MS
        else if (used == 0L) started = null
    }

    /** «Сердцебиение» на сервер; false — нет связи (горшочек считается на устройстве). */
    suspend fun sync(playing: Boolean): Boolean {
        if (deviceId.isEmpty() || drained) return false
        val body = org.json.JSONObject().put("deviceId", deviceId).put("platform", "ANDROID").put("playing", playing)
        val r = com.aiqcha.kid.net.Http.post("${com.aiqcha.kid.net.Server.HOME}/api/v1/demo/tick", body, mapOf("X-Aiqcha-Key" to "dev-app-key"), 6_000)
            ?: return false
        if (r.first != 200) return false
        val j = runCatching { org.json.JSONObject(r.second) }.getOrNull() ?: return false
        adopt(j.optLong("leftSeconds", DAILY_SECONDS), j.optLong("refillInSeconds", 0))
        return true
    }

    const val DAILY_SECONDS = 20 * 60L
    const val REFILL_MS = 24 * 3600_000L
    const val GRACE_MS = 90_000L

    private var started: Long?
        get() = Prefs.get("honeyStarted")?.toLongOrNull()
        set(v) = Prefs.put("honeyStarted", v?.toString())
    private var used: Long
        get() = Prefs.get("honeyUsed")?.toLongOrNull() ?: 0
        set(v) = Prefs.put("honeyUsed", v.toString())

    private fun renew(now: Long = System.currentTimeMillis()) {
        val s = started ?: return
        if (now >= s + REFILL_MS) { started = null; used = 0 }
    }

    fun spend(seconds: Long) {
        renew()
        if (started == null) started = System.currentTimeMillis()
        used = minOf(DAILY_SECONDS, used + seconds)
    }

    /** Для проверки в облачной сборке: горшочек сразу пустой. */
    private var drained = false
    fun drain() { drained = true; started = System.currentTimeMillis() - 20 * 60_000L; used = DAILY_SECONDS }

    /** 1 — полный, 0 — пусто. */
    val level: Float get() { renew(); return (1f - used.toFloat() / DAILY_SECONDS).coerceIn(0f, 1f) }
    val empty: Boolean get() = level <= 0f
    val refillAt: Long get() { renew(); return (started ?: System.currentTimeMillis()) + REFILL_MS }

    fun bearLine(lang: Lang) = if (lang == Lang.UZ) "Voy, asal tugab qoldi! Ertaga kel — men yangi asal yig‘ib qo‘yaman!"
        else "Ой, мёд закончился! Приходи завтра — я наберу новый мёд!"

    fun countdown(now: Long = System.currentTimeMillis()): String {
        val left = maxOf(0L, (refillAt - now) / 1000)
        return "%02d:%02d:%02d".format(left / 3600, (left % 3600) / 60, left % 60)
    }
}

@Composable
fun HoneyScreen(model: AppModel) {
    val uz = model.lang == Lang.UZ
    fun t(ru: String, u: String) = if (uz) u else ru
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val ink = Color(0xFF24303D); val muted = Color(0xFF5B6572)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        AssetImage("forest0.jpg", Modifier.fillMaxSize(), ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.35f)))))
        HoneyBear(Modifier.size(w * 0.5f, h))
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = w * 0.04f).width(minOf(w * 0.44f, 440.dp)).heightIn(max = 330.dp)
                .shadow(18.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(Color(0xFFFFF7E6))
                .border(2.dp, Color(0xFFF0B44C), RoundedCornerShape(26.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(t("Мёд на сегодня закончился", "Bugungi asal tugadi"), fontSize = 22.sp, fontWeight = FontWeight.Black, color = ink)
            Text(t("Демо — 20 минут в день. Мишка наберёт новый мёд через", "Demo — kuniga 20 daqiqa. Ayiqcha yangi asalni shuncha vaqtdan keyin yig‘adi:"),
                fontSize = 14.sp, color = muted)
            Text(DemoHoney.countdown(now), fontSize = 32.sp, fontWeight = FontWeight.Black, color = Color(0xFFC98A12))
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(ink).clickable {
                    if (BearLink.paired) model.honeyAskParents = true else model.parentsOpen = true
                },
                contentAlignment = Alignment.Center,
            ) { Text(t("Оформить подписку", "Obuna bo‘lish"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            if (model.honeyAskParents) Text(t("Включите подписку в приложении «AiQcha для родителей»: раздел «Пакеты».",
                "Obunani «AiQcha ota-onalar uchun» ilovasida yoqing: «Paketlar» bo‘limi."), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ink)
            else Text(t("С подпиской — занятия без ограничений, Мишка помнит ребёнка.", "Obuna bilan — cheklovsiz darslar, Ayiqcha bolani eslaydi."),
                fontSize = 12.sp, color = muted)
        }
    }
}

/** Мишка с пустым горшочком: грустно покачивается, вокруг пчёлы; на дне медленно прибывает новый мёд. */
@Composable
private fun HoneyBear(modifier: Modifier) {
    val t = frameClock()
    BoxWithConstraints(modifier) {
        val w = maxWidth; val h = maxHeight
        val sway = (sin(t * 1.2) * 2.5).toFloat()
        AssetImage("brand_bear_full.png", Modifier.offset(w * 0.42f - h * 0.25f, h * 0.9f - h * 0.66f).size(h * 0.5f, h * 0.66f)
            .graphicsLayer { transformOrigin = TransformOrigin(0.5f, 1f); rotationZ = sway })
        val refilling = 1f - ((DemoHoney.refillAt - System.currentTimeMillis()).toFloat() / DemoHoney.REFILL_MS).coerceIn(0f, 1f)
        HoneyPot(0.06f + 0.2f * refilling, t, Modifier.offset(w * 0.78f - h * 0.13f, h * 0.9f - h * 0.28f).size(h * 0.26f, h * 0.28f))
        Canvas(Modifier.fillMaxSize()) { bees(t) }
    }
}

/** Глиняный горшочек с тканевой крышкой; level — сколько мёда внутри (0…1). */
@Composable
fun HoneyPot(level: Float, t: Double, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawOval(Color.Black.copy(alpha = 0.2f), Offset(w * 0.12f, h * 0.92f), Size(w * 0.76f, h * 0.08f))
        val body = Path().apply {
            moveTo(w * 0.28f, h * 0.26f)
            cubicTo(-w * 0.02f, h * 0.38f, w * 0.02f, h * 0.96f, w * 0.5f, h * 0.96f)
            cubicTo(w * 0.98f, h * 0.96f, w * 1.02f, h * 0.38f, w * 0.72f, h * 0.26f)
            close()
        }
        drawPath(body, Brush.linearGradient(listOf(Color(0xFFE59A4B), Color(0xFFB9652A)), Offset(0f, h * 0.3f), Offset(w, h)))
        val top = h * (0.96f - 0.68f * level.coerceIn(0f, 1f))
        val honey = Path().apply {
            moveTo(0f, top)
            for (i in 0..12) lineTo(w * i / 12f, top + (sin(t * 2 + i) * h * 0.008).toFloat())
            lineTo(w, h); lineTo(0f, h); close()
        }
        clipPath(body) { drawPath(honey, Brush.verticalGradient(listOf(Color(0xFFFFC83D), Color(0xFFE8930F)), top, h)) }
        drawOval(Color.White.copy(alpha = 0.28f), Offset(w * 0.2f, h * 0.42f), Size(w * 0.1f, h * 0.28f))
        drawRoundRect(Color(0xFFC97336), Offset(w * 0.22f, h * 0.18f), Size(w * 0.56f, h * 0.1f), androidx.compose.ui.geometry.CornerRadius(h * 0.04f))
        val cloth = Path().apply {
            moveTo(w * 0.14f, h * 0.24f)
            quadraticTo(w * 0.5f, -h * 0.06f, w * 0.86f, h * 0.24f)
            lineTo(w * 0.8f, h * 0.3f); lineTo(w * 0.2f, h * 0.3f); close()
        }
        drawPath(cloth, Color(0xFFE8484B))
        for (k in 0 until 5) drawCircle(Color.White.copy(alpha = 0.85f), w * 0.025f, Offset(w * (0.265f + 0.12f * k), h * 0.11f + (if (k % 2 == 0) 0f else h * 0.04f) + w * 0.025f))
        drawLine(Color(0xFF7A4A1F), Offset(w * 0.2f, h * 0.27f), Offset(w * 0.8f, h * 0.27f), maxOf(1.5f, h * 0.018f))
        val drip = (0.5 + 0.5 * sin(t * 0.9)).toFloat()
        drawPath(Path().apply { moveTo(w * 0.7f, h * 0.28f); quadraticTo(w * 0.725f, h * (0.33f + 0.06f * drip), w * 0.75f, h * 0.28f); close() }, Color(0xFFF5B01E))
    }
}

private fun DrawScope.bees(t: Double) {
    val w = size.width; val h = size.height
    for (n in 0 until 3) {
        val k = n.toDouble()
        val x = (w * (0.62 + 0.16 * sin(t * (0.7 + 0.2 * k) + k * 2.1))).toFloat()
        val y = (h * (0.42 + 0.12 * sin(t * (1.3 + 0.3 * k) + k))).toFloat()
        val s = h * 0.03f
        val flap = abs(sin(t * 18 + k)).toFloat()
        drawOval(Color.White.copy(alpha = 0.75f), Offset(x - s * 0.5f, y - s * (1.1f + 0.4f * flap)), Size(s * 0.9f, s * (0.9f + 0.3f * flap)))
        drawOval(Color(0xFFFFC83D), Offset(x - s, y - s * 0.6f), Size(s * 2, s * 1.2f))
        for (stripe in listOf(-0.25f, 0.25f)) drawRect(Color(0xFF3A2A1A), Offset(x + s * stripe - s * 0.1f, y - s * 0.55f), Size(s * 0.2f, s * 1.1f))
        drawCircle(Color(0xFF3A2A1A), s * 0.11f, Offset(x + s * 0.81f, y - s * 0.09f))
    }
}

/** Маленький горшочек в углу полянки: сколько демо на сегодня осталось (без цифр). */
@Composable
fun HoneyGauge(modifier: Modifier = Modifier) {
    var level by remember { mutableLongStateOf((DemoHoney.level * 1000).toLong()) }
    LaunchedEffect(Unit) { while (true) { delay(2000); level = (DemoHoney.level * 1000).toLong() } }
    Box(modifier.size(66.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.75f)).padding(6.dp)) {
        HoneyPot(level / 1000f, frameClock(), Modifier.fillMaxSize())
    }
}


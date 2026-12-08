package com.aiqcha.kid.plan

import android.util.Log
import androidx.compose.ui.graphics.Color
import com.aiqcha.kid.Lang
import com.aiqcha.kid.Prefs
import com.aiqcha.kid.net.BearControl
import com.aiqcha.kid.net.BearLink
import com.aiqcha.kid.net.Http
import com.aiqcha.kid.net.Server
import com.aiqcha.kid.why.StoryPage
import com.aiqcha.kid.why.StoryText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime

// Занятие по плану — порт PlanSession.swift (данные), PlanRounds.swift, FairyTales.swift и ContentStore.swift (облегчённо:
// мультик темы смотрится прямо с сервера, без скачивания).

/** Данные задания. Читаем терпеливо: незнакомое поле — пусто. */
data class PlanPayload(
    val move: String? = null, val times: Int? = null, val ask: String? = null, val count: Int? = null, val obj: String? = null,
    val options: List<Int>? = null, val right: Int? = null, val storySlug: String? = null, val topicNumber: Int? = null,
    val scene: Int? = null, val cartoon: Boolean? = null, val why: String? = null, val topic: String? = null,
    val topicUz: String? = null, val turns: Int? = null, val game: String? = null,
) {
    companion object {
        fun from(o: JSONObject?): PlanPayload? {
            o ?: return null
            fun int(k: String): Int? = when (val v = o.opt(k)) { is Number -> v.toInt(); is String -> v.toIntOrNull(); else -> null }
            fun str(k: String): String? = (o.opt(k) as? String)?.takeIf { it.isNotBlank() }
            val opts = o.optJSONArray("options")?.let { a -> (0 until a.length()).mapNotNull { (a.opt(it) as? Number)?.toInt() } }
            val cartoon = when (val v = o.opt("cartoon")) { is Boolean -> v; is Number -> v.toInt() != 0; else -> null }
            return PlanPayload(str("move"), int("times"), str("ask"), int("count"), str("object"), opts, int("right"), str("storySlug"),
                int("topicNumber"), int("scene"), cartoon, str("why"), str("topic"), str("topicUz"), int("turns"), str("game"))
        }
    }
}

data class PlanTask(val kind: String, val titleRu: String, val titleUz: String, val payload: PlanPayload? = null,
                    val unit: Int? = null, val seconds: Double? = null) {
    fun title(l: Lang) = if (l == Lang.UZ) titleUz else titleRu

    /** Что Мишка говорит вслух: без «Мишка спрашивает:» — он спрашивает сам. */
    fun spoken(l: Lang): String {
        val text = title(l)
        for (opening in listOf("Мишка спрашивает:", "Ayiqcha so‘raydi:", "Ayiqcha so'raydi:")) {
            if (text.startsWith(opening)) return text.removePrefix(opening).trim().replaceFirstChar { it.uppercase() }
        }
        return text
    }
}

data class PlanBlock(val id: String, val position: Int, val kind: String, val status: String, val unit: Int?,
                     val titleRu: String, val titleUz: String, val payload: PlanPayload?, val replacement: PlanTask?, val seconds: Double?) {
    val task get() = PlanTask(kind, titleRu, titleUz, payload, unit)
}

data class PlanSessionData(val id: String, val status: String?, val startTime: String?, val unit: Int?, val blocks: List<PlanBlock>,
                           val plannedMinutes: Int?, val totalBlocks: Int, val scripted: Boolean) {
    companion object {
        /** Занятие-пример без сервера (запуск с --ez plandemo true): для проверки и снимков в облачной сборке. */
        fun sample(): PlanSessionData {
            fun b(n: Int, kind: String, ru: String, uz: String, p: PlanPayload) = PlanBlock("sample$n", n, kind, "PLANNED", 3, ru, uz, p, null, null)
            val blocks = listOf(
                b(1, "SAY", "Сегодня учим цифру три!", "Bugun uch raqamini o‘rganamiz!", PlanPayload()),
                b(2, "WARMUP", "Прыгаем, как зайчик! 3 раза!", "Quyoncha kabi sakraymiz! 3 marta!", PlanPayload(move = "jump", times = 3)),
                b(3, "LESSON", "Найди картинку, где 3 яблока", "3 ta olma bor rasmni top", PlanPayload(ask = "find", count = 3, right = 3, options = listOf(2, 3, 5), obj = "apple")),
                b(4, "STORY", "Слушай сказку про цифру 3!", "3 raqami haqida ertak tingla!", PlanPayload(topicNumber = 3)),
                b(5, "CHECK", "Мишка спрашивает: какая это цифра?", "Ayiqcha so‘raydi: bu qaysi raqam?", PlanPayload(ask = "digit", count = 3, right = 3, options = listOf(1, 3, 4))),
                b(6, "CALM", "", "", PlanPayload()),
            )
            return PlanSessionData("sample", "PLANNED", null, 3, blocks, 6, blocks.size, true)
        }

        /** Ответ next-session → несделанные блоки по порядку. */
        fun parse(body: String): PlanSessionData? = try {
            val o = JSONObject(body)
            val arr = o.optJSONArray("blocks") ?: JSONArray()
            val all = (0 until arr.length()).mapNotNull { i ->
                val b = arr.optJSONObject(i) ?: return@mapNotNull null
                val rep = b.optJSONObject("replacement")?.let { r ->
                    PlanTask(r.optString("kind"), r.optString("titleRu"), r.optString("titleUz"), PlanPayload.from(r.optJSONObject("payload")))
                }
                PlanBlock(b.optString("id"), b.optInt("position"), b.optString("kind"), b.optString("status", "PLANNED").ifEmpty { "PLANNED" },
                    b.optJSONObject("unit")?.let { u -> if (u.has("position")) u.optInt("position") else null },
                    b.optString("titleRu"), b.optString("titleUz"), PlanPayload.from(b.optJSONObject("payload")), rep,
                    (b.opt("seconds") as? Number)?.toDouble())
            }
            val todo = all.filter { it.status == "PLANNED" }.sortedBy { it.position }
            Log.i("PLAN", "next-session: ${todo.size} blocks to do of ${all.size}")
            PlanSessionData(o.getString("id"), o.optString("status").ifEmpty { null }, o.optString("startTime").ifEmpty { null },
                o.optJSONObject("unit")?.let { u -> if (u.has("position")) u.optInt("position") else null }, todo,
                if (o.has("plannedMinutes")) o.optInt("plannedMinutes") else null, all.size, o.optBoolean("scripted", false))
        } catch (e: Exception) { Log.w("PLAN", "next-session: cannot decode ${e.message}"); null }
    }
}

sealed interface PlanNow {
    data class Session(val session: PlanSessionData) : PlanNow
    data object Later : PlanNow
    data object Nothing : PlanNow
    data object Unreachable : PlanNow
}

object PlanClient {
    private val key = mapOf("X-Aiqcha-Key" to "dev-app-key")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var last: Job? = null

    suspend fun call(method: String, path: String, body: JSONObject? = null, timeout: Int = 6_000): Pair<Int, String>? {
        val url = "${Server.HOME}/api/v1$path"
        return if (method == "GET") Http.get(url, key, timeout) else Http.post(url, body ?: JSONObject(), key, timeout)
    }

    val planAccess get() = BearLink.paired && BearLink.access == "PLAN"

    /** Что Мишке провести сейчас. anyTime — родитель нажал «Начать уроки». */
    suspend fun now(anyTime: Boolean = false): PlanNow {
        if (!planAccess) return PlanNow.Nothing
        val bear = Prefs.bearId ?: return PlanNow.Nothing
        val (status, body) = call("GET", "/bears/$bear/plan/next-session", timeout = 4_000) ?: return PlanNow.Unreachable
        if (status == 204) return PlanNow.Nothing
        val session = if (status == 200) PlanSessionData.parse(body) else null
        if (session == null) return if (status >= 500) PlanNow.Unreachable else PlanNow.Nothing
        if (session.blocks.isEmpty()) { call("POST", "/plan/sessions/${session.id}/finish"); return PlanNow.Nothing }
        if (!anyTime && (session.status ?: "PLANNED") == "PLANNED") {
            val start = session.startTime?.let { BearControl.minutes(it) }
            val now = LocalTime.now()
            if (start != null && now.hour * 60 + now.minute < start) return PlanNow.Later
        }
        return PlanNow.Session(session)
    }

    /** Ход занятия — серверу, по очереди; если сервер молчит, сообщение тихо повторяется. */
    fun report(path: String, body: JSONObject? = null) {
        if (path.contains("/sample")) { Log.i("PLAN", "report (offline) $path ${body ?: ""}"); return }
        val prev = last
        last = scope.launch {
            prev?.join()
            var wait = 3_000L
            repeat(8) {
                val r = call("POST", path, body)
                Log.i("PLAN", "report $path ${body ?: ""} -> ${r?.first ?: -1}")
                if (r != null) return@launch
                delay(wait); wait = minOf(wait * 2, 60_000)
            }
        }
    }
}

/** Пакет: мультики тем (смотрятся прямо с сервера). */
object PlanContent {
    private data class Item(val kind: String, val unit: Int?, val lang: String?, val url: String)
    private var items: List<Item> = emptyList()
    private var loadedAt = 0L

    suspend fun refresh() {
        if (System.currentTimeMillis() - loadedAt < 10 * 60_000 && items.isNotEmpty()) return
        val bear = Prefs.bearId ?: return
        val (s, body) = PlanClient.call("GET", "/bears/$bear/plan") ?: return
        if (s != 200) return
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return
        val found = mutableListOf<Item>()
        for (slug in listOf(o.optString("packSlug"), o.optString("nextPackSlug")).filter { it.isNotBlank() }.distinct()) {
            val (cs, cb) = PlanClient.call("GET", "/plan/packs/${java.net.URLEncoder.encode(slug, "UTF-8")}/content") ?: continue
            if (cs != 200) continue
            val arr = runCatching { JSONObject(cb).optJSONArray("items") }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                found += Item(it.optString("kind").uppercase(), if (it.has("unit") && !it.isNull("unit")) it.optInt("unit") else null,
                    it.optString("lang").lowercase().ifEmpty { null }, it.optString("url"))
            }
        }
        items = found
        loadedAt = System.currentTimeMillis()
    }

    fun cartoon(unit: Int, lang: Lang): String? {
        val fits = items.filter { it.kind == "CARTOON" && it.unit == unit }
        val item = fits.firstOrNull { it.lang == lang.code } ?: fits.firstOrNull { it.lang == null } ?: return null
        return if (item.url.startsWith("/")) Server.HOME + item.url else item.url
    }
}

/** Что нарисовано на карточке: цифра, группа предметов или цифра рядом с предметом. */
sealed interface PlanFace {
    data class Digit(val n: Int) : PlanFace
    data class Group(val count: Int, val thing: String) : PlanFace
    data class DigitAnd(val n: Int, val thing: String) : PlanFace
    val items get() = (this as? Group)?.count ?: 0
}

object PlanArt {
    fun clip(key: String): Pair<String, Long> = when (key) {
        "jump" -> "Hop_with_Arms_Raised" to 2200L
        "clap" -> "g_clap" to 1100L
        "stretch" -> "Cheer_with_Both_Hands_Up" to 1800L
        "stomp" -> "g_stomp" to 1100L
        "spin" -> "Spin_Around" to 1700L
        "squat" -> "g_airsquat" to 1600L
        "up" -> "Cheer_with_Both_Hands_Up" to 1800L
        "wave" -> "Wave_One_Hand" to 1600L
        "muscle" -> "g_muscle" to 1400L
        else -> "Jazz_Hands" to 1400L
    }

    private val digitColors = listOf(0xFFD8452F, 0xFF14857A, 0xFF3557B0, 0xFFE08A1E, 0xFF8A4FD0, 0xFF2F8F4E, 0xFFC7437F, 0xFF1F7FB8, 0xFFB5651D, 0xFF5A4FCF)
    fun color(d: Int) = Color(digitColors[Math.abs(d) % digitColors.size])

    fun columns(count: Int) = when {
        count <= 3 -> maxOf(count, 1)
        count == 4 -> 2
        count == 5 || count == 6 || count == 9 -> 3
        count == 7 || count == 8 -> 4
        else -> 5
    }

    fun rows(count: Int): Int { val a = columns(count); return maxOf((maxOf(count, 1) + a - 1) / a, 1) }

    fun word(n: Int, l: Lang): String {
        val ru = listOf("Раз!", "Два!", "Три!", "Четыре!", "Пять!", "Шесть!", "Семь!", "Восемь!", "Девять!", "Десять!")
        val uz = listOf("Bir!", "Ikki!", "Uch!", "To‘rt!", "Besh!", "Olti!", "Yetti!", "Sakkiz!", "To‘qqiz!", "O‘n!")
        val all = if (l == Lang.UZ) uz else ru
        return all[n.coerceIn(1, all.size) - 1]
    }
}

object PlanObjects {
    val known = setOf("apple", "ball", "balloon", "butterfly", "car", "cube", "duck", "fish", "flower", "star")
    fun key(o: String?): String { val l = (o ?: "").lowercase(); return if (l in known) l else "star" }
}

/** Вопрос с картинками: вверху — что ищем, ниже — варианты. */
data class PlanQuestion(val prompt: PlanFace, val options: List<Int>, val faces: List<PlanFace>, val right: Int) {
    val across get() = faces.maxOfOrNull { PlanArt.columns(it.items) } ?: 1
    val down get() = faces.maxOfOrNull { PlanArt.rows(it.items) } ?: 1

    companion object {
        fun from(task: PlanTask): PlanQuestion? {
            val p = task.payload ?: return null
            val given = p.options ?: return null
            if (given.size < 2) return null
            val right = p.right ?: p.count ?: return null
            if (right !in given) return null
            val thing = PlanObjects.key(p.obj)
            val options = given.take(4)
            if (right !in options) return null
            return when (p.ask) {
                "find" -> PlanQuestion(PlanFace.DigitAnd(right, thing), options, options.map { PlanFace.Group(it, thing) }, right)
                "count" -> PlanQuestion(PlanFace.Group(p.count ?: right, thing), options, options.map { PlanFace.Digit(it) }, right)
                "digit" -> if (task.kind == "CHECK") PlanQuestion(PlanFace.Digit(right), options, options.map { PlanFace.Group(it, "star") }, right)
                           else PlanQuestion(PlanFace.Group(right, "star"), options, options.map { PlanFace.Digit(it) }, right)
                else -> null
            }
        }
    }
}

/** Сказка про цифру: страница из шаблона сказок, на ней по одному появляются цветы, рыбки, звёзды или птицы. */
object PlanStory {
    fun scene(n: Int) = (n.coerceIn(1, 10) - 1) % 4
    fun obj(scene: Int): String? = when (Math.abs(scene) % 4) { 0 -> "flower"; 1 -> "fish"; 2 -> "star"; else -> null }

    fun page(number: Int, shown: List<Double>, forced: Int? = null): StoryPage? {
        val total = number.coerceIn(1, 10)
        val scene = forced?.let { Math.abs(it) % 4 } ?: scene(total)
        val kind = listOf("flower", "fish", "star", "bird")[scene]
        val colors = listOf(listOf("pink", "red", "purple", "orange"), listOf("orange", "yellow", "pink"), listOf("gold"), listOf("blue", "red", "purple"))
        var sky = "day"; var ground = "grass"
        val items = JSONArray()
        fun item(vararg kv: Pair<String, Any>) = items.put(JSONObject().apply { kv.forEach { put(it.first, it.second) } })
        when (scene) {
            0 -> item("kind" to "sun", "x" to 0.87, "y" to 0.17, "size" to 0.2)
            1 -> { sky = "underwater"; ground = "sand"; item("kind" to "seaweed", "x" to 0.06, "y" to 0.9, "size" to 0.26); item("kind" to "seaweed", "x" to 0.95, "y" to 0.92, "size" to 0.22) }
            2 -> { sky = "night"; item("kind" to "stars", "x" to 0.5, "y" to 0.36, "w" to 1.0, "h" to 0.7, "count" to 18); item("kind" to "moon", "x" to 0.88, "y" to 0.17, "size" to 0.18) }
            else -> { item("kind" to "sun", "x" to 0.88, "y" to 0.16, "size" to 0.18); item("kind" to "cloud", "x" to 0.55, "y" to 0.13, "size" to 0.16) }
        }
        val perRow = if (total <= 5) total else (total + 1) / 2
        val rows = if (total <= 5) 1 else 2
        for (n in 0 until minOf(shown.size, total)) {
            val row = n / perRow
            val column = n - row * perRow
            val inRow = if (row == 0) perRow else total - perRow
            var x = 0.12 + 0.76 * (column + 0.5) / maxOf(inRow, 1)
            val y: Double; val size: Double
            when (scene) {
                0 -> { size = if (rows == 1) 0.36 else 0.25; y = if (rows == 1) 0.9 else if (row == 0) 0.82 else 0.98; if (rows == 2 && row == 1) x += 0.38 / perRow }
                1 -> { size = minOf(0.18, 0.5 / perRow); y = if (rows == 1) 0.42 else if (row == 0) 0.28 else 0.56 }
                2 -> { size = minOf(0.2, 0.7 / perRow); y = if (rows == 1) 0.42 else if (row == 0) 0.3 else 0.58 }
                else -> { size = minOf(0.16, 0.55 / perRow); y = if (rows == 1) 0.4 else if (row == 0) 0.3 else 0.54 }
            }
            val pal = colors[scene]
            item("kind" to kind, "x" to x, "y" to y, "size" to size, "at" to shown[n], "grow" to 0.5, "growFrom" to 0.0,
                "phase" to n * 1.7, "color" to pal[n % pal.size])
        }
        return StoryPage.from(JSONObject().put("ru", "-").put("uz", "-").put("sky", sky).put("ground", ground).put("items", items))
    }
}

// MARK: - Время занятия

class PlanBudget(session: PlanSessionData) {
    val total: Double
    private val kinds = session.blocks.map { it.kind }

    init {
        val all = maxOf(session.totalBlocks, session.blocks.size, 1)
        val minutes = (session.plannedMinutes ?: all * 5).toDouble()
        total = maxOf(minutes, 1.0) * 60 * session.blocks.size / all
    }

    fun share(n: Int, spent: Double): Double {
        val left = maxOf(total - spent, 0.0)
        val rest = kinds.drop(n)
        val warmups = rest.count { it == "WARMUP" }
        val others = rest.size - warmups
        val warm = minOf(WARMUP, total / maxOf(kinds.size, 1))
        if (kinds[n] == "WARMUP") return if (others == 0) left / maxOf(warmups, 1) else minOf(warm, left / rest.size)
        return maxOf(left - warmups * warm, 0.0) / maxOf(others, 1)
    }

    companion object {
        const val WARMUP = 60.0
        const val BREAK_EVERY = 480.0
    }
}

/** Часы занятия: стоят, пока Мишка ждёт загрузку голоса или мультика. */
class PlanClock {
    var elapsed = 0.0
        private set
    private var holds = 0
    private var last = System.nanoTime()

    fun tick() {
        val now = System.nanoTime()
        val step = ((now - last) / 1e9).coerceIn(0.0, 1.0)
        last = now
        if (holds == 0) elapsed += step
    }

    fun holdOn() { tick(); holds += 1 }
    fun holdOff() { tick(); holds = maxOf(holds - 1, 0) }
}

object PlanWords {
    private val nouns = mapOf(
        "apple" to (listOf("яблоко", "яблока", "яблок") to "olma"), "ball" to (listOf("мячик", "мячика", "мячиков") to "koptok"),
        "balloon" to (listOf("шарик", "шарика", "шариков") to "shar"), "butterfly" to (listOf("бабочка", "бабочки", "бабочек") to "kapalak"),
        "car" to (listOf("машинка", "машинки", "машинок") to "mashina"), "cube" to (listOf("кубик", "кубика", "кубиков") to "kubik"),
        "duck" to (listOf("уточка", "уточки", "уточек") to "o‘rdakcha"), "fish" to (listOf("рыбка", "рыбки", "рыбок") to "baliq"),
        "flower" to (listOf("цветочек", "цветочка", "цветочков") to "gul"), "star" to (listOf("звёздочка", "звёздочки", "звёздочек") to "yulduzcha"),
    )

    fun ru(o: String, n: Int) = (nouns[o]?.first ?: listOf("картинка", "картинки", "картинок"))[form(n)]
    fun uz(o: String) = nouns[o]?.second ?: "rasm"
    fun form(n: Int): Int { val t = n % 100; if (t in 11..14) return 2; return when (n % 10) { 1 -> 0; in 2..4 -> 1; else -> 2 } }
    fun times(n: Int) = "$n " + listOf("раз", "раза", "раз")[form(n)]

    fun question(ask: String, kind: String, count: Int, o: String, story: Boolean = false): Pair<String, String> = when (ask) {
        "find" -> "Найди картинку, где $count ${ru(o, count)}" to "$count ta ${uz(o)} bor rasmni top"
        "count" -> if (story) "Сколько ${ru(o, 5)} было в сказке?" to "Ertakda nechta ${uz(o)} bor edi?" else "Сколько ${ru(o, 5)} на картинке?" to "Rasmda nechta ${uz(o)} bor?"
        else -> if (kind == "CHECK") "Какая это цифра? Найди столько же звёздочек!" to "Bu qaysi raqam? Shuncha yulduzchani top!" else "Покажи цифру $count" to "$count raqamini ko‘rsat"
    }

    fun move(key: String, n: Int): Pair<String, String> {
        val (ru, uz) = when (key) {
            "jump" -> "Прыгаем, как зайчик!" to "Quyoncha kabi sakraymiz!"
            "clap" -> "Хлопаем в ладоши!" to "Chapak chalamiz!"
            "stomp" -> "Топаем, как мишка!" to "Ayiqcha kabi do‘p-do‘p qadam bosamiz!"
            "spin" -> "Кружимся, как листик!" to "Yaproq kabi aylanamiz!"
            "squat" -> "Приседаем, как лягушка!" to "Qurbaqa kabi o‘tirib turamiz!"
            "stretch" -> "Тянемся к солнышку!" to "Quyoshga cho‘zilamiz!"
            "up" -> "Ручки вверх, медленно!" to "Qo‘llar tepaga, sekin!"
            "wave" -> "Машем лапкой!" to "Qo‘l silkitamiz!"
            "muscle" -> "Покажи, какой ты сильный!" to "Qanchalik kuchli ekaningni ko‘rsat!"
            else -> "Повторяй за мной!" to "Mendan keyin takrorla!"
        }
        return "$ru ${times(n)}!" to "$uz $n marta!"
    }

    fun opening(kind: String): Pair<String, String> = when (kind) {
        "WARMUP" -> "Начинаем! Сначала разминка!" to "Boshladik! Avval badantarbiya!"
        "LESSON" -> "А теперь урок! Смотри внимательно!" to "Endi dars! Diqqat bilan qara!"
        "GAME" -> "А теперь играем! Повторяй за мной!" to "Endi o‘ynaymiz! Mendan keyin takrorla!"
        "STORY" -> "А теперь сказка! Садись поудобнее!" to "Endi ertak! Qulay o‘tir!"
        "CHECK" -> "А теперь Мишка спросит, что ты запомнил!" to "Endi Ayiqcha nima eslab qolganingni so‘raydi!"
        else -> "А теперь дальше!" to "Endi davom etamiz!"
    }

    val breakUp = "Встаём! Потянулись!" to "Turamiz! Cho‘zilamiz!"
    val calm = "А теперь тихо-тихо. Дышим, как Мишка." to "Endi jim-jim. Ayiqcha kabi nafas olamiz."
    val breatheIn = "Вдох…" to "Nafas olamiz…"
    val breatheOut = "Выдох…" to "Chiqaramiz…"
    val afterBreak = "Молодец! Продолжаем!" to "Barakalla! Davom etamiz!"
    val talkBye = "Здорово поговорили! Идём дальше!" to "Zo‘r suhbatlashdik! Davom etamiz!"

    fun praises(l: Lang) = if (l == Lang.UZ) listOf("Barakalla! Hammasi chiqdi!", "Ura! Juda zo‘r!", "Ofarin! Shunday davom et!", "Juda yaxshi! Sen zo‘rsan!")
        else listOf("Молодец! Всё получилось!", "Ура! Очень здорово!", "Умница! Так держать!", "Отлично! Ты просто супер!")
}

/** Новые раунды блока из заданий темы; одно и то же задание два раза подряд не идёт. */
class PlanVariety(session: PlanSessionData) {
    val number: Int
    private val objects: List<String>
    private val moves: List<String>
    private var made = 0
    private var lastMoveCalm = false
    var storyObject: String? = null
    var storyShown = false
    private var storyStep = 0

    init {
        val tasks = session.blocks.flatMap { listOfNotNull(it.task, it.replacement) }
        val payloads = tasks.mapNotNull { it.payload }
        val numbers = session.blocks.mapNotNull { it.payload?.right ?: it.payload?.topicNumber }
        number = (numbers.firstOrNull() ?: session.unit ?: payloads.firstNotNullOfOrNull { it.times } ?: 1).coerceIn(1, 10)
        objects = (payloads.mapNotNull { it.obj }.map { PlanObjects.key(it) } + PlanObjects.known.sorted()).filter { it != "digit" && it in PlanObjects.known }.distinct()
        moves = (payloads.mapNotNull { it.move } + ACTIVE + CALM).distinct()
    }

    fun next(kind: String, after: PlanTask?): PlanTask {
        made += 1
        repeat(12) { val t = make(kind, after); if (t.payload != after?.payload) return t }
        return make(kind, after)
    }

    private fun make(kind: String, previous: PlanTask?): PlanTask = when (kind) {
        "WARMUP" -> move(kind, made % 3 == 0, previous)
        "GAME" -> if (previous?.payload?.move != null && made > 1) question("LESSON", listOf("find", "count"), previous)
                  else { val was = lastMoveCalm; lastMoveCalm = !was; move(kind, !was, previous) }
        "LESSON", "CHECK" -> question(kind, listOf("find", "count", "digit"), previous)
        "STORY" -> story(previous)
        else -> move("GAME", false, previous)
    }

    private fun move(kind: String, calm: Boolean, previous: PlanTask?): PlanTask {
        val pool = moves.filter { calm == it in CALM }
        val key = (pool.ifEmpty { moves }).filter { it != previous?.payload?.move }.randomOrNull() ?: "jump"
        var counts = setOf(minOf(number, 4), 3, 2).sorted()
        if (calm) counts = counts.filter { it <= 3 }
        val times = counts.filter { it != previous?.payload?.times }.randomOrNull() ?: maxOf(number, 3)
        val (ru, uz) = PlanWords.move(key, times)
        return PlanTask(kind, ru, uz, PlanPayload(move = key, times = times))
    }

    private fun question(kind: String, asks: List<String>, previous: PlanTask?, fixed: String? = null, forced: String? = null, story: Boolean = false): PlanTask {
        val ask = forced ?: asks.filter { it != previous?.payload?.ask }.randomOrNull() ?: "find"
        var right = number
        if (number > 1 && !story && (0..2).random() == 0) right = (1 until number).random()
        val top = (number + 2).coerceIn(4, 10)
        var options = ((1..top).filter { it != right }.shuffled().take(2) + right).shuffled()
        if (previous?.payload?.options == options) options = options.reversed()
        val o = fixed ?: objects.filter { it != previous?.payload?.obj && it != "star" }.randomOrNull() ?: "apple"
        val (ru, uz) = PlanWords.question(ask, kind, right, o, story)
        return PlanTask(kind, ru, uz, PlanPayload(ask = ask, count = right, right = right, options = options, obj = if (ask == "digit") "digit" else o))
    }

    private fun story(previous: PlanTask?): PlanTask {
        storyStep += 1
        val o = storyObject
        return when (storyStep % 4) {
            1 -> if (o != null) question("LESSON", listOf("count"), previous, o, "count", true) else question("LESSON", listOf("find", "count"), previous)
            2 -> if (o != null) question("LESSON", listOf("find"), previous, o, "find", true) else question("LESSON", listOf("find", "count", "digit"), previous)
            3 -> move("GAME", storyStep % 8 == 3, previous)
            else -> {
                val scene = (storyStep / 4 + number) % 3
                storyObject = PlanStory.obj(scene)
                PlanTask("STORY", "Слушай сказку про цифру $number!", "$number raqami haqida ertak tingla!", PlanPayload(topicNumber = number, scene = scene))
            }
        }
    }

    companion object {
        val ACTIVE = listOf("jump", "clap", "stomp", "spin", "squat")
        val CALM = listOf("stretch", "up", "wave", "muscle")
    }
}

// MARK: - Настоящие сказки

data class FairyTale(val id: String, val pages: List<Pair<String, StoryText>>, val ask: StoryText, val options: List<String>, val right: Int,
                     val yes: StoryText, val no: StoryText) {
    fun lines(l: Lang) = (pages.map { it.second } + listOf(ask, yes, no)).map { if (l == Lang.UZ) it.uz else it.ru }
}

object FairyTales {
    private fun t(ru: String, uz: String) = StoryText(ru, uz)

    val all = listOf(
        FairyTale("repka", listOf(
            "tale_repka_1.jpg" to t("Посадил дед репку. «Расти, репка, большая-пребольшая!»", "Bobo sholg‘om ekdi. «O‘s, sholg‘om, katta-katta bo‘l!»"),
            "tale_repka_2.jpg" to t("И выросла репка большая-пребольшая!", "Sholg‘om katta-katta bo‘lib o‘sdi!"),
            "tale_repka_3.jpg" to t("Стал дед репку тянуть: тянет-потянет — вытянуть не может.", "Bobo sholg‘omni torta boshladi: tortadi, tortadi — sug‘urib ololmaydi."),
            "tale_repka_4.jpg" to t("Позвал дед бабку. Бабка за дедку, дедка за репку — тянут-потянут, вытянуть не могут.",
                "Bobo buvini chaqirdi. Buvi boboni, bobo sholg‘omni ushladi — tortadilar, tortadilar, sug‘urib ololmaydilar."),
            "tale_repka_5.jpg" to t("Позвала бабка внучку, а внучка — Жучку. Тянут-потянут — никак!", "Buvi nevarasini chaqirdi, nevarasi esa kuchukchani. Tortadilar, tortadilar — bo‘lmayapti!"),
            "tale_repka_6.jpg" to t("Позвала Жучка кошку, а кошка — мышку. Мышка за кошку, кошка за Жучку, Жучка за внучку, внучка за бабку, бабка за дедку, дедка за репку…",
                "Kuchukcha mushukni chaqirdi, mushuk esa sichqonchani. Hammasi bir-birini mahkam ushlab tortdi…"),
            "tale_repka_7.jpg" to t("Тянут-потянут — и вытянули репку! Вместе всё получается!", "Tortadilar, tortadilar — sholg‘omni sug‘urib olishdi! Birgalikda hamma narsa uddalanadi!"),
        ), t("Кто пришёл помогать самым последним?", "Yordamga eng oxirida kim keldi?"), listOf("tale_q_mouse.jpg", "tale_q_fox.jpg"), 0,
            t("Правильно! Маленькая мышка!", "To‘g‘ri! Kichkina sichqoncha!"), t("Это была маленькая мышка!", "Bu kichkina sichqoncha edi!")),
        FairyTale("kolobok", listOf(
            "tale_kolobok_1.jpg" to t("Испекла бабушка колобок и положила на окошко остывать.", "Buvi kolobok pishirdi va sovushi uchun derazaga qo‘ydi."),
            "tale_kolobok_2.jpg" to t("А колобок прыг с окошка — и покатился по дорожке прямо в лес!", "Kolobok esa derazadan sakradi-yu, yo‘lakdan o‘rmonga qarab dumalab ketdi!"),
            "tale_kolobok_3.jpg" to t("Катится колобок, а навстречу зайчик. Спел ему колобок песенку и покатился дальше.",
                "Kolobok dumalab ketyapti, ro‘parasidan quyoncha chiqdi. Kolobok unga qo‘shiq aytib berdi-da, yo‘lida davom etdi."),
            "tale_kolobok_4.jpg" to t("Катится колобок, а навстречу волчок. Спел ему колобок песенку — и дальше!",
                "Kolobok dumalab ketyapti, ro‘parasidan bo‘richa chiqdi. Kolobok unga ham qo‘shiq aytdi — va yana yo‘lga!"),
            "tale_kolobok_5.jpg" to t("Встретил колобок медведя. «Я от бабушки ушёл, я от дедушки ушёл!» — пел колобок.",
                "Kolobok ayiqni uchratdi. «Buvimdan qochdim, bobomdan qochdim!» — deb kuyladi kolobok."),
            "tale_kolobok_6.jpg" to t("А вот и лисичка: «Ах, какая песенка! Подойди поближе!» Но колобок был умный…",
                "Mana tulkicha: «Voy, qanday ajoyib qo‘shiq! Yaqinroq kel!» Lekin kolobok aqlli edi…"),
            "tale_kolobok_7.jpg" to t("…и покатился скорей домой, к бабушке и дедушке. Дома лучше всего!",
                "…va tezda uyga, buvisi va bobosining oldiga dumalab qaytdi. Uydan yaxshi joy yo‘q!"),
        ), t("Кого колобок встретил первым?", "Kolobok birinchi bo‘lib kimni uchratdi?"), listOf("bz_bunny.png", "tale_q_fox.jpg"), 0,
            t("Правильно, зайчика!", "To‘g‘ri, quyonchani!"), t("Первым был зайчик!", "Birinchisi quyoncha edi!")),
        FairyTale("teremok", listOf(
            "tale_teremok_1.jpg" to t("Стоит в поле теремок. Прибежала мышка-норушка и стала в нём жить.", "Dalada kichkina uycha turibdi. Sichqoncha yugurib keldi va unda yashay boshladi."),
            "tale_teremok_2.jpg" to t("Прискакала лягушка-квакушка: «Кто в теремочке живёт?» — «Я, мышка! Заходи!»",
                "Qurbaqacha sakrab keldi: «Uychada kim yashaydi?» — «Men, sichqoncha! Kiravering!»"),
            "tale_teremok_3.jpg" to t("Прибежал зайчик-побегайчик — и его пустили.", "Quyoncha yugurib keldi — uni ham kiritishdi."),
            "tale_teremok_4.jpg" to t("Пришла лисичка-сестричка. Живут вчетвером, дружно.", "Tulkicha keldi. To‘rtovlon ahil yashay boshlashdi."),
            "tale_teremok_5.jpg" to t("Прибежал волчок — серый бочок. Стало их пятеро!", "Kulrang bo‘richa yugurib keldi. Endi ular beshta bo‘lishdi!"),
            "tale_teremok_6.jpg" to t("А потом пришёл медведь. Большой-пребольшой — в теремок не помещается!", "Keyin ayiq keldi. Juda katta — uychaga sig‘maydi!"),
            "tale_teremok_7.jpg" to t("Тогда все вместе построили новый большой теремок — места хватило всем!", "Shunda hammasi birga yangi katta uy qurishdi — hammaga joy yetdi!"),
        ), t("Кто первым поселился в теремке?", "Uychaga birinchi bo‘lib kim keldi?"), listOf("tale_q_frog.jpg", "tale_q_mouse.jpg"), 1,
            t("Правильно, мышка!", "To‘g‘ri, sichqoncha!"), t("Первой была мышка!", "Birinchisi sichqoncha edi!")),
    )

    fun named(id: String) = id.trim().lowercase().let { k -> all.firstOrNull { it.id == k } }
}

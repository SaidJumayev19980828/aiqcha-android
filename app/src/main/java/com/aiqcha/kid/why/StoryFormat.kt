package com.aiqcha.kid.why

import org.json.JSONArray
import org.json.JSONObject

// Сказка с картинками как данные — порт StoryFormat.swift. Сказку может прислать сервер (docs/story-format.md),
// приложение её только рисует. Чтение терпеливое: незнакомые картинки пропускаются, пропущенные числа —
// значения по умолчанию, числа могут быть строкой; лишнее обрезается.

object StoryLimits {
    const val PAGES = 7
    const val ITEMS = 14
    const val PICTURE_ITEMS = 6
    const val PARTICLES = 40
    const val TEXT = 400

    fun clamp(v: Double, lo: Double, hi: Double): Double = if (v.isFinite()) v.coerceIn(lo, hi) else lo
}

data class StoryText(val ru: String, val uz: String) {
    fun of(uzbek: Boolean) = if (uzbek) uz else ru

    companion object {
        fun from(o: JSONObject?): StoryText? {
            o ?: return null
            val ru = o.text("ru")
            val uz = o.text("uz")
            val first = ru ?: uz ?: return null
            return StoryText(ru ?: first, uz ?: first)
        }
    }
}

/** Одна картинка на странице: что это, где, какого размера и как появляется. */
data class StoryItem(
    val kind: String,
    val x: Double,
    val y: Double,
    val size: Double?,
    val w: Double?,
    val h: Double?,
    val color: String?,
    val colorTo: String?,
    val at: Double,
    val grow: Double?,
    val growFrom: Double?,
    val to: List<Double>?,
    val dur: Double?,
    val count: Int?,
    val mood: String?,
    val on: Boolean?,
    val phase: Double,
    val phaseTo: Double?,
    val flip: Boolean,
) {
    companion object {
        fun from(o: JSONObject?): StoryItem? {
            o ?: return null
            val kind = (o.text("kind") ?: "").lowercase()
            if (kind !in StoryArt.kinds) return null
            val to = o.optJSONArray("to")?.let { a ->
                val values = (0 until a.length()).mapNotNull { a.number(it) }
                if (values.size >= 2) listOf(StoryLimits.clamp(values[0], -0.5, 1.5), StoryLimits.clamp(values[1], -0.5, 1.5)) else null
            }
            return StoryItem(
                kind = kind,
                x = StoryLimits.clamp(o.number("x") ?: 0.5, -0.3, 1.3),
                y = StoryLimits.clamp(o.number("y") ?: 0.5, -0.3, 1.3),
                size = o.number("size")?.let { StoryLimits.clamp(it, 0.005, 1.5) },
                w = o.number("w")?.let { StoryLimits.clamp(it, 0.02, 1.5) },
                h = o.number("h")?.let { StoryLimits.clamp(it, 0.02, 1.5) },
                color = o.text("color"),
                colorTo = o.text("colorTo"),
                at = StoryLimits.clamp(o.number("at") ?: 0.0, 0.0, 60.0),
                grow = o.number("grow")?.let { StoryLimits.clamp(it, 0.0, 60.0) },
                growFrom = o.number("growFrom")?.let { StoryLimits.clamp(it, 0.0, 3.0) },
                to = to,
                dur = o.number("dur")?.let { StoryLimits.clamp(it, 0.1, 120.0) },
                count = o.number("count")?.let { StoryLimits.clamp(it, 1.0, StoryLimits.PARTICLES.toDouble()).toInt() },
                mood = o.text("mood")?.lowercase(),
                on = o.flag("on"),
                phase = StoryLimits.clamp(o.number("phase") ?: 0.0, -100.0, 100.0),
                phaseTo = o.number("phaseTo")?.let { StoryLimits.clamp(it, -100.0, 100.0) },
                flip = o.flag("flip") ?: false,
            )
        }

        fun list(a: JSONArray?, limit: Int): List<StoryItem> =
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { from(a.optJSONObject(it)) }.take(limit)
    }
}

/** Страница: что говорит Мишка, небо, земля и картинки. */
data class StoryPage(val text: StoryText, val sky: String, val skyTo: String?, val ground: String, val items: List<StoryItem>) {
    companion object {
        fun from(o: JSONObject?): StoryPage? {
            o ?: return null
            val text = StoryText.from(o) ?: return null
            val sky = (o.text("sky") ?: "").lowercase()
            val skyTo = (o.text("skyTo") ?: "").lowercase()
            val ground = (o.text("ground") ?: "").lowercase()
            return StoryPage(
                text,
                if (StoryArt.skies.containsKey(sky)) sky else "day",
                if (StoryArt.skies.containsKey(skyTo)) skyTo else null,
                if (ground in StoryArt.grounds) ground else "none",
                StoryItem.list(o.optJSONArray("items"), StoryLimits.ITEMS),
            )
        }
    }
}

/** Маленькая картинка для вопроса-проверки. */
data class StoryPicture(val sky: String?, val items: List<StoryItem>) {
    companion object {
        fun from(v: Any?): StoryPicture? = when (v) {
            is JSONArray -> StoryPicture(null, StoryItem.list(v, StoryLimits.PICTURE_ITEMS))
            is JSONObject -> {
                val sky = (v.text("sky") ?: "").lowercase()
                val items = v.optJSONArray("items")?.let { StoryItem.list(it, StoryLimits.PICTURE_ITEMS) }
                    ?: listOfNotNull(StoryItem.from(v))
                StoryPicture(if (StoryArt.skies.containsKey(sky)) sky else null, items)
            }
            else -> null
        }
    }
}

/** Вопрос-проверка: две картинки, одна верная. */
data class StoryQuiz(val ask: StoryText, val yes: StoryText, val no: StoryText, val options: List<StoryPicture>, val right: Int) {
    companion object {
        fun from(o: JSONObject?): StoryQuiz? {
            o ?: return null
            val ask = StoryText.from(o.optJSONObject("ask")) ?: return null
            val yes = StoryText.from(o.optJSONObject("yes")) ?: return null
            val no = StoryText.from(o.optJSONObject("no")) ?: return null
            val list = o.optJSONArray("options") ?: return null
            val pictures = (0 until list.length()).mapNotNull { StoryPicture.from(list.opt(it)) }.filter { it.items.isNotEmpty() }
            if (pictures.size < 2) return null
            return StoryQuiz(ask, yes, no, pictures.take(2), StoryLimits.clamp(o.number("right") ?: 0.0, 0.0, 1.0).toInt())
        }
    }
}

data class Story(val id: String, val pages: List<StoryPage>, val quiz: StoryQuiz) {
    companion object {
        /** Сказка из JSON; null — её нельзя показать. */
        fun decode(json: String): Story? = try { from(JSONObject(json)) } catch (e: Exception) { null }

        fun from(o: JSONObject?): Story? {
            o ?: return null
            val list = o.optJSONArray("pages") ?: return null
            val pages = (0 until list.length()).mapNotNull { StoryPage.from(list.optJSONObject(it)) }.take(StoryLimits.PAGES)
            if (pages.isEmpty()) return null
            val quiz = StoryQuiz.from(o.optJSONObject("quiz")) ?: return null
            return Story(o.text("id") ?: "story", pages, quiz)
        }
    }
}

// MARK: терпеливое чтение

internal fun JSONObject.text(key: String): String? {
    val v = opt(key) as? String ?: return null
    val t = v.trim()
    return if (t.isEmpty()) null else t.take(StoryLimits.TEXT)
}

internal fun JSONObject.number(key: String): Double? = when (val v = opt(key)) {
    is Number -> v.toDouble().takeIf { it.isFinite() }
    is String -> v.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
    else -> null
}

internal fun JSONArray.number(i: Int): Double? = when (val v = opt(i)) {
    is Number -> v.toDouble().takeIf { it.isFinite() }
    is String -> v.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
    else -> null
}

internal fun JSONObject.flag(key: String): Boolean? = when (val v = opt(key)) {
    is Boolean -> v
    is Number -> v.toDouble() != 0.0
    is String -> v.lowercase() == "true"
    else -> null
}

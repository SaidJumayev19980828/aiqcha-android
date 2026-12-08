package com.aiqcha.kid.why

import android.content.Context

/** Готовые сказки с картинками на частые вопросы (файлы в assets/stories) — порт StoryLibrary.swift. */
object StoryLibrary {
    private val cache = mutableMapOf<String, Story?>()
    private var context: Context? = null

    fun init(c: Context) { context = c.applicationContext }

    private val tiles = listOf(
        "откуда берётся дождь" to "rain", "yomg‘ir qayerdan keladi" to "rain",
        "почему солнце светит" to "sun", "quyosh nega porlaydi" to "sun",
        "почему ночью темно" to "night", "kechasi nega qorong‘i" to "night",
        "как дышат рыбки" to "fish", "baliqlar qanday nafas oladi" to "fish",
    )

    fun named(id: String): Story? {
        val key = id.trim().lowercase()
        if (key !in setOf("rain", "sun", "night", "fish")) return null
        return cache.getOrPut(key) {
            val json = runCatching { context?.assets?.open("stories/$key.json")?.use { it.readBytes().decodeToString() } }.getOrNull()
            json?.let { Story.decode(it) }
        }
    }

    private fun plain(question: String): String {
        var q = question.lowercase().replace("ё", "е")
        for (mark in listOf("'", "’", "`", "ʻ", "ʼ")) q = q.replace(mark, "‘")
        return q.trim(' ', '?', '!', '.', ',', '…', '«', '»', '"', '\n', '\t')
    }

    private fun has(q: String, words: List<String>) = words.any { q.contains(it) }

    /** Сказка на этот вопрос, если она есть; иначе null — тогда отвечает мультик с сервера. */
    fun match(question: String): Story? {
        val q = plain(question)
        for ((text, id) in tiles) if (q == plain(text)) return named(id)
        if (has(q, listOf("дожд", "yomg", "емғир"))) return named("rain")
        if (has(q, listOf("рыб")) && has(q, listOf("дыш", "дых"))) return named("fish")
        if (has(q, listOf("baliq")) && has(q, listOf("nafas"))) return named("fish")
        if (has(q, listOf("ноч", "темно", "темне", "kechasi", "kechqurun", "tunda", "qorong"))) return named("night")
        if (has(q, listOf("солн")) && has(q, listOf("свет", "ярк", "гор", "грее"))) return named("sun")
        if (has(q, listOf("quyosh")) && has(q, listOf("porla", "nur", "yorug", "yorit", "issiq", "isit", "yona", "yonib"))) return named("sun")
        return null
    }
}

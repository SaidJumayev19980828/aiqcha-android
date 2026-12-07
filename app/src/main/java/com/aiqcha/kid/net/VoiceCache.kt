package com.aiqcha.kid.net

import com.aiqcha.kid.Lang
import com.aiqcha.kid.Prefs
import java.io.File
import java.security.MessageDigest

/** Озвученные фразы на диске: повторная фраза звучит сразу, без сети. */
object VoiceCache {
    private fun file(phrase: String, lang: Lang): File? {
        val dir = Prefs.cacheDir ?: return null
        val name = MessageDigest.getInstance("SHA-256").digest("${lang.code}|$phrase".toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
        return File(File(dir, "voice").apply { mkdirs() }, "$name.clip")
    }

    fun get(phrase: String, lang: Lang): ByteArray? = file(phrase, lang)?.takeIf { it.exists() && it.length() > 100 }?.readBytes()

    fun put(phrase: String, lang: Lang, data: ByteArray) {
        file(phrase, lang)?.writeBytes(data)
    }
}

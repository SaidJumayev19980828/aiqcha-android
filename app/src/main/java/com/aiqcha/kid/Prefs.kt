package com.aiqcha.kid

import android.content.Context
import android.content.SharedPreferences
import java.io.File

enum class Lang(val code: String) { UZ("uz"), RU("ru") }

/** Сохранённое между запусками: мишка (bearId после подключения родителем), язык. */
object Prefs {
    private var prefs: SharedPreferences? = null
    var cacheDir: File? = null
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("aiqcha", Context.MODE_PRIVATE)
        cacheDir = context.cacheDir
    }

    var bearId: String?
        get() = prefs?.getString("bearId", null)?.takeIf { it.length == 36 }
        set(value) { prefs?.edit()?.putString("bearId", value)?.apply() }

    var lang: Lang?
        get() = prefs?.getString("lang", null)?.let { c -> Lang.entries.firstOrNull { it.code == c } }
        set(value) { prefs?.edit()?.putString("lang", value?.code)?.apply() }
}

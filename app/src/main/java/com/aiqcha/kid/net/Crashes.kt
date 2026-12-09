package com.aiqcha.kid.net

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.aiqcha.kid.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Отчёт о падении. Упала Kotlin-часть — причина сразу записывается в настройки; упал движок (Filament, звук и т. п.) —
 * Android сам помнит причину выхода (ApplicationExitInfo, Android 11+). При следующем запуске всё уходит на сервер
 * (POST /api/v1/crash → лог Railway, строка «APP CRASH»).
 */
object Crashes {
    private const val KEY = "lastCrash"
    private const val SEEN = "lastExitSeen"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun install(context: Context) {
        val prefs = context.getSharedPreferences("aiqcha", Context.MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                prefs.edit().putString(KEY, "thread ${thread.name}\n" + android.util.Log.getStackTraceString(error).take(18000)).commit()
            }
            previous?.uncaughtException(thread, error)
        }
        scope.launch { report(context) }
    }

    private suspend fun report(context: Context) {
        val prefs = context.getSharedPreferences("aiqcha", Context.MODE_PRIVATE)
        prefs.getString(KEY, null)?.let { trace ->
            if (send("java", trace)) prefs.edit().remove(KEY).apply()
        }
        if (Build.VERSION.SDK_INT < 30) return
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val seen = prefs.getLong(SEEN, 0)
        val exits = runCatching { am.getHistoricalProcessExitReasons(null, 0, 5) }.getOrNull() ?: return
        val bad = exits.filter {
            it.timestamp > seen && it.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
        }
        for (exit in bad.sortedBy { it.timestamp }) {
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH -> "crash"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "native"
                ApplicationExitInfo.REASON_ANR -> "anr"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "low-memory"
                else -> "init"
            }
            val tomb = runCatching { exit.traceInputStream?.use { it.readBytes().decodeToString() } }.getOrNull().orEmpty()
            val text = "${exit.description ?: ""} pss=${exit.pss}kB rss=${exit.rss}kB\n" + tomb.take(17000)
            if (!send(kind, text)) return
        }
        exits.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong(SEEN, maxOf(seen, it)).apply() }
    }

    private suspend fun send(kind: String, trace: String): Boolean {
        val body = JSONObject().put("platform", "ANDROID").put("device", "${Build.MANUFACTURER} ${Build.MODEL}".take(120))
            .put("os", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})").put("app", BuildConfig.VERSION_NAME)
            .put("kind", kind).put("trace", trace.take(20000))
        val r = Http.post("${Server.HOME}/api/v1/crash", body, mapOf("X-Aiqcha-Key" to "dev-app-key"), 10_000)
        return r != null && r.first in 200..299
    }
}

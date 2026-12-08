package com.aiqcha.kid.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.delay
import com.aiqcha.kid.net.Live
import java.io.File
import kotlin.math.log10

/**
 * Ухо Мишки: одна реплика ребёнка в m4a (AAC, 16 кГц, моно — как в iOS). Ждёт голоса до [wait] секунд,
 * заканчивает после [pause] секунд тишины или через [longest] секунд. null — никто не заговорил.
 */
class Ear(private val context: Context) {
    private val file = File(context.cacheDir, "ear.m4a")
    /** Ухо одно: новый слушатель забирает его у прежнего, прежний тихо выходит (как в iOS). */
    @Volatile private var generation = 0
    @Volatile private var active: MediaRecorder? = null

    suspend fun listen(wait: Double = 25.0, pause: Double = 1.2, longest: Double = 14.0): Pair<ByteArray, Int>? {
        val mine = ++generation
        active?.let { Live.event("ear", "ухо забрал новый слушатель"); stop(it) }
        active = null
        val r = open() ?: run {
            // микрофон не открылся: секунду ждём и пробуем ещё раз
            delay(400)
            if (generation != mine) return null
            open()
        } ?: run {
            Live.event("ear", "микрофон не открылся")
            delay(1000)                      // не крутимся вхолостую
            return null
        }
        active = r
        var floor = -50.0
        var spokeAt: Double? = null
        var lastLoud = 0.0
        var t = 0.0
        try {
            while (true) {
                delay(100); t += 0.1
                if (generation != mine) return null          // ухо забрал другой слушатель
                val amp = r.maxAmplitude.coerceAtLeast(1)
                val db = 20 * log10(amp / 32767.0)
                if (spokeAt == null) floor = minOf(-30.0, floor * 0.95 + db * 0.05)
                if (db > maxOf(-42.0, floor + 9)) { if (spokeAt == null) spokeAt = t; lastLoud = t }
                val s = spokeAt
                if (s != null) { if (t - lastLoud >= pause || t - s >= longest) break }
                else if (t >= wait) break
            }
        } finally {
            if (active === r) { stop(r); active = null }
        }
        val s = spokeAt ?: return null
        if (lastLoud - s < 0.15 || !file.exists() || file.length() < 1500) return null
        return file.readBytes() to (t * 1000).toInt()
    }

    private fun open(): MediaRecorder? {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)   // система убирает эхо и шум
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(16_000)
            r.setAudioChannels(1)
            r.setAudioEncodingBitRate(32_000)
            r.setOutputFile(file.path)
            r.prepare()
            r.start()
            r
        } catch (e: Exception) {
            try { r.release() } catch (_: Exception) {}
            null
        }
    }

    private fun stop(r: MediaRecorder) {
        try { r.stop() } catch (_: Exception) {}
        try { r.release() } catch (_: Exception) {}
    }
}

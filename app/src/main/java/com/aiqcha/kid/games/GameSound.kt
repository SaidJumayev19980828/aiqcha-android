package com.aiqcha.kid.games

import android.content.Context
import android.media.MediaPlayer
import com.aiqcha.kid.net.Loudness
import java.io.File
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.pow
import kotlin.math.sin

/** Звуки игр (на сайте их синтезирует браузер): звон, мягкий барабан, танцевальная мелодия. Порт GamesSound. */
class GameSound(private val context: Context) {
    private val players = mutableListOf<MediaPlayer>()
    private val files = mutableMapOf<String, File>()

    fun chime() = start("chime") { wav(chimeSamples()) }
    fun boom() = start("boom") { FloatArray((RATE * 0.34).toInt()).also { addBoom(it, 0.0) }.let { wav(it) } }
    /** Мягкое «не эта»: тон сползает с 330 до 220 Гц. */
    fun bump() = start("bump") {
        val total = (RATE * 0.32).toInt()
        var phase = 0.0
        wav(FloatArray(total) { n ->
            val t = n / RATE
            phase += 2 * PI * 330 * (220.0 / 330.0).pow(minOf(t, 0.25) / 0.25) / RATE
            (sin(phase) * 0.18 * 2.4 * (0.001 / 0.18).pow(minOf(t / 0.3, 1.0))).toFloat()
        })
    }

    fun tune(seconds: Double) {
        if (!Loudness.music) return                      // родитель выключил музыку
        start("tune_${(seconds * 10).toInt()}") { wav(tuneSamples(seconds)) }
    }

    fun stop() {
        players.forEach { runCatching { it.stop(); it.release() } }
        players.clear()
    }

    private fun start(key: String, make: () -> ByteArray) {
        players.removeAll { p -> val done = runCatching { !p.isPlaying }.getOrDefault(true); if (done) runCatching { p.release() }; done }
        val file = files.getOrPut(key) { File(context.cacheDir, "snd_$key.wav").apply { writeBytes(make()) } }
        val p = MediaPlayer()
        try {
            p.setDataSource(file.path)
            p.prepare()
            p.setVolume(Loudness.level, Loudness.level)
            p.start()
            players += p
        } catch (e: Exception) { runCatching { p.release() } }
    }

    companion object {
        private const val RATE = 22050.0

        private fun chimeSamples(): FloatArray {
            val total = (RATE * 1.25).toInt()
            val out = FloatArray(total)
            val notes = doubleArrayOf(660.0, 880.0, 1320.0, 1760.0)
            for (i in notes.indices) {
                val begin = i * 0.07
                for (n in 0 until total) {
                    val t = n / RATE - begin
                    if (t < 0 || t > 1) continue
                    val gain = if (t < 0.02) 0.12 * t / 0.02 else 0.12 * (0.001 / 0.12).pow((t - 0.02) / 0.88)
                    out[n] += (gain * sin(2 * PI * notes[i] * t)).toFloat()
                }
            }
            return out
        }

        private fun addBoom(out: FloatArray, begin: Double) {
            val first = (begin * RATE).toInt()
            val count = (RATE * 0.32).toInt()
            var phase = 0.0
            for (n in 0 until count) {
                val index = first + n
                if (index >= out.size) break
                val t = n / RATE
                val frequency = if (t < 0.22) 150 * (48.0 / 150.0).pow(t / 0.22) else 48.0
                phase += 2 * PI * frequency / RATE
                val gain = 0.5 * (0.001 / 0.5).pow(t / 0.3)
                out[index] += (gain * sin(phase)).toFloat()
            }
        }

        private fun tuneSamples(seconds: Double): FloatArray {
            val notes = doubleArrayOf(523.0, 659.0, 784.0, 659.0, 587.0, 698.0, 880.0, 698.0)
            val step = 0.25
            val steps = (seconds / step).toInt()
            val out = FloatArray((RATE * (seconds + 0.5)).toInt())
            val length = (RATE * step).toInt()
            for (i in 0 until steps) {
                val first = (i * step * RATE).toInt()
                val frequency = notes[i % notes.size]
                for (n in 0 until length) {
                    val index = first + n
                    if (index >= out.size) break
                    val t = n / RATE
                    val gain = if (t < 0.02) 0.07 * t / 0.02 else 0.07 * (0.001 / 0.07).pow((t - 0.02) / (step * 0.9 - 0.02))
                    val triangle = asin(sin(2 * PI * frequency * t)) * 2 / PI
                    out[index] += (gain * triangle).toFloat()
                }
                if (i % 2 == 0) addBoom(out, i * step)
            }
            return out
        }

        /** WAV: один канал, 16 бит. */
        private fun wav(samples: FloatArray): ByteArray {
            val data = samples.size * 2
            val b = java.io.ByteArrayOutputStream(44 + data)
            fun put16(v: Int) { b.write(v and 0xFF); b.write((v shr 8) and 0xFF) }
            fun put32(v: Int) { put16(v and 0xFFFF); put16((v shr 16) and 0xFFFF) }
            b.write("RIFF".toByteArray()); put32(36 + data); b.write("WAVE".toByteArray())
            b.write("fmt ".toByteArray()); put32(16); put16(1); put16(1); put32(RATE.toInt()); put32(RATE.toInt() * 2); put16(2); put16(16)
            b.write("data".toByteArray()); put32(data)
            for (s in samples) put16((s.coerceIn(-1f, 1f) * 32767).toInt())
            return b.toByteArray()
        }
    }
}

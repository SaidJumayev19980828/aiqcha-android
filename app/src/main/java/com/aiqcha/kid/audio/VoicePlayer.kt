package com.aiqcha.kid.audio

import android.content.Context
import android.media.MediaPlayer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/** Голос Мишки: играет звук и ждёт, пока он закончится. */
class VoicePlayer(private val context: Context) {
    private var player: MediaPlayer? = null

    suspend fun play(data: ByteArray) {
        stop()
        val file = File(context.cacheDir, "say_${System.nanoTime()}.mp3").apply { writeBytes(data) }
        suspendCancellableCoroutine { c ->
            val p = MediaPlayer()
            player = p
            try {
                p.setDataSource(file.path)
                p.setOnCompletionListener { com.aiqcha.kid.ui.BearMouth.stop(); file.delete(); if (c.isActive) c.resume(Unit) }
                p.setOnErrorListener { _, _, _ -> file.delete(); if (c.isActive) c.resume(Unit); true }
                p.prepare()
                p.setVolume(com.aiqcha.kid.net.Loudness.level, com.aiqcha.kid.net.Loudness.level)
                p.start()
                com.aiqcha.kid.ui.BearMouth.watch(p.audioSessionId)
            } catch (e: Exception) {
                if (c.isActive) c.resume(Unit)
            }
            c.invokeOnCancellation { stop() }
        }
    }

    /** Короткий звук из assets (ru_hello.mp3 и т.п.). */
    suspend fun asset(name: String) {
        val data = try { context.assets.open(name).use { it.readBytes() } } catch (e: Exception) { return }
        play(data)
    }

    fun stop() {
        com.aiqcha.kid.ui.BearMouth.stop()
        player?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        player = null
    }
}

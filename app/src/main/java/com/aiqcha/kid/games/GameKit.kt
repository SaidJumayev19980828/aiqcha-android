package com.aiqcha.kid.games

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.net.Live
import com.aiqcha.kid.ui.AssetImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Голос игры: Мишка говорит по-русски или по-узбекски; speak обрывает прошлую реплику и не ждёт. */
class GameVoice(private val model: AppModel, private val scope: CoroutineScope, private val room: String) {
    private var speech: Job? = null
    var speaking = false
        private set
    val ru get() = model.lang != Lang.UZ

    suspend fun say(ruText: String, uzText: String) {
        val text = if (ru) ruText else uzText
        speaking = true
        try {
            Live.event("say", text, mapOf("room" to room))
            val data = model.voiceData(text) ?: return
            model.playVoice(data)
        } finally { speaking = false }
    }

    fun speak(ruText: String, uzText: String) {
        speech?.cancel()
        model.stopVoice()
        speech = scope.launch { say(ruText, uzText) }
    }

    fun hush() { speech?.cancel(); model.stopVoice() }
}

/** Ставит элемент шириной w и высотой h центром в точку (x, y). */
fun Modifier.at(x: Dp, y: Dp, w: Dp, h: Dp) = this.offset(x - w / 2, y - h / 2).size(w, h)

/** Герой игры: покачивается, прыгает от радости, качает головой при ошибке. */
@Composable
fun Hero(name: String, shaking: Boolean, hopping: Boolean, modifier: Modifier) {
    val sway by rememberInfiniteTransition(label = "sway").animateFloat(-1.5f, 1.5f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "s")
    val shake by rememberInfiniteTransition(label = "shake").animateFloat(-8f, 8f, infiniteRepeatable(tween(80), RepeatMode.Reverse), label = "k")
    val hop by rememberInfiniteTransition(label = "hop").animateFloat(0f, 1f, infiniteRepeatable(tween(300), RepeatMode.Reverse), label = "h")
    val lift by animateFloatAsState(if (hopping) hop else 0f, spring(), label = "l")
    Box(
        modifier.graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f)
            rotationZ = if (shaking) shake else sway
            translationY = -size.height * 0.14f * lift
        }
    ) { AssetImage(name, Modifier.fillMaxSize()) }
}


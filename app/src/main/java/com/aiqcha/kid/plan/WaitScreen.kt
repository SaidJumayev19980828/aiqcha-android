package com.aiqcha.kid.plan

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.games.GameSound
import com.aiqcha.kid.net.BearLink
import com.aiqcha.kid.ui.AssetImage
import com.aiqcha.kid.ui.Bear3D
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

// Экран ожидания — порт Wait.swift: дневная поляна и Мишка. Мишка здоровается, спрашивает сервер, что провести сейчас,
// и сам начинает занятие; если занятия нет — один раз говорит, что будет дальше, и ждёт (15 с, потом раз в минуту).

private object WaitLines {
    fun soon(l: Lang) = if (l == Lang.UZ) "Tez orada shug‘ullanamiz!" else "Скоро позанимаемся!"
    fun done(l: Lang) = if (l == Lang.UZ) "Bugunga yetadi, ertagacha!" else "На сегодня всё, до завтра!"
    fun invite(l: Lang) = if (l == Lang.UZ) "Shug‘ullanish vaqti keldi!" else "Пора заниматься!"
}

private class WaitFlow(private val model: AppModel, private val sound: GameSound, private val scope: CoroutineScope) {
    private var said: String? = null
    private var speaking = false
    private var pokes = 0
    private var settle: Job? = null

    suspend fun run() {
        model.clip = "Idle_9"
        var invite = true
        if (!model.greeted) {
            model.greeted = true
            speaking = true
            model.clip = "Wave_One_Hand"
            model.hello()
            delay(800)
            speaking = false
            model.clip = "Idle_9"
            invite = false
        } else delay(800)
        var asked = 0
        while (coroutineContext.isActive) {
            if (BearLink.talkOnly) { delay(1000); continue }
            BearLink.childLang?.let { /* язык меняет родитель; AppModel.follow уже подхватил */ }
            val now = PlanClient.now()
            asked += 1
            if (now is PlanNow.Session && System.currentTimeMillis() >= model.planBreakUntil) {
                Log.i("PLAN", "wait: a session is due")
                if (invite) speak(WaitLines.invite(model.lang))
                model.startPlan(now.session)
                return
            }
            invite = true
            val mood = if (now is PlanNow.Nothing && model.doneToday) "done" else "soon"
            if (said != mood) {
                said = mood
                speak(if (mood == "done") WaitLines.done(model.lang) else WaitLines.soon(model.lang))
            }
            var pause = if (asked <= 4) 15_000L else 60_000L
            val left = model.planBreakUntil - System.currentTimeMillis()
            if (left > 0) pause = minOf(pause, left + 1000)
            val until = System.currentTimeMillis() + pause
            while (System.currentTimeMillis() < until && coroutineContext.isActive) {
                val at = BearLink.pendingStartNow()
                if (at != null) {
                    BearLink.startNowHandled(at)
                    val asap = PlanClient.now(anyTime = true)
                    if (asap is PlanNow.Session) { speak(WaitLines.invite(model.lang)); model.startPlan(asap.session); return }
                    said = "soon"
                    speak(WaitLines.soon(model.lang))
                    break
                }
                delay(1000)
            }
        }
    }

    fun poke() {
        if (speaking) return
        val moves = listOf("Wave_One_Hand" to 3600L, "Hop_with_Arms_Raised" to 2200L, "Cheer_with_Both_Hands" to 2700L, "Jazz_Hands" to 2500L)
        val move = moves[pokes % moves.size]
        pokes += 1
        sound.chime()
        model.clip = move.first
        settle?.cancel()
        settle = scope.launch { delay(move.second); if (!speaking) model.clip = "Idle_9" }
    }

    fun stop() { settle?.cancel(); sound.stop(); if (speaking) model.stopVoice() }

    private suspend fun speak(text: String) {
        settle?.cancel()
        speaking = true
        model.clip = "Talk_with_Hands_Open"
        model.sayLine(text)
        speaking = false
        model.clip = "Idle_9"
    }
}

@Composable
fun WaitScreen(model: AppModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sound = remember { GameSound(context) }
    val flow = remember { WaitFlow(model, sound, scope) }
    LaunchedEffect(Unit) { flow.run() }
    DisposableEffect(Unit) { onDispose { flow.stop() } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        AssetImage("forest0.jpg", Modifier.fillMaxSize(), ContentScale.Crop)
        // тень под ступнями: без неё Мишка на поляне кажется висящим в воздухе
        Box(Modifier.offset(w / 2 - h * 0.17f, h * 0.9f - h * 0.0225f).size(h * 0.34f, h * 0.045f).blur(6.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f)))
        Bear3D(model.clip, Modifier.offset(w / 2 - h * 0.33f, h * 0.9f - h * 0.95f).size(h * 0.66f, h * 0.95f))
        Box(Modifier.offset(w / 2 - h * 0.35f, h * 0.18f).size(h * 0.7f, h * 0.8f)
            .clickable(remember { MutableInteractionSource() }, null) { flow.poke() })
    }
}

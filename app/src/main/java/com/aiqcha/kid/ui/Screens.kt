package com.aiqcha.kid.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.Portal
import com.aiqcha.kid.why.WhyIdeas
import com.aiqcha.kid.why.WhyLayout
import com.aiqcha.kid.why.WhyStageView
import com.aiqcha.kid.why.WhyStoryView

/** Первый экран: видео-мишка выходит на поляну и спрашивает язык. Две большие кнопки с названием языка. */
@Composable
fun LanguageScreen(model: AppModel) {
    Box(Modifier.fillMaxSize()) {
        AssetImage("hub.jpg", Modifier.fillMaxSize(), ContentScale.Crop)
        VideoBear(model.stageClip, Modifier.fillMaxSize())
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val size = (maxWidth * 0.19f).coerceIn(120.dp, 240.dp)
            LangButton("O‘zbekcha", Color(0xFF14857A), size, Modifier.align(Alignment.CenterStart).offset(x = maxWidth * 0.08f)) { model.pick(Lang.UZ) }
            LangButton("Русский", Color(0xFFE0533D), size, Modifier.align(Alignment.CenterEnd).offset(x = -maxWidth * 0.08f)) { model.pick(Lang.RU) }
        }
    }
}

@Composable
private fun LangButton(title: String, color: Color, size: androidx.compose.ui.unit.Dp, modifier: Modifier, onTap: () -> Unit) {
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(-6f, 6f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "y")
    Box(
        modifier.offset(y = bob.dp).size(size).shadow(14.dp, CircleShape).clip(CircleShape)
            .background(Brush.radialGradient(listOf(color.copy(alpha = 0.85f), color)))
            .border(6.dp, Color.White, CircleShape)
            .clickable(remember { MutableInteractionSource() }, null, onClick = onTap),
        contentAlignment = Alignment.Center
    ) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** Полянка: четыре портала на картинке мира, Мишка посередине; тап по Мишке — поболтать. */
@Composable
fun GladeScreen(model: AppModel) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        AssetImage("world.jpg", Modifier.fillMaxSize(), ContentScale.Crop)
        Portal.entries.filter { it.cx >= 0 }.forEach { p ->
            val d = h * 0.42f
            Box(
                Modifier.offset(x = w * p.cx - d / 2, y = h * p.cy - d / 2).size(d).clip(CircleShape)
                    .clickable(remember { MutableInteractionSource() }, null) { model.enter(p) }
            )
        }
        Bear3D(model.clip, Modifier.align(Alignment.BottomCenter).size(width = h * 0.6f, height = h * 0.78f))
        Box(
            Modifier.align(Alignment.BottomCenter).size(width = h * 0.4f, height = h * 0.6f)
                .clickable(remember { MutableInteractionSource() }, null) { model.enter(Portal.CHAT) }
        )
    }
}

/** Комната портала: фон, Мишка, кнопка «домой»; в «Почему?» и разговоре — картинки-вопросы, сказка и мультик слева от Мишки. */
@Composable
fun RoomScreen(model: AppModel, portal: Portal) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        if (portal.background.isEmpty()) {
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF3557B0), Color(0xFF121C4D), Color(0xFF0A1030)))))
        } else {
            AssetImage(portal.background, Modifier.fillMaxSize(), ContentScale.Crop)
        }
        if (portal == Portal.CARTOONS) {
            com.aiqcha.kid.rooms.CartoonsRoomView(model)
            HomeButton(model, Modifier.align(Alignment.TopStart))
            return@BoxWithConstraints
        }
        if (portal == Portal.LESSONS) {
            // в классе Мишка стоит слева: центр на 15% ширины, рост 60% высоты (как на сайте)
            Bear3D(model.clip, Modifier.offset(w * 0.15f - h * 0.21f, h * 0.36f).size(width = h * 0.42f, height = h * 0.62f))
            com.aiqcha.kid.rooms.LessonsRoomView(model)
            HomeButton(model, Modifier.align(Alignment.TopStart))
            return@BoxWithConstraints
        }
        if (portal == Portal.GAMES) {
            com.aiqcha.kid.games.GamesRoomView(model) {
                Bear3D(model.clip, Modifier.align(Alignment.BottomCenter).size(width = h * 0.62f, height = h * 0.95f))
            }
            HomeButton(model, Modifier.align(Alignment.TopStart))
            return@BoxWithConstraints
        }
        val stage = model.whyStage
        val story = model.whyStory
        val showing = stage != null || story != null
        val f = WhyLayout.frames(w, h)
        if (showing) {
            val m = Modifier.offset(f.stageX, f.stageY).size(f.stageW, f.stageH)
            if (story != null) WhyStoryView(story, { model.storyPick(it) }, m)
            else if (stage != null) WhyStageView(stage, m)
            Bear3D(model.clip, Modifier.offset(f.bearX, h - f.bearH - 6.dp).size(f.bearW, f.bearH))
        } else if (portal == Portal.CHAT) {
            // комната разговора: Мишка сам ходит по полу; вглубь комнаты он меньше и выше
            val walk = tween<Float>(model.roamMs, easing = LinearEasing)
            val x by animateFloatAsState(model.roamX, walk, label = "rx")
            val depth by animateFloatAsState(model.roamDepth, walk, label = "rd")
            val hidden by animateFloatAsState(if (model.bearHidden) 0f else 1f, tween(500), label = "hide")
            val nearFeet = h - 6.dp
            val feet = nearFeet + (h * 0.76f - nearFeet) * depth
            val bh = h * 0.95f * (1 - 0.6f * depth)
            Bear3D(model.clip, Modifier.offset(w * x - bh * 0.31f, feet - bh).size(width = bh * 0.62f, height = bh).alpha(hidden), model.facing)
        } else {
            Bear3D(model.clip, Modifier.align(Alignment.BottomCenter).size(width = h * 0.62f, height = h * 0.95f))
        }
        if (!showing && model.whyIdeas.isNotEmpty()) WhyIdeas(model.whyIdeas, w, h) { model.askIdea(it) }
        if (model.listening) {
            val pulse by rememberInfiniteTransition(label = "ear").animateFloat(0.9f, 1.15f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "s")
            Text("👂", fontSize = (26 * pulse).sp, modifier = Modifier.align(Alignment.TopCenter).offset(y = 24.dp))
        }
        HomeButton(model, Modifier.align(Alignment.TopStart))
    }
}

@Composable
private fun HomeButton(model: AppModel, modifier: Modifier) {
    Box(
        modifier.offset(16.dp, 14.dp).size(52.dp).shadow(6.dp, CircleShape).clip(CircleShape)
            .background(Color(0xF2FFF4DC)).clickable { model.backToGlade() },
        contentAlignment = Alignment.Center
    ) { Text("🏠", fontSize = 24.sp) }
}

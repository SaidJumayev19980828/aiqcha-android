package com.aiqcha.kid.plan

import android.annotation.SuppressLint
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.games.BazaarGameView
import com.aiqcha.kid.games.DressGameView
import com.aiqcha.kid.games.GameSound
import com.aiqcha.kid.games.SparkLayer
import com.aiqcha.kid.net.Loudness
import com.aiqcha.kid.ui.AssetImage
import com.aiqcha.kid.ui.Bear3D
import com.aiqcha.kid.why.StoryArt
import com.aiqcha.kid.why.WhyLayout
import com.aiqcha.kid.why.WhyStageView
import com.aiqcha.kid.why.WhyStoryView
import com.aiqcha.kid.why.frameClock
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Занятие по плану: комната, Мишка и картинки задания. Слов на экране нет, кнопок «назад» нет. */
@Composable
fun PlanScreen(model: AppModel, session: PlanSessionData) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sound = remember { GameSound(context) }
    val player = remember(session.id) { PlanPlayer(model, sound, scope) }
    LaunchedEffect(session.id) { player.run(session) }
    DisposableEffect(session.id) { onDispose { player.shutdown() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        AssetImage(player.background, Modifier.fillMaxSize(), ContentScale.Crop)
        val why = model.whyStage != null || model.whyStory != null
        if (why) {
            val f = WhyLayout.frames(w, h)
            val m = Modifier.offset(f.stageX, f.stageY).size(f.stageW, f.stageH)
            model.whyStory?.let { WhyStoryView(it, { n -> model.storyPick(n) }, m) } ?: model.whyStage?.let { WhyStageView(it, m) }
            Bear3D(model.clip, Modifier.offset(f.bearX, h - f.bearH - 6.dp).size(f.bearW, f.bearH))
        } else if (player.aside) {
            Bear3D(model.clip, Modifier.offset(w * 0.15f - h * 0.21f, h * 0.36f).size(width = h * 0.42f, height = h * 0.62f))
        } else {
            Bear3D(model.clip, Modifier.align(Alignment.BottomCenter).size(width = h * 0.44f, height = h * 0.66f))
        }
        if (!why) Content(player, w, h)
        player.cartoonUrl?.let { url -> CartoonLayer(url, player) }
        when (val s = player.stage) {
            is PlanStage.Bazaar -> if (s.game == "dress") DressGameView(model, s.count) { player.bazaarFinished() }
                                   else BazaarGameView(model, s.count) { player.bazaarFinished() }
            else -> {}
        }
        SparkLayer(player.sparks)
        if (player.stage !is PlanStage.Bazaar) Stars(player)
    }
}

@Composable
private fun Stars(player: PlanPlayer) {
    val lit = player.lit
    if (lit.isEmpty()) return
    Box(Modifier.padding(20.dp)) {
        if (lit.size > 6) {
            val done = lit.count { it }.toFloat() / lit.size
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("★", fontSize = 16.sp, color = if (done > 0) Color(0xFFFFD54A) else Color.White.copy(alpha = 0.35f))
                Box(Modifier.size(110.dp, 6.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.size((110 * done).dp, 6.dp).clip(RoundedCornerShape(50)).background(Color(0xD9FFD54A)))
                }
            }
        } else {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.28f)).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                lit.forEach { Text("★", fontSize = 24.sp, fontWeight = FontWeight.Black, color = if (it) Color(0xFFFFD54A) else Color.White.copy(alpha = 0.35f)) }
            }
        }
    }
}


@Composable
private fun Content(player: PlanPlayer, w: Dp, h: Dp) {
    val W = w.value; val H = h.value
    val left = W * 0.30f; val span = W * 0.67f
    val top = maxOf(H * 0.04f, 10f); val floor = H - maxOf(H * 0.08f, 14f)
    when (val s = player.stage) {
        is PlanStage.Calm -> Breath(s.started, (H * 0.5f).coerceIn(140f, 360f), W * 0.8f, H * 0.48f)
        is PlanStage.Talk -> TalkBadge(s.listening, (H * 0.36f).coerceIn(110f, 260f), W * 0.8f, H * 0.46f)
        is PlanStage.Tale -> {
            val areaTop = top + 56; val areaH = maxOf(floor - areaTop, 100f)
            val pw = minOf(span, areaH * 1.78f); val ph = pw / 1.78f
            key(s.image) { TalePage(s.image, Modifier.offset((left + span / 2 - pw / 2).dp, (areaTop + areaH / 2 - ph / 2).dp).size(pw.dp, ph.dp)) }
        }
        is PlanStage.TaleQuiz -> {
            val side = maxOf(minOf((floor - top) * 0.62f, span * 0.38f), 90f)
            Row(Modifier.offset((left + span / 2 - side * 1.15f).dp, ((top + floor) / 2 - side / 2).dp), horizontalArrangement = Arrangement.spacedBy((side * 0.3f).dp)) {
                s.options.forEachIndexed { i, name ->
                    val ring = when { s.picked == null -> Color.White; i == s.right -> Color(0xFF3FA35B); i == s.picked -> Color(0xFFE8553F); else -> Color.White }
                    Box(Modifier.size(side.dp).clip(CircleShape).background(Color.White).border(if (s.picked == null) 5.dp else 8.dp, ring, CircleShape)
                        .alpha(if (s.picked != null && s.picked != i && i != s.right) 0.5f else 1f)
                        .clickable(enabled = s.picked == null) { player.talePick(i) }) {
                        AssetImage(name, Modifier.fillMaxSize().padding((side * 0.06f).dp))
                    }
                }
            }
        }
        is PlanStage.WhyQuiz -> {
            val side = maxOf(minOf((floor - top) * 0.7f, span * 0.4f), 90f)
            val now = frameClock()
            Row(Modifier.offset((left + span / 2 - side * 1.1f).dp, ((top + floor) / 2 - side / 2).dp), horizontalArrangement = Arrangement.spacedBy((side * 0.2f).dp)) {
                s.options.take(2).forEachIndexed { n, pic ->
                    val ring = when { s.picked == null -> Color.White; n == s.right -> Color(0xFF40D959); n == s.picked -> Color(0xFFF2594D); else -> Color.White }
                    val shape = RoundedCornerShape((side * 0.18f).dp)
                    Box(Modifier.size(side.dp).shadow(14.dp, shape).clip(shape).background(Color(0xFFBDE3FF)).border(7.dp, ring, shape)
                        .clickable { player.whyPick(n) }) {
                        Canvas(Modifier.fillMaxSize()) { StoryArt.picture(this, pic, maxOf(now - s.started, 0.0)) }
                    }
                }
            }
        }
        is PlanStage.Move -> {
            val card = (W * 0.05f).coerceIn(26f, 54f)
            Row(Modifier.offset((W / 2 - (s.times * card * 0.66f + card) / 2).dp, (top + card * 0.4f).dp).shadow(18.dp, RoundedCornerShape(50))
                .clip(RoundedCornerShape(50)).background(Color(0xFFFFF7E0)).padding(horizontal = (card * 0.5f).dp, vertical = (card * 0.35f).dp),
                horizontalArrangement = Arrangement.spacedBy((card * 0.16f).dp)) {
                repeat(maxOf(s.times, 1)) { n -> Box(Modifier.size((card * 0.5f).dp).clip(CircleShape).background(if (n < s.count) Color(0xFFF0A020) else Color(0xFFE6D7B8))) }
            }
            val hint = (H * 0.5f).coerceIn(140f, 330f)
            MoveHint(s.key, Modifier.offset((W * 0.2f - hint / 2).dp, (H * 0.5f - hint / 2).dp).size(hint.dp)
                .shadow(16.dp, RoundedCornerShape((hint * 0.16f).dp)).clip(RoundedCornerShape((hint * 0.16f).dp)).background(Color(0xFFFFF7E0)))
            if (s.count > 0) {
                val badge = (H * 0.4f).coerceIn(110f, 250f)
                key(s.count) {
                    val pop = remember { Animatable(0.3f) }
                    LaunchedEffect(Unit) { pop.animateTo(1f, spring(0.55f)) }
                    Box(Modifier.offset((W * 0.8f - badge / 2).dp, (H * 0.46f - badge / 2).dp).size(badge.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                        .shadow(16.dp, CircleShape).clip(CircleShape).background(Color(0xFFFFD54A)), contentAlignment = Alignment.Center) {
                        Text("${s.count}", fontSize = (badge * (if (s.count >= 10) 0.5f else 0.62f) / 1.15f).sp, fontWeight = FontWeight.Black, color = Color(0xFF6B3A10))
                    }
                }
            }
        }
        is PlanStage.Question -> {
            val q = s.q
            val promptH = (H * 0.25f).coerceIn(74f, 180f)
            val promptW = minOf(promptH * shape(q.prompt), span * 0.72f)
            val room = maxOf(floor - top - promptH - 10, 90f)
            val across = maxOf(q.options.size, 1)
            val tile = maxOf(minOf(minOf(W * 0.20f, H * 0.38f).coerceIn(100f, 250f), room - 26, span / across - 14), 70f)
            val midY = top + promptH + 10 + room / 2
            Box(Modifier.offset((left + span / 2 - promptW / 2).dp, top.dp).size(promptW.dp, promptH.dp)
                .shadow(16.dp, RoundedCornerShape(minOf(28f, promptH * 0.28f).dp)).clip(RoundedCornerShape(minOf(28f, promptH * 0.28f).dp))
                .background(Color(0xFFFFF7E0)).padding((promptH * 0.1f).dp)) { Face(q.prompt) }
            q.options.forEachIndexed { n, option ->
                key("${player.round}-$n") {
                    val cx = left + span * (n * 2 + 1) / (across * 2)
                    Tile(q.faces[n], q.across, q.down, tile, n, player.answered == option, player.hint && option == q.right && player.answered == null,
                        player.shakes[option] ?: 0, Modifier.offset((cx - tile / 2).dp, (midY - tile / 2).dp)) { player.tap(option) }
                }
            }
        }
        is PlanStage.StoryPg -> {
            val areaTop = top + 56; val areaH = maxOf(floor - areaTop, 100f)
            val pw = minOf(span, areaH * 1.45f); val ph = pw / 1.45f
            val midX = left + span / 2; val midY = areaTop + areaH / 2
            val now = frameClock()
            val shape = RoundedCornerShape(26.dp)
            Box(Modifier.offset((midX - pw / 2).dp, (midY - ph / 2).dp).size(pw.dp, ph.dp).shadow(14.dp, shape).clip(shape).border(5.dp, Color.White.copy(alpha = 0.92f), shape)) {
                Canvas(Modifier.fillMaxSize()) { StoryArt.draw(this, s.page, maxOf(now - s.started, 0.0)) }
            }
            if (s.digit) {
                val badge = (ph * 0.3f).coerceIn(64f, 200f)
                Box(Modifier.offset((midX - pw / 2 + badge * 0.22f - badge / 2).dp, (midY - ph / 2 + badge * 0.22f - badge / 2).dp).size(badge.dp)
                    .shadow(16.dp, CircleShape).clip(CircleShape).background(PlanArt.color(s.total)).border(5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${s.total}", fontSize = (badge * 0.55f / 1.15f).sp, fontWeight = FontWeight.Black, color = Color.White)
                }
            }
        }
        else -> {}
    }
}

private fun shape(face: PlanFace): Float = when (face) {
    is PlanFace.Digit -> 1.15f
    is PlanFace.DigitAnd -> if (face.n >= 10) 2.5f else 2.0f
    is PlanFace.Group -> maxOf(PlanArt.columns(face.count).toFloat() / PlanArt.rows(face.count), 1.15f)
}

@Composable
private fun Face(face: PlanFace, across: Int = 1, down: Int = 1) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val fw = maxWidth.value; val fh = maxHeight.value
        when (face) {
            is PlanFace.Digit -> Digit(face.n, fh, fw)
            is PlanFace.DigitAnd -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((fh * 0.08f).dp)) {
                Digit(face.n, fh, fw * 0.52f)
                ObjectView(face.thing, Modifier.size((fh * 0.8f).dp))
            }
            is PlanFace.Group -> {
                val cols = PlanArt.columns(face.count); val rows = PlanArt.rows(face.count)
                val cell = minOf(fw / maxOf(cols, across), fh / maxOf(rows, down))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    for (r in 0 until rows) Row {
                        for (c in 0 until cols) {
                            val n = r * cols + c
                            if (n < face.count) ObjectView(face.thing, Modifier.size(cell.dp).padding((cell * 0.08f).dp), n)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Digit(d: Int, height: Float, width: Float) {
    val letters = "$d".length
    val size = minOf(height * 0.92f, width / (0.62f * letters))
    Text("$d", fontSize = (size / 1.15f).sp, fontWeight = FontWeight.Black, color = PlanArt.color(d), maxLines = 1)
}

/** Предмет: объёмная картинка obj_*.png, которая немного двигается по-своему. */
@Composable
private fun ObjectView(obj: String, modifier: Modifier, seed: Int = 0) {
    val phase = remember { (obj.hashCode() % 7 + seed * 1.3).toDouble() }
    val t = frameClock() + phase
    var dx = 0f; var dy = 0f; var angle = 0f; var sx = 1f; var sy = 1f; var bottom = false
    when (obj) {
        "ball" -> { val hop = abs(sin(t * 3.2)).toFloat(); dy = -0.10f * hop; val sq = maxOf(0f, 0.25f - hop) * 0.5f; sx = 1 + sq; sy = 1 - sq; bottom = true }
        "balloon" -> { dy = -0.05f * sin(t * 1.4).toFloat(); angle = 6 * sin(t * 1.1).toFloat(); bottom = true }
        "butterfly" -> { sx = 0.72f + 0.28f * abs(cos(t * 5.5)).toFloat(); dy = -0.04f * sin(t * 2.2).toFloat(); dx = 0.03f * sin(t * 1.3).toFloat() }
        "car" -> { dx = 0.06f * sin(t * 1.2).toFloat(); dy = -0.015f * abs(sin(t * 9)).toFloat(); angle = 1.5f * sin(t * 9).toFloat() }
        "cube" -> { angle = 7 * sin(t * 2.4).toFloat(); bottom = true }
        "duck" -> { angle = 8 * sin(t * 4).toFloat(); dy = -0.03f * abs(sin(t * 4)).toFloat(); bottom = true }
        "fish" -> { dx = 0.05f * sin(t * 1.5).toFloat(); dy = -0.03f * sin(t * 2.3).toFloat(); angle = 5 * sin(t * 3).toFloat(); sy = 1 + 0.04f * sin(t * 6).toFloat() }
        "flower" -> { angle = 6 * sin(t * 1.6).toFloat(); bottom = true }
        "apple" -> { val k = 1 + 0.04f * sin(t * 2.6).toFloat(); sx = k; sy = k; angle = 4 * sin(t * 1.3).toFloat(); bottom = true }
        else -> { val k = 1 + 0.08f * sin(t * 3).toFloat(); sx = k; sy = k; angle = 10 * sin(t * 1.2).toFloat() }
    }
    Box(modifier.graphicsLayer {
        transformOrigin = if (bottom) TransformOrigin(0.5f, 1f) else TransformOrigin.Center
        scaleX = sx; scaleY = sy; rotationZ = angle
        translationX = dx * size.width; translationY = dy * size.height
    }) { AssetImage("obj_${PlanObjects.key(obj)}.png", Modifier.fillMaxSize().padding(2.dp)) }
}

@Composable
private fun Tile(face: PlanFace, across: Int, down: Int, size: Float, order: Int, isRight: Boolean, isHint: Boolean, shakes: Int, modifier: Modifier, onTap: () -> Unit) {
    val appear = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { delay(order * 120L); appear.animateTo(1f, spring(0.6f)) }
    val grow by animateFloatAsState(if (isRight) 1.12f else 1f, label = "g")
    val shake = remember { Animatable(0f) }
    LaunchedEffect(shakes) { if (shakes > 0) { shake.snapTo(0f); shake.animateTo(1f, tween(500)) } }
    val ring by rememberInfiniteTransition(label = "ring").animateFloat(1f, 14f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "r")
    val shape = RoundedCornerShape(minOf(28f, size * 0.2f).dp)
    Box(
        modifier.size(size.dp).graphicsLayer {
            val k = appear.value * grow
            scaleX = k; scaleY = k
            alpha = ((appear.value - 0.3f) / 0.7f).coerceIn(0f, 1f)
            translationX = (10 * sin(shake.value * Math.PI * 6)).toFloat() * density
        }.shadow(14.dp, shape).clip(shape).background(Color(0xFFFFFDF6))
            .then(if (isRight) Modifier.border(8.dp, Color(0xFF6EE07A), shape) else if (isHint) Modifier.border(ring.dp, Color(0xE6FFD54A), shape) else Modifier)
            .clickable(onClick = onTap).padding((size * 0.1f).dp),
    ) { Face(face, across, down) }
}

/** Картинка-подсказка к движению: наш Мишка делает это движение и двигается так же. */
@Composable
private fun MoveHint(key: String, modifier: Modifier) {
    val t = frameClock()
    var dy = 0f; var angle = 0f; var sx = 1f; var sy = 1f
    when (key) {
        "jump" -> dy = -0.12f * abs(sin(t * 3.4)).toFloat()
        "squat" -> { val d = (0.5 - 0.5 * cos(t * 3)).toFloat(); sy = 1 - 0.14f * d; sx = 1 + 0.05f * d }
        "clap" -> {}
        "stomp" -> { angle = 7 * sin(t * 4).toFloat(); dy = -0.03f * abs(sin(t * 4)).toFloat() }
        "spin" -> { angle = 8 * sin(t * 3.2).toFloat(); dy = -0.03f * abs(sin(t * 3.2)).toFloat() }
        "stretch", "up" -> { val u = (0.5 - 0.5 * cos(t * 2.4)).toFloat(); sy = 1 + 0.07f * u; dy = -0.02f * u }
        "wave" -> angle = 5 * sin(t * 5).toFloat()
        "muscle" -> { val p = (0.5 - 0.5 * cos(t * 3.6)).toFloat(); sx = 1 + 0.06f * p; sy = 1 + 0.04f * p }
        else -> dy = -0.05f * abs(sin(t * 3)).toFloat()
    }
    val open = key == "clap" && (t % 0.533) < 0.27
    Box(modifier) {
        Box(Modifier.fillMaxSize().padding(12.dp).graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f)
            scaleX = sx; scaleY = sy; rotationZ = angle; translationY = dy * size.height
        }) { AssetImage(if (open) "move_clap_open.png" else "move_$key.png", Modifier.fillMaxSize()) }
    }
}

@Composable
private fun Breath(started: Double, size: Float, cx: Float, cy: Float) {
    val t = maxOf(frameClock() - started, 0.0)
    val wave = (0.5 - 0.5 * cos(t * 2 * Math.PI / 5)).toFloat()
    Box(Modifier.offset((cx - size / 2).dp, (cy - size / 2).dp).size(size.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0x409FD8FF)))
        Box(Modifier.size((size * (0.45f + 0.5f * wave)).dp).clip(CircleShape).background(Color(0x8C9FD8FF)))
        Text("🌬️", fontSize = (size * 0.18f).sp)
    }
}

@Composable
private fun TalkBadge(listening: Boolean, size: Float, cx: Float, cy: Float) {
    val t = frameClock()
    val wave = if (listening) ((t * 0.8) % 1.0).toFloat() else 0f
    Box(Modifier.offset((cx - size * 0.6f).dp, (cy - size * 0.6f).dp).size((size * 1.2f).dp), contentAlignment = Alignment.Center) {
        if (listening) Box(Modifier.size((size * (0.7f + 0.5f * wave)).dp).border(6.dp, Color(0xFFFF8FB1).copy(alpha = 1 - wave), CircleShape))
        Box(Modifier.size((size * 0.7f).dp).shadow(14.dp, CircleShape).clip(CircleShape).background(Color(0xFFFFF7E0)), contentAlignment = Alignment.Center) {
            Text(if (listening) "🎤" else "💬", fontSize = (size * 0.22f).sp)
        }
    }
}

@Composable
private fun TalePage(image: String, modifier: Modifier) {
    val drift = remember { Animatable(0f) }
    LaunchedEffect(image) { drift.animateTo(1f, tween(9000)) }
    val shape = RoundedCornerShape(22.dp)
    Box(modifier.shadow(16.dp, shape).clip(shape).border(5.dp, Color.White, shape)) {
        AssetImage(image, Modifier.fillMaxSize().graphicsLayer {
            val k = 1f + 0.09f * drift.value
            scaleX = k; scaleY = k
            translationX = size.width * (0.01f - 0.03f * drift.value)
        }, ContentScale.Crop)
    }
}

/** Мультик темы — во весь экран, чуть быстрее (×1.2). */
@SuppressLint("UnsafeOptInUsageError")
@Composable
private fun CartoonLayer(url: String, player: PlanPlayer) {
    val context = LocalContext.current
    val exo = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            playbackParameters = PlaybackParameters(1.2f)
            volume = Loudness.level
            prepare(); play()
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) player.cartoonEnded = true }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) { player.cartoonFailed = true }
            })
        }
    }
    DisposableEffect(url) { onDispose { exo.release() } }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) {}) {
        AndroidView({ PlayerView(it).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            this.player = exo
        } }, Modifier.fillMaxSize())
    }
}

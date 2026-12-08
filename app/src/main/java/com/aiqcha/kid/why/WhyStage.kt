package com.aiqcha.kid.why

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

// Сцена мультика «Почему?»: фон, наклейки-актёры и их движения — порт WhyStage.swift.
// Все движения считаются от времени: у актёра список начатых эффектов, вид каждый кадр спрашивает позу «на сейчас».

fun nowSeconds(): Double = System.nanoTime() / 1e9

object WhyMath {
    fun clamp(v: Double, lo: Double, hi: Double) = v.coerceIn(lo, hi)
    fun easeOut(u: Double) = 1 - (1 - u) * (1 - u)
    fun easeInOut(u: Double) = u * u * (3 - 2 * u)
    fun frames(u: Double, values: List<Double>): Double {
        if (values.size <= 1) return values.firstOrNull() ?: 0.0
        val v = clamp(u, 0.0, 1.0) * (values.size - 1)
        val i = min(v.toInt(), values.size - 2)
        val f = v - i
        return values[i] + (values[i + 1] - values[i]) * f
    }
    fun track(u: Double, points: List<Pair<Double, Double>>): Double {
        val first = points.first(); val last = points.last()
        if (u <= first.first) return first.second
        if (u >= last.first) return last.second
        for (i in 1 until points.size) {
            val a = points[i - 1]; val b = points[i]
            if (u <= b.first) {
                val span = b.first - a.first
                return if (span <= 0) b.second else a.second + (b.second - a.second) * (u - a.first) / span
            }
        }
        return last.second
    }
    fun seconds(value: Double?, fallback: Double) = clamp(if (value != null && value > 0) value else fallback, 0.25, 3.5)
    fun color(text: String?, fallback: Long): Color {
        var s = text?.trim()?.lowercase() ?: return Color(fallback or 0xFF000000)
        val named = mapOf("white" to 0xFFFFFF, "yellow" to 0xFFE14A, "orange" to 0xFF9A3C, "red" to 0xFF5A4A, "pink" to 0xFF8FB1,
            "blue" to 0x4AA3FF, "green" to 0x6EE07A, "purple" to 0xB07DFF, "gold" to 0xFFD84A)
        named[s]?.let { return Color(it.toLong() or 0xFF000000) }
        if (s.startsWith("#")) s = s.drop(1)
        if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
        val v = s.take(6).toLongOrNull(16)
        return if (s.length >= 6 && v != null) Color(v or 0xFF000000) else Color(fallback or 0xFF000000)
    }
}

enum class EffectKind { APPEAR, HIDE, MOVE, BOUNCE, SPIN, SHAKE, WAVE, PULSE, GROW, SWAP }

data class WhyEffect(
    val kind: EffectKind, val start: Double, val duration: Double, val fx: String = "pop",
    val from: Offset = Offset.Zero, val to: Offset = Offset.Zero, val arc: Boolean = false,
    val amount: Double = 0.0, val color: Color = Color.Transparent, val oldSticker: String? = null, val oldEmoji: String = "",
)

data class WhyPose(
    var x: Double, var y: Double, var scale: Double, var rotation: Double = 0.0, var dx: Double = 0.0, var dy: Double = 0.0,
    var opacity: Double, var glow: Color = Color.Transparent, var glowRadius: Double = 0.0, var sticker: String?, var emoji: String,
)

data class WhyStageActor(
    val id: String, var sticker: String?, var emoji: String, var x: Double, var y: Double, val size: Double,
    var visible: Boolean, var scale: Double = 1.0, val effects: MutableList<WhyEffect> = mutableListOf(),
) {
    fun pose(now: Double): WhyPose {
        val p = WhyPose(x, y, scale, opacity = if (visible) 1.0 else 0.0, sticker = sticker, emoji = emoji)
        for (e in effects) {
            val t = now - e.start
            if (t < 0 || t >= e.duration || e.duration <= 0) continue
            val u = t / e.duration
            when (e.kind) {
                EffectKind.APPEAR -> {
                    val q = WhyMath.easeOut(u)
                    when (e.fx) {
                        "fade" -> p.opacity *= q
                        "drop" -> {
                            p.dy += WhyMath.track(q, listOf(0.0 to -1.2, 0.8 to 0.08, 1.0 to 0.0))
                            p.opacity *= WhyMath.track(q, listOf(0.0 to 0.0, 0.8 to 1.0, 1.0 to 1.0))
                        }
                        "grow" -> p.scale *= 0.1 + 0.9 * q
                        else -> p.scale *= WhyMath.track(q, listOf(0.0 to 0.0, 0.6 to 1.25, 1.0 to 1.0))
                    }
                }
                EffectKind.HIDE -> p.opacity = 1 - u
                EffectKind.MOVE -> {
                    val q = WhyMath.easeInOut(u)
                    if (e.arc) {
                        val midX = (e.from.x + e.to.x) / 2.0
                        val midY = min(e.from.y, e.to.y) - 0.18
                        val cx = 2 * midX - (e.from.x + e.to.x) / 2.0
                        val cy = 2 * midY - (e.from.y + e.to.y) / 2.0
                        val a = (1 - q) * (1 - q); val b = 2 * q * (1 - q); val c = q * q
                        p.x = a * e.from.x + b * cx + c * e.to.x
                        p.y = a * e.from.y + b * cy + c * e.to.y
                    } else {
                        p.x = e.from.x + (e.to.x - e.from.x) * q
                        p.y = e.from.y + (e.to.y - e.from.y) * q
                    }
                }
                EffectKind.BOUNCE -> p.dy -= 0.28 * abs(sin(u * e.amount * Math.PI))
                EffectKind.SPIN -> p.rotation += e.amount * u
                EffectKind.SHAKE -> p.dx += WhyMath.frames(u, listOf(0.0, -10.0, 10.0, -8.0, 8.0, -4.0, 0.0)) / 100
                EffectKind.WAVE -> p.rotation += WhyMath.frames(u, listOf(0.0, -18.0, 14.0, -12.0, 8.0, 0.0))
                EffectKind.PULSE -> {
                    val phase = (u * 2) % 1.0
                    val k = if (phase < 0.5) phase * 2 else (1 - phase) * 2
                    p.scale *= 1 + 0.25 * k
                    p.glow = e.color
                    p.glowRadius = max(p.glowRadius, k)
                }
                EffectKind.GROW -> p.scale *= e.amount + (1 - e.amount) * u
                EffectKind.SWAP -> if (t < 0.25) {
                    p.scale *= 1 - t / 0.25
                    p.sticker = e.oldSticker
                    p.emoji = e.oldEmoji
                } else {
                    p.scale *= WhyMath.track((t - 0.25) / 0.45, listOf(0.0 to 0.0, 0.7 to 1.2, 1.0 to 1.0))
                }
            }
        }
        return p
    }
}

data class WhyStageArrow(val from: Offset, val to: Offset, val color: Color, val start: Double)
data class WhyStageDrop(val sticker: String?, val emoji: String, val x: Double, val y: Double, val start: Double, val duration: Double)

/** Состояние сцены мультика. */
class WhyStage(val bg: String, list: List<WhyActor>) {
    val actors = mutableStateListOf<WhyStageActor>()
    val arrows = mutableStateListOf<WhyStageArrow>()
    val drops = mutableStateListOf<WhyStageDrop>()

    init {
        for (a in list.take(8)) {
            val id = a.id ?: continue
            if (id.isEmpty() || actors.any { it.id == id }) continue
            val sticker = WhyStickers.name(a.sticker)
            WhyStickers.load(sticker)
            actors += WhyStageActor(id, sticker, emoji(a.emoji), a.x ?: 0.5, a.y ?: 0.5, WhyMath.clamp(a.size ?: 0.24, 0.1, 0.42), a.visible ?: false)
        }
    }

    /** Запускает действия шага (все сразу, не больше шести). Возвращает, сколько секунд они идут. */
    fun run(actions: List<WhyAction>): Double {
        val now = nowSeconds()
        for (a in actors) a.effects.removeAll { now - it.start >= it.duration }
        drops.removeAll { now - it.start >= it.duration }
        var longest = 0.0
        for (o in actions.take(6)) longest = max(longest, start(o, now))
        // список изменился внутри элементов: пересобираем, чтобы вид узнал
        val copy = actors.toList(); actors.clear(); actors.addAll(copy)
        return longest
    }

    private fun start(o: WhyAction, now: Double): Double {
        val name = o.a ?: ""
        if (name == "rain") return rain(o, now)
        if (name == "arrow") return arrow(o, now)
        val actor = actors.firstOrNull { it.id == o.id } ?: return 0.0
        val effect = when (name) {
            "appear" -> { actor.visible = true; WhyEffect(EffectKind.APPEAR, now, 0.65, fx = o.fx ?: "pop") }
            "hide" -> { if (!actor.visible) return 0.0; actor.visible = false; WhyEffect(EffectKind.HIDE, now, 0.45) }
            "move" -> {
                var to = Offset(actor.x.toFloat(), actor.y.toFloat())
                o.toPoint?.let { if (it.size >= 2) to = Offset(it[0].toFloat(), it[1].toFloat()) }
                val e = WhyEffect(EffectKind.MOVE, now, WhyMath.seconds(o.dur, 1.4), from = Offset(actor.x.toFloat(), actor.y.toFloat()), to = to, arc = o.path == "arc")
                actor.x = to.x.toDouble(); actor.y = to.y.toDouble()
                e
            }
            "bounce" -> { val n = WhyMath.clamp(Math.round(o.n ?: 2.0).toDouble(), 1.0, 5.0); WhyEffect(EffectKind.BOUNCE, now, 0.42 * n, amount = n) }
            "spin" -> WhyEffect(EffectKind.SPIN, now, WhyMath.seconds(o.dur, 1.2), amount = 360 * WhyMath.clamp(o.n ?: 1.0, 0.25, 4.0))
            "shake" -> WhyEffect(EffectKind.SHAKE, now, 0.6)
            "wave" -> WhyEffect(EffectKind.WAVE, now, 0.9)
            "pulse" -> WhyEffect(EffectKind.PULSE, now, 1.8, color = WhyMath.color(o.color, 0xFFE680))
            "grow" -> {
                val target = WhyMath.clamp(o.scale ?: 1.5, 0.3, 3.0)
                val e = WhyEffect(EffectKind.GROW, now, WhyMath.seconds(o.dur, 1.0), amount = actor.scale / target)
                actor.scale = target
                e
            }
            "swap" -> {
                val e = WhyEffect(EffectKind.SWAP, now, 0.7, oldSticker = actor.sticker, oldEmoji = actor.emoji)
                if (o.sticker != null || o.emoji != null) {
                    val sticker = WhyStickers.name(o.sticker)
                    WhyStickers.load(sticker)
                    actor.sticker = sticker
                    actor.emoji = emoji(o.emoji)
                }
                e
            }
            else -> return 0.0
        }
        actor.effects += effect
        return effect.duration
    }

    private fun rain(o: WhyAction, now: Double): Double {
        val area = o.area?.takeIf { it.size >= 4 } ?: listOf(0.1, 0.05, 0.9, 0.2)
        val count = WhyMath.clamp(Math.round(o.n ?: 16.0).toDouble(), 1.0, 40.0).toInt()
        val d = WhyMath.seconds(o.dur, 2.4)
        var sticker: String? = "drop"
        var em = "✨"
        if (o.sticker != null || o.emoji != null) { sticker = WhyStickers.name(o.sticker); em = emoji(o.emoji) }
        WhyStickers.load(sticker)
        var longest = 0.0
        repeat(count) {
            val delay = Random.nextDouble() * d * 0.5
            val length = d * (0.6 + Random.nextDouble() * 0.4)
            val x = area[0] + Random.nextDouble() * (area[2] - area[0])
            val y = area[1] + Random.nextDouble() * (area[3] - area[1])
            drops += WhyStageDrop(sticker, em, x, y, now + delay, length)
            longest = max(longest, delay + length)
        }
        return longest
    }

    private fun arrow(o: WhyAction, now: Double): Double {
        val a = actors.firstOrNull { it.id == o.from } ?: return 0.0
        val b = actors.firstOrNull { it.id == o.toID } ?: return 0.0
        arrows += WhyStageArrow(Offset(a.x.toFloat(), a.y.toFloat()), Offset(b.x.toFloat(), b.y.toFloat()), WhyMath.color(o.color, 0xFFF6A8), now)
        return 0.9
    }

    companion object {
        fun emoji(text: String?): String {
            val t = (text ?: "").trim()
            return if (t.isEmpty()) "✨" else t.take(4)
        }

        fun preload(actions: List<WhyAction>) {
            for (o in actions.take(6)) {
                if (o.a == "swap") WhyStickers.load(o.sticker)
                if (o.a == "rain") WhyStickers.load(o.sticker ?: if (o.emoji == null) "drop" else null)
            }
        }
    }
}

/** Время для анимаций: секунды, обновляются каждый кадр. */
@Composable
fun frameClock(): Double {
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { now = System.nanoTime() } }
    return now / 1e9
}

@Composable
fun WhyStageView(stage: WhyStage, modifier: Modifier = Modifier) {
    val now = frameClock()
    val shape = RoundedCornerShape(26.dp)
    BoxWithConstraints(modifier.shadow(14.dp, shape).clip(shape).background(backdrop(stage.bg)).border(4.dp, Color.White.copy(alpha = 0.18f), shape)) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        Canvas(Modifier.fillMaxSize()) {
            for (arrow in stage.arrows) {
                val progress = ((now - arrow.start) / 0.9).coerceIn(0.0, 1.0).toFloat()
                val path = arrowPath(arrow, size.width, size.height)
                val measure = PathMeasure().apply { setPath(path, false) }
                val part = Path()
                measure.getSegment(0f, measure.length * progress, part, true)
                drawPath(part, arrow.color, style = Stroke(max(5f, size.height * 0.012f), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        for (actor in stage.actors) {
            val pose = actor.pose(now)
            val height = (actor.size * h).toFloat()
            Picture(pose.sticker, pose.emoji, height, Modifier
                .offset(with(density) { (pose.x * w - height / 2).toFloat().toDp() }, with(density) { (pose.y * h - height / 2).toFloat().toDp() })
                .graphicsLayer {
                    scaleX = max(pose.scale, 0.001).toFloat(); scaleY = scaleX
                    rotationZ = pose.rotation.toFloat()
                    translationX = (pose.dx * height).toFloat(); translationY = (pose.dy * height).toFloat()
                    alpha = pose.opacity.coerceIn(0.0, 1.0).toFloat()
                })
        }
        for (drop in stage.drops) {
            val t = now - drop.start
            val on = t >= 0 && t < drop.duration && drop.duration > 0
            val u = if (on) t / drop.duration else 0.0
            val fall = u * u * (1 - drop.y) * h
            val a = if (!on) 0.0 else if (u < 0.1) u / 0.1 else 1 - 0.1 * (u - 0.1) / 0.9
            val height = h * 0.08f
            Picture(drop.sticker, drop.emoji, height, Modifier
                .offset(with(density) { (drop.x * w - height / 2).toFloat().toDp() }, with(density) { (drop.y * h + fall - height / 2).toFloat().toDp() })
                .graphicsLayer { alpha = a.toFloat() })
        }
    }
}

@Composable
private fun Picture(sticker: String?, emoji: String, heightPx: Float, modifier: Modifier) {
    val density = LocalDensity.current
    val side = with(density) { heightPx.toDp() }
    if (sticker != null) {
        val bmp = WhyStickers.images[sticker] ?: return
        Image(bmp.asImageBitmap(), null, modifier.size(side))
    } else {
        Box(modifier.size(side)) {
            Text(emoji, fontSize = with(density) { (heightPx * 0.7f).toSp() })
        }
    }
}

private fun backdrop(bg: String): Brush {
    fun c(hex: Long) = Color(hex or 0xFF000000)
    return when (bg) {
        "space" -> Brush.radialGradient(0f to c(0x2B2F7A), 0.7f to c(0x05061A), 1f to c(0x05061A))
        "night" -> Brush.verticalGradient(listOf(c(0x0B1440), c(0x24306B)))
        "sea" -> Brush.verticalGradient(0f to c(0x9FE3FF), 0.32f to c(0x9FE3FF), 0.32f to c(0x2A8FD6), 1f to c(0x0A3D7A))
        "forest" -> Brush.verticalGradient(0f to c(0xBFE9FF), 0.6f to c(0xE5F7D9), 0.6f to c(0x5FB85A), 1f to c(0x5FB85A))
        "room" -> Brush.verticalGradient(0f to c(0xFFE7C7), 0.72f to c(0xFFD2A1), 0.72f to c(0xC98B55), 1f to c(0xC98B55))
        "sunset" -> Brush.verticalGradient(0f to c(0xFF9A6B), 0.65f to c(0xFFCF8A), 0.65f to c(0x7FC46A), 1f to c(0x7FC46A))
        "white" -> Brush.verticalGradient(listOf(c(0xFFFFFF), c(0xEEF3FF)))
        else -> Brush.verticalGradient(0f to c(0x8FD3FF), 0.7f to c(0xD9F2FF), 0.7f to c(0x9BE37B), 1f to c(0x9BE37B))
    }
}

private fun arrowPath(arrow: WhyStageArrow, w: Float, h: Float): Path {
    val path = Path()
    val x1 = arrow.from.x * w; val y1 = arrow.from.y * h
    val x2 = arrow.to.x * w; val y2 = arrow.to.y * h
    val dx = x2 - x1; val dy = y2 - y1
    val length = hypot(dx, dy)
    if (length <= 1) return path
    val ux = dx / length; val uy = dy / length
    val pad = min(h * 0.11f, length * 0.3f)
    val head = max(16f, h * 0.055f); val wing = head * 0.64f
    val sx = x1 + ux * pad; val sy = y1 + uy * pad
    val ex = x2 - ux * pad; val ey = y2 - uy * pad
    path.moveTo(sx, sy); path.lineTo(ex, ey)
    path.moveTo(ex - ux * head - uy * wing, ey - uy * head + ux * wing)
    path.lineTo(ex, ey)
    path.lineTo(ex - ux * head + uy * wing, ey - uy * head - ux * wing)
    return path
}

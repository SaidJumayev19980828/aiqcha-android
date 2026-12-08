package com.aiqcha.kid.why

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Рисует страницу сказки кодом в одном стиле — порт StoryArt.swift. Всё в долях размера страницы;
 * t — секунды с момента, как страница открылась. Каждая картинка — одна функция.
 */
object StoryArt {

    // MARK: Цвета

    data class Tint(val r: Double, val g: Double, val b: Double) {
        val color: Color get() = Color(r.toFloat(), g.toFloat(), b.toFloat())
        fun mix(o: Tint, k: Double) = Tint(mix(r, o.r, k), mix(g, o.g, k), mix(b, o.b, k))
        val light: Tint get() = mix(Tint(1.0, 1.0, 1.0), 0.4)
        val deep: Tint get() = mix(Tint(0.0, 0.0, 0.0), 0.22)
    }

    val palette = mapOf(
        "white" to Tint(1.0, 1.0, 1.0), "lightgrey" to Tint(0.82, 0.86, 0.92), "grey" to Tint(0.56, 0.6, 0.68),
        "darkgrey" to Tint(0.36, 0.4, 0.48), "black" to Tint(0.25, 0.17, 0.12),
        "red" to Tint(0.95, 0.3, 0.28), "orange" to Tint(1.0, 0.6, 0.2), "yellow" to Tint(1.0, 0.8, 0.25), "gold" to Tint(1.0, 0.78, 0.2),
        "green" to Tint(0.36, 0.72, 0.34), "darkgreen" to Tint(0.2, 0.62, 0.25),
        "lightblue" to Tint(0.62, 0.86, 1.0), "blue" to Tint(0.3, 0.66, 0.98), "navy" to Tint(0.16, 0.24, 0.55),
        "purple" to Tint(0.62, 0.45, 0.9), "pink" to Tint(1.0, 0.45, 0.6), "brown" to Tint(0.55, 0.36, 0.2),
        "cream" to Tint(1.0, 0.93, 0.8), "skin" to Tint(1.0, 0.84, 0.68),
    )

    fun tint(name: String?): Tint? {
        val raw = name?.lowercase() ?: return null
        palette[raw]?.let { return it }
        if (!raw.startsWith("#") || raw.length != 7) return null
        val v = raw.drop(1).toIntOrNull(16) ?: return null
        return Tint(((v shr 16) and 255) / 255.0, ((v shr 8) and 255) / 255.0, (v and 255) / 255.0)
    }

    fun named(name: String) = palette[name] ?: Tint(1.0, 1.0, 1.0)

    val dark = Color(0.25f, 0.17f, 0.12f)
    val water = Color(0.30f, 0.66f, 0.98f)

    fun rgb(r: Double, g: Double, b: Double) = Color(r.toFloat(), g.toFloat(), b.toFloat())

    // MARK: Небо, земля, список картинок

    val skies = mapOf(
        "day" to (Tint(0.45, 0.78, 1.0) to Tint(0.84, 0.95, 1.0)),
        "high" to (Tint(0.22, 0.45, 0.85) to Tint(0.62, 0.84, 1.0)),
        "grey" to (Tint(0.42, 0.52, 0.68) to Tint(0.74, 0.82, 0.9)),
        "night" to (Tint(0.05, 0.08, 0.26) to Tint(0.2, 0.26, 0.52)),
        "space" to (Tint(0.02, 0.02, 0.1) to Tint(0.1, 0.08, 0.26)),
        "sunset" to (Tint(0.98, 0.58, 0.4) to Tint(1.0, 0.86, 0.6)),
        "underwater" to (Tint(0.3, 0.74, 0.92) to Tint(0.05, 0.32, 0.62)),
        "room" to (Tint(1.0, 0.94, 0.82) to Tint(0.99, 0.87, 0.72)),
    )

    val grounds = setOf("grass", "none", "sand", "snow", "sea", "floor")

    val defaultSize = mapOf(
        "sun" to 0.26, "moon" to 0.22, "star" to 0.1, "stars" to 0.03, "sparkle" to 0.08, "sparkles" to 0.024,
        "cloud" to 0.32, "rain" to 0.4, "drop" to 0.1, "puddle" to 0.1, "steam" to 0.2, "gather" to 0.022,
        "snow" to 0.03, "snowflake" to 0.16, "rainbow" to 0.6, "beams" to 0.2, "flower" to 0.3, "tree" to 0.5,
        "grass" to 0.06, "leaf" to 0.1, "mountain" to 0.5, "bird" to 0.1, "bee" to 0.08, "wind" to 0.12,
        "river" to 0.2, "water" to 0.015, "bubbles" to 0.04, "fish" to 0.2, "seaweed" to 0.3, "house" to 0.36,
        "bed" to 0.26, "zzz" to 0.14, "kettle" to 0.28, "lamp" to 0.3, "fire" to 0.32, "child" to 0.34,
        "face" to 0.4, "earth" to 0.5, "arrow" to 0.08, "heart" to 0.14, "warm" to 0.5, "cold" to 0.5,
    )

    val kinds: Set<String> = defaultSize.keys
    private val backdrop = setOf("stars", "rainbow", "mountain")
    private val fading = setOf("rain", "rainbow", "beams", "stars", "sparkles", "snow", "steam", "gather",
        "bubbles", "wind", "water", "river", "warm", "cold", "zzz", "arrow")
    private val pointed = setOf("beams", "arrow", "earth")

    /** Холст: рисует с общей прозрачностью; moved — сдвиг/поворот/отражение для вложенного рисунка. */
    class Ctx(val ds: DrawScope, val alpha: Float = 1f) {
        fun fill(p: Path, c: Color) = ds.drawPath(p, c, alpha = alpha)
        fun fill(p: Path, b: Brush) = ds.drawPath(p, b, alpha = alpha)
        fun stroke(p: Path, c: Color, w: Float) =
            ds.drawPath(p, c, alpha = alpha, style = Stroke(width = max(w, 1.5f), cap = StrokeCap.Round, join = StrokeJoin.Round))
        fun line(p: Path, c: Color, w: Float) =
            ds.drawPath(p, c, alpha = alpha, style = Stroke(width = max(w, 1f)))
        fun faded(a: Float) = Ctx(ds, alpha * a)
        fun moved(dx: Float, dy: Float, turn: Double = 0.0, sx: Float = 1f, body: (Ctx) -> Unit) {
            ds.withTransform({
                translate(dx, dy)
                if (turn != 0.0) rotate(Math.toDegrees(turn).toFloat(), Offset.Zero)
                if (sx != 1f) scale(sx, 1f, Offset.Zero)
            }) { body(Ctx(this, alpha)) }
        }
    }

    class P(val item: StoryItem, val page: Size, val local: Double, val scale: Double, val tint: Tint?) {
        fun color(fallback: String) = (tint ?: named(fallback)).color
        fun shade(fallback: String) = tint ?: named(fallback)
        fun wide(fallback: Double) = page.width * ((item.w ?: fallback) * scale).toFloat()
        fun tall(fallback: Double) = page.height * ((item.h ?: fallback) * scale).toFloat()
        fun count(fallback: Int) = (item.count ?: fallback).coerceIn(1, StoryLimits.PARTICLES)
        val on: Boolean get() = item.on ?: false
        fun target(fallback: Offset): Offset {
            val to = item.to ?: return fallback
            return if (to.size >= 2) Offset(page.width * to[0].toFloat(), page.height * to[1].toFloat()) else fallback
        }
    }

    // MARK: Страница

    fun draw(ds: DrawScope, page: StoryPage, t: Double) {
        val size = ds.size
        if (size.width <= 4 || size.height <= 4 || !t.isFinite()) return
        val ctx = Ctx(ds)
        backSky(ctx, size, page.sky, page.skyTo, t)
        val items = page.items.take(StoryLimits.ITEMS)
        for (it in items) if (it.kind in backdrop) item(ctx, size, it, t)
        backGround(ctx, size, page.ground, t)
        for (it in items) if (it.kind !in backdrop) item(ctx, size, it, t)
    }

    fun picture(ds: DrawScope, picture: StoryPicture, t: Double) {
        val size = ds.size
        if (size.width <= 4 || size.height <= 4 || !t.isFinite()) return
        val ctx = Ctx(ds)
        picture.sky?.let { backSky(ctx, size, it, null, t) }
        for (it in picture.items.take(StoryLimits.PICTURE_ITEMS)) item(ctx, size, it, t)
    }

    private fun item(ctx: Ctx, size: Size, it: StoryItem, t: Double) {
        val local = t - it.at
        if (local < 0) return
        val fades = it.kind in fading
        var k = 1.0
        val g = it.grow
        if (g != null && g > 0.01) k = ease(local / g)
        else if (it.kind == "rain") k = min(local / 1.5, 1.0)
        else if (it.at > 0.01) k = ease(local / 0.4)
        val grows = !fades && it.grow != null
        val scale = if (grows) mix(it.growFrom ?: 0.0, 1.0, k) else 1.0
        val alpha = if (grows) 1.0 else k
        if (alpha <= 0.01 || scale <= 0.005) return

        var shade = tint(it.color)
        val end = tint(it.colorTo)
        if (end != null) shade = (shade ?: Tint(1.0, 1.0, 1.0)).mix(end, ease(local / max(it.grow ?: 4.0, 0.1)))
        var x = it.x
        var y = it.y
        val to = it.to
        if (to != null && to.size >= 2 && it.kind !in pointed) {
            val m = ease(local / max(it.dur ?: 4.0, 0.1))
            x = mix(x, to[0], m); y = mix(y, to[1], m)
        }
        val c = Offset(size.width * x.toFloat(), size.height * y.toFloat())
        val base = it.size ?: defaultSize[it.kind] ?: 0.2
        val s = size.height * (base * scale).coerceIn(0.002, 3.0).toFloat()
        val p = P(it, size, local, scale, shade)
        val tt = t + it.phase
        val layer = ctx.faded(alpha.toFloat())
        when (it.kind) {
            "sun" -> sun(layer, c, s, tt, p)
            "moon" -> moon(layer, c, s, tt, p)
            "star" -> star(layer, c, s, tt, p)
            "stars" -> stars(layer, c, s, tt, p)
            "sparkle" -> sparkle(layer, c, s, tt, p)
            "sparkles" -> sparkles(layer, c, s, tt, p)
            "cloud" -> cloud(layer, c, s, tt, p)
            "rain" -> rain(layer, c, s, tt, p)
            "drop" -> drop(layer, c, s, tt, p)
            "puddle" -> puddle(layer, c, s, tt, p)
            "steam" -> steamLines(layer, c, p.tall(0.5), p.wide(0.3), p.count(6), tt)
            "gather" -> gather(layer, c, s, tt, p)
            "snow" -> snow(layer, c, s, tt, p)
            "snowflake" -> snowflake(layer, c, s, tt, p)
            "rainbow" -> rainbow(layer, c, s, tt)
            "beams" -> beams(layer, c, tt, p)
            "flower" -> flower(layer, c, s, tt, p)
            "tree" -> tree(layer, c, s, tt, p)
            "grass" -> grass(layer, c, s, tt, p)
            "leaf" -> leaf(layer, c, s, tt, p)
            "mountain" -> mountain(layer, c, s, tt, p)
            "bird" -> bird(layer, c, s, tt, p)
            "bee" -> bee(layer, c, s, tt, p)
            "wind" -> wind(layer, c, s, tt, p)
            "river" -> river(layer, c, s, tt, p)
            "water" -> waterLine(layer, c, s, tt, p)
            "bubbles" -> bubbles(layer, c, s, tt, p)
            "fish" -> fish(layer, c, s, tt, p)
            "seaweed" -> seaweed(layer, c, s, tt, p)
            "house" -> house(layer, c, s, tt, p)
            "bed" -> bed(layer, c, s, tt, p)
            "zzz" -> zzz(layer, c, s, tt, p)
            "kettle" -> kettle(layer, c, s, tt, p)
            "lamp" -> lamp(layer, c, s, tt, p)
            "fire" -> fire(layer, c, s, tt)
            "child" -> child(layer, c, s, tt, p)
            "face" -> kidHead(layer, Offset(c.x, c.y + sn(tt * 1.4) * s * 0.015f), s / 2, tt, p.item.mood)
            "earth" -> earth(layer, c, s, tt, p)
            "arrow" -> arrow(layer, c, s, tt, p)
            "heart" -> heart(layer, c, s, tt, p)
            "warm" -> warm(layer, c, s, tt, p)
            "cold" -> cold(layer, c, s, tt, p)
        }
    }

    // MARK: Помощники

    fun rnd(n: Double): Double { val v = sin(n * 12.9898) * 43758.5453; return v - floor(v) }
    fun ease(k: Double): Double { val x = k.coerceIn(0.0, 1.0); return x * x * (3 - 2 * x) }
    fun mix(a: Double, b: Double, k: Double) = a + (b - a) * k.coerceIn(0.0, 1.0)
    private fun sn(v: Double) = sin(v).toFloat()
    private fun cs(v: Double) = cos(v).toFloat()
    private fun loop(v: Double): Double { val k = v % 1.0; return if (k < 0) k + 1 else k }
    private fun pt(x: Float, y: Float) = Offset(x, y)
    private const val PI = Math.PI

    private fun disc(c: Offset, r: Float) = Path().apply { addOval(Rect(c.x - r, c.y - r, c.x + r, c.y + r)) }
    private fun oval(c: Offset, rx: Float, ry: Float) = Path().apply { addOval(Rect(c.x - rx, c.y - ry, c.x + rx, c.y + ry)) }
    private fun box(x: Float, y: Float, w: Float, h: Float, corner: Float = 0f) = Path().apply {
        val r = Rect(x, y, x + max(w, 0f), y + max(h, 0f))
        if (corner > 0) {
            val cr = min(corner, min(r.width, r.height) / 2)
            addRoundRect(RoundRect(r, CornerRadius(cr, cr)))
        } else addRect(r)
    }
    private fun line(a: Offset, b: Offset) = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y) }
    private fun poly(points: List<Offset>) = Path().apply {
        val first = points.firstOrNull() ?: return@apply
        moveTo(first.x, first.y)
        for (q in points.drop(1)) lineTo(q.x, q.y)
        close()
    }
    private fun curve(a: Offset, b: Offset, control: Offset) = Path().apply {
        moveTo(a.x, a.y); quadraticTo(control.x, control.y, b.x, b.y)
    }
    private fun Path.quad(to: Offset, control: Offset) = quadraticTo(control.x, control.y, to.x, to.y)
    private fun Path.move(p: Offset) = moveTo(p.x, p.y)
    private fun Path.lineTo(p: Offset) = lineTo(p.x, p.y)
    /** Дуга по кругу от угла from до угла to (градусы, по часовой стрелке на экране). */
    private fun Path.arc(c: Offset, r: Float, from: Float, to: Float, newPart: Boolean = false) =
        arcTo(Rect(c.x - r, c.y - r, c.x + r, c.y + r), from, to - from, newPart)

    private fun vertical(top: Color, bottom: Color, y0: Float, y1: Float) =
        Brush.verticalGradient(listOf(top, bottom), startY = y0, endY = y1)

    private fun radial(inner: Color, outer: Color, center: Offset, start: Float, end: Float): Brush {
        val e = max(end, 0.01f)
        return Brush.radialGradient(0f to inner, (start / e).coerceIn(0f, 0.99f) to inner, 1f to outer, center = center, radius = e)
    }

    private fun glow(ctx: Ctx, c: Offset, r: Float, color: Color, alpha: Double) {
        ctx.fill(disc(c, r), radial(color.copy(alpha = alpha.toFloat().coerceIn(0f, 1f)), color.copy(alpha = 0f), c, r * 0.2f, r))
    }

    private fun starPath(c: Offset, r: Float, points: Int, inner: Float, turn: Double): Path {
        val list = (0 until points * 2).map { i ->
            val a = turn + i * PI / points - PI / 2
            val rr = if (i % 2 == 0) r else r * inner
            pt(c.x + cs(a) * rr, c.y + sn(a) * rr)
        }
        return poly(list)
    }

    private fun twinkle(ctx: Ctx, c: Offset, r: Float, color: Color) {
        val p = Path().apply { moveTo(c.x - r, c.y); lineTo(c.x + r, c.y); moveTo(c.x, c.y - r); lineTo(c.x, c.y + r) }
        ctx.stroke(p, color, 1.5f)
    }

    private fun steamLines(ctx: Ctx, base: Offset, height: Float, width: Float, count: Int, t: Double) {
        for (i in 0 until count) {
            val k = loop(t * 0.22 + i.toDouble() / count)
            val x = base.x + (rnd(i + 1.0) - 0.5).toFloat() * width
            val y = base.y - k.toFloat() * height
            val seg = height * 0.07f
            val sway = width * 0.06f
            val p = Path().apply { moveTo(x, y) }
            for (j in 0 until 4) {
                val dir = if (j % 2 == 0) 1f else -1f
                val y0 = y - j * seg
                p.quad(pt(x, y0 - seg), pt(x + dir * sway, y0 - seg / 2))
            }
            ctx.stroke(p, Color.White.copy(alpha = (0.85 * sin(k * PI)).toFloat().coerceIn(0f, 1f)), max(width * 0.03f, 2f))
        }
    }

    /** Лицо: глаза моргают, щёчки, улыбка. mood: happy, sleepy, sad, wow. */
    private fun face(ctx: Ctx, c: Offset, r: Float, t: Double, mood: String?) {
        val sleepy = mood == "sleepy"
        val blink = loop(t / 3.6) > 0.958
        val eye = if (blink) r * 0.03f else r * 0.13f
        for (side in listOf(-1f, 1f)) {
            val e = Offset(c.x + side * r * 0.34f, c.y - r * 0.08f)
            if (sleepy) {
                ctx.stroke(curve(pt(e.x - r * 0.12f, e.y), pt(e.x + r * 0.12f, e.y), pt(e.x, e.y + r * 0.14f)), dark, r * 0.06f)
            } else {
                ctx.fill(Path().apply { addOval(Rect(e.x - r * 0.1f, e.y - eye, e.x + r * 0.1f, e.y + eye)) }, dark)
            }
            val cx = e.x + side * r * 0.14f - r * 0.12f
            ctx.fill(Path().apply { addOval(Rect(cx, e.y + r * 0.18f, cx + r * 0.24f, e.y + r * 0.33f)) }, Color(1f, 0.5f, 0.5f, 0.45f))
        }
        val left = pt(c.x - r * 0.24f, c.y + r * 0.2f)
        val right = pt(c.x + r * 0.24f, c.y + r * 0.2f)
        when (mood) {
            "wow" -> ctx.fill(oval(pt(c.x, c.y + r * 0.34f), r * 0.11f, r * 0.14f), dark)
            "sad" -> ctx.stroke(curve(pt(left.x, left.y + r * 0.16f), pt(right.x, right.y + r * 0.16f), pt(c.x, c.y + r * 0.14f)), dark, r * 0.07f)
            else -> {
                val depth = if (sleepy) 0.34f else 0.5f
                ctx.stroke(curve(left, right, pt(c.x, c.y + r * depth)), dark, r * 0.07f)
            }
        }
    }

    // MARK: Небо и земля

    private fun backSky(ctx: Ctx, size: Size, name: String, to: String?, t: Double) {
        var pair = skies[name] ?: (Tint(0.45, 0.78, 1.0) to Tint(0.84, 0.95, 1.0))
        val end = to?.let { skies[it] }
        if (end != null) {
            val k = ease(t / 4)
            pair = pair.first.mix(end.first, k) to pair.second.mix(end.second, k)
        }
        ctx.fill(Path().apply { addRect(Rect(0f, 0f, size.width, size.height)) }, vertical(pair.first.color, pair.second.color, 0f, size.height))
        if (name != "underwater") return
        val w = size.width; val h = size.height
        for (i in 0 until 4) {
            val x = w * (0.12f + 0.24f * i) + sn(t * 0.5 + i * 1.7) * w * 0.03f
            val ray = poly(listOf(pt(x, 0f), pt(x + w * 0.07f, 0f), pt(x + w * 0.2f, h), pt(x + w * 0.04f, h)))
            ctx.fill(ray, vertical(Color.White.copy(alpha = (0.16 + 0.06 * sin(t * 0.9 + i)).toFloat()), Color.White.copy(alpha = 0f), 0f, h * 0.9f))
        }
    }

    private fun backGround(ctx: Ctx, size: Size, name: String, t: Double) {
        val w = size.width; val h = size.height
        val hill = Path().apply {
            moveTo(0f, h * 0.78f); quadraticTo(w * 0.5f, h * 0.68f, w, h * 0.8f); lineTo(w, h); lineTo(0f, h); close()
        }
        when (name) {
            "grass" -> ctx.fill(hill, vertical(rgb(0.58, 0.86, 0.42), rgb(0.36, 0.7, 0.33), h * 0.7f, h))
            "sand" -> ctx.fill(hill, vertical(rgb(0.99, 0.9, 0.62), rgb(0.9, 0.74, 0.44), h * 0.7f, h))
            "snow" -> ctx.fill(hill, vertical(Color.White, rgb(0.8, 0.89, 1.0), h * 0.7f, h))
            "floor" -> {
                ctx.fill(box(0f, h * 0.8f, w, h * 0.2f), vertical(rgb(0.86, 0.66, 0.43), rgb(0.7, 0.5, 0.3), h * 0.8f, h))
                ctx.fill(box(0f, h * 0.785f, w, h * 0.025f), Color.White.copy(alpha = 0.9f))
            }
            "sea" -> for (layer in 0 until 2) {
                val top = h * (0.74f + 0.07f * layer)
                val wave = Path().apply { moveTo(0f, h) }
                for (i in 0..24) {
                    val x = w * i / 24f
                    val swing = t * (1.4 + 0.5 * layer) + i * 0.8 + layer * 2
                    wave.lineTo(x, top + sn(swing) * h * 0.012f)
                }
                wave.lineTo(w, h); wave.close()
                val colors = if (layer == 0) rgb(0.4, 0.74, 1.0) to rgb(0.2, 0.5, 0.9) else rgb(0.28, 0.6, 0.96) to rgb(0.12, 0.4, 0.82)
                ctx.fill(wave, vertical(colors.first, colors.second, top, h))
            }
        }
    }

    // MARK: Небо

    private fun sun(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2
        val gold = rgb(1.0, 0.78, 0.2)
        val halo = rgb(1.0, 0.92, 0.5)
        ctx.fill(disc(c, r * 2.4f), radial(halo.copy(alpha = 0.55f), halo.copy(alpha = 0f), c, r * 0.8f, r * 2.4f))
        for (i in 0 until 12) {
            ctx.moved(c.x, c.y, t * 0.35 + i * PI / 6) { ray ->
                val len = r * (1.5f + 0.14f * sn(t * 2.2 + i * 1.7))
                ray.fill(poly(listOf(pt(-r * 0.15f, -r * 1.04f), pt(0f, -len), pt(r * 0.15f, -r * 1.04f))), gold)
            }
        }
        ctx.fill(disc(c, r), radial(rgb(1.0, 0.94, 0.5), rgb(1.0, 0.76, 0.16), Offset(c.x - r * 0.3f, c.y - r * 0.3f), 0f, r * 1.3f))
        face(ctx, c, r, t, p.item.mood)
    }

    private fun moon(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2
        glow(ctx, c, r * 2.3f, rgb(1.0, 0.96, 0.75), 0.4 + 0.1 * sin(t * 1.5))
        ctx.fill(disc(c, r), radial(rgb(1.0, 0.99, 0.86), rgb(0.95, 0.86, 0.56), pt(c.x - r * 0.3f, c.y - r * 0.3f), 0f, r * 1.3f))
        val crater = Color(0.86f, 0.75f, 0.45f, 0.45f)
        ctx.fill(disc(pt(c.x + r * 0.5f, c.y - r * 0.45f), r * 0.14f), crater)
        ctx.fill(disc(pt(c.x - r * 0.58f, c.y + r * 0.42f), r * 0.1f), crater)
        ctx.fill(disc(pt(c.x + r * 0.6f, c.y + r * 0.38f), r * 0.08f), crater)
        face(ctx, c, r, t, p.item.mood)
    }

    private fun star(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2 * (1 + 0.1f * sn(t * 3))
        glow(ctx, c, r * 2, p.color("gold"), 0.4)
        ctx.fill(starPath(c, r, 5, 0.48f, sin(t * 1.2) * 0.18), p.color("gold"))
    }

    private fun stars(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = p.wide(1.0); val h = p.tall(0.6)
        val color = p.color("white")
        for (i in 0 until p.count(24)) {
            val n = i.toDouble()
            val q = pt(c.x + (rnd(n + 41) - 0.5).toFloat() * w, c.y + (rnd(n + 57) - 0.5).toFloat() * h)
            val a = 0.5 + 0.45 * sin(t * (1.2 + rnd(n + 3)) + n * 2.1)
            val r = s * (0.25f + 0.25f * rnd(n + 9).toFloat())
            ctx.fill(starPath(q, r, 4, 0.38f, 0.0), color.copy(alpha = a.toFloat().coerceIn(0f, 1f)))
        }
    }

    private fun sparkle(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2 * (0.75f + 0.25f * sn(t * 4))
        ctx.fill(starPath(c, r, 4, 0.3f, t * 0.6), p.color("white"))
    }

    private fun sparkles(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = p.wide(1.0); val h = p.tall(0.5)
        val color = p.color("white")
        for (i in 0 until p.count(10)) {
            val n = i.toDouble()
            val q = pt(c.x - w / 2 + rnd(n + 21).toFloat() * w, c.y - h / 2 + rnd(n + 33).toFloat() * h)
            twinkle(ctx, q, s / 2, color.copy(alpha = (0.35 + 0.35 * sin(t * 2 + n)).toFloat().coerceIn(0f, 1f)))
        }
    }

    private fun cloud(ctx: Ctx, c0: Offset, size: Float, t: Double, p: P) {
        val s = size / 1.26f
        val c = pt(c0.x, c0.y + sn(t * 1.3) * p.page.height * 0.008f)
        val bumps = listOf(Triple(-0.62f, 0.12f, 0.4f), Triple(-0.25f, -0.18f, 0.54f), Triple(0.24f, -0.1f, 0.5f), Triple(0.64f, 0.14f, 0.38f), Triple(0f, 0.2f, 0.5f))
        fun shape(dy: Float) = Path().apply {
            for (b in bumps) addOval(Rect(c.x + (b.first - b.third) * s, c.y + dy + (b.second - b.third) * s, c.x + (b.first + b.third) * s, c.y + dy + (b.second + b.third) * s))
            addRoundRect(RoundRect(Rect(c.x - 0.78f * s, c.y + dy + 0.1f * s, c.x + 0.78f * s, c.y + dy + 0.54f * s), CornerRadius(0.22f * s, 0.22f * s)))
        }
        ctx.fill(shape(s * 0.06f), Color.Black.copy(alpha = 0.12f))      // мягкая тень под облаком
        ctx.fill(shape(0f), p.color("white"))
        face(ctx, Offset(c.x, c.y + 0.1f * s), s * 0.5f, t, p.item.mood)
    }

    private fun rainbow(ctx: Ctx, c: Offset, s: Float, t: Double) {
        val colors = listOf(Color.Red, rgb(1.0, 0.6, 0.0), Color.Yellow, Color.Green, rgb(0.2, 0.6, 1.0), rgb(0.5, 0.35, 0.9))
        val band = s * 0.0565f
        val shimmer = (0.75 + 0.05 * sin(t * 1.5)).toFloat()
        colors.forEachIndexed { i, color ->
            val r = s - i * band
            if (r <= 1) return
            val path = Path().apply { arc(c, r, 180f, 360f, true) }
            ctx.line(path, color.copy(alpha = shimmer), band)
        }
    }

    private fun beams(ctx: Ctx, a: Offset, t: Double, p: P) {
        val b = p.target(pt(a.x, p.page.height * 0.84f))
        val half = p.wide(0.4) / 2
        val flat = abs(b.y - a.y) < abs(b.x - a.x) * 0.25f
        val path = poly(listOf(a, if (flat) pt(b.x, b.y - half) else pt(b.x - half, b.y), if (flat) pt(b.x, b.y + half) else pt(b.x + half, b.y)))
        val alpha = (0.28 + 0.14 * sin(t * 2.4)).toFloat()
        val color = p.tint?.color ?: rgb(1.0, 0.9, 0.4)
        ctx.fill(path, Brush.linearGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.25f)), start = a, end = b))
    }

    // MARK: Вода

    private fun dropShape(ctx: Ctx, c: Offset, s: Float, color: Color, alpha: Float) {
        val path = Path().apply {
            moveTo(c.x, c.y - s)
            quad(pt(c.x + s * 0.6f, c.y + s * 0.35f), pt(c.x + s * 0.6f, c.y - s * 0.1f))
            arc(pt(c.x, c.y + s * 0.35f), s * 0.6f, 0f, 180f)
            quad(pt(c.x, c.y - s), pt(c.x - s * 0.6f, c.y - s * 0.1f))
            close()
        }
        ctx.fill(path, color.copy(alpha = alpha.coerceIn(0f, 1f)))
        ctx.fill(Path().apply { addOval(Rect(c.x - s * 0.32f, c.y + s * 0.05f, c.x - s * 0.06f, c.y + s * 0.41f)) }, Color.White.copy(alpha = (0.6f * alpha).coerceIn(0f, 1f)))
    }

    private fun drop(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val q = pt(c.x, c.y + sn(t * 2) * s * 0.06f)
        dropShape(ctx, q, s / 2, p.tint?.color ?: water, 1f)
        if (p.item.mood != null) face(ctx, pt(q.x, q.y + s * 0.16f), s * 0.26f, t, p.item.mood)
    }

    private fun rain(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val fall = p.tall(0.45)
        val color = p.tint?.color ?: water
        for (i in 0 until p.count(12)) {
            val n = i.toDouble()
            val k = loop(p.local * (0.7 + 0.25 * rnd(n + 5)) + rnd(n + 11))
            val x = c.x + (rnd(n + 2) - 0.5).toFloat() * s
            val y = c.y + (k * k).toFloat() * fall
            dropShape(ctx, pt(x, y), fall * 0.035f, color, if (k > 0.9) ((1 - k) * 10).toFloat() else 1f)
        }
    }

    private fun puddle(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val rx = if (p.item.w != null) p.wide(0.3) / 2 else s / 0.52f
        val ry = rx * 0.26f
        ctx.fill(oval(c, rx, ry), vertical(rgb(0.62, 0.86, 1.0), rgb(0.22, 0.56, 0.92), c.y - ry, c.y + ry))
        val shift = sn(t * 1.2) * rx * 0.12f
        val x0 = c.x - rx * 0.55f + shift
        ctx.fill(Path().apply { addOval(Rect(x0, c.y - ry * 0.55f, x0 + rx * 0.5f, c.y - ry * 0.23f)) }, Color.White.copy(alpha = 0.55f))
    }

    private fun gather(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val spread = p.wide(0.4)
        val color = p.color("white")
        for (i in 0 until p.count(18)) {
            val n = i.toDouble()
            val k = loop(t * 0.3 + rnd(n + 7))
            val angle = rnd(n + 3) * 2 * PI
            val far = (1 - ease(k)).toFloat() * spread
            val q = pt(c.x + cs(angle) * far, c.y + sn(angle) * far * 0.6f + spread * 0.25f * (1 - k).toFloat())
            ctx.fill(disc(q, s), color.copy(alpha = (0.9 * sin(k * PI)).toFloat().coerceIn(0f, 1f)))
        }
    }

    private fun snow(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = p.wide(1.0); val h = p.tall(1.0)
        val color = p.color("white")
        for (i in 0 until p.count(20)) {
            val n = i.toDouble()
            val k = loop(t * (0.08 + 0.06 * rnd(n + 5)) + rnd(n + 13))
            val x = c.x + (rnd(n + 2) - 0.5).toFloat() * w + sn(t * 1.1 + n) * s
            val y = c.y - h / 2 + k.toFloat() * h
            val r = s * (0.3f + 0.3f * rnd(n + 8).toFloat())
            ctx.fill(disc(pt(x, y), r), color.copy(alpha = (0.95 * sin(k * PI)).toFloat().coerceIn(0f, 1f)))
        }
    }

    private fun snowflake(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2
        ctx.moved(c.x, c.y + sn(t * 1.2) * r * 0.1f, t * 0.3) { f ->
            val path = Path()
            for (i in 0 until 6) {
                val a = i * PI / 3
                path.moveTo(0f, 0f); path.lineTo(cs(a) * r, sn(a) * r)
                val mid = pt(cs(a) * r * 0.6f, sn(a) * r * 0.6f)
                for (side in listOf(-1.0, 1.0)) {
                    val b = a + side * 0.7
                    path.move(mid); path.lineTo(mid.x + cs(b) * r * 0.3f, mid.y + sn(b) * r * 0.3f)
                }
            }
            f.stroke(path, p.color("white"), r * 0.13f)
            f.fill(disc(Offset.Zero, r * 0.12f), p.color("white"))
        }
    }

    private fun bubbles(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = p.wide(0.12); val h = p.tall(0.5)
        for (i in 0 until p.count(8)) {
            val n = i.toDouble()
            val k = loop(t * (0.12 + 0.08 * rnd(n + 4)) + rnd(n + 17))
            val x = c.x + (rnd(n + 6) - 0.5).toFloat() * w + sn(t * 2 + n) * s * 0.3f
            val q = pt(x, c.y - k.toFloat() * h)
            val r = s / 2 * (0.5f + 0.5f * rnd(n + 9).toFloat())
            val a = sin(k * PI).toFloat().coerceIn(0f, 1f)
            ctx.fill(disc(q, r), Color.White.copy(alpha = 0.22f * a))
            ctx.line(disc(q, r), Color.White.copy(alpha = 0.9f * a), max(r * 0.2f, 1f))
            ctx.fill(disc(pt(q.x - r * 0.35f, q.y - r * 0.35f), r * 0.22f), Color.White.copy(alpha = 0.9f * a))
        }
    }

    private fun waterLine(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = p.page.width; val h = p.page.height
        val top = Path()
        val fill = Path().apply { moveTo(0f, h) }
        for (i in 0..24) {
            val q = pt(w * i / 24f, c.y + sn(t * 1.6 + i * 0.7) * s)
            fill.lineTo(q)
            if (i == 0) top.move(q) else top.lineTo(q)
        }
        fill.lineTo(w, h); fill.close()
        val tint = p.shade("blue")
        ctx.fill(fill, vertical(tint.light.color.copy(alpha = 0.6f), tint.deep.color.copy(alpha = 0.85f), c.y, h))
        ctx.stroke(top, Color.White.copy(alpha = 0.7f), h * 0.008f)
    }

    private fun river(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val h = p.page.height
        if (h - c.y <= 4) return
        val w0 = s * 0.15f; val w1 = p.wide(0.3)
        val side = if (p.item.flip) -1f else 1f
        val bx = c.x + side * p.page.width * 0.12f
        val midY = (c.y + h) / 2
        val path = Path().apply {
            moveTo(c.x - w0 / 2, c.y)
            quad(pt(bx - w1 / 2, h), pt(c.x - w1 * 0.55f, midY))
            lineTo(bx + w1 / 2, h)
            quad(pt(c.x + w0 / 2, c.y), pt(c.x + w1 * 0.15f, midY))
            close()
        }
        ctx.fill(path, vertical(rgb(0.62, 0.86, 1.0), rgb(0.22, 0.56, 0.92), c.y, h))
        for (i in 0 until 5) {
            val k = loop(t * 0.25 + i / 5.0)
            val kk = k.toFloat()
            val y = c.y + kk * kk * (h - c.y)
            val jitter = (rnd(i + 4.0) - 0.5).toFloat() * w1 * 0.4f
            val x = c.x + (bx - c.x) * kk * kk + (jitter - w1 * 0.1f) * kk
            val len = w1 * 0.12f * kk + 2
            ctx.stroke(line(pt(x - len, y), pt(x + len, y)), Color.White.copy(alpha = (0.7 * sin(k * PI)).toFloat().coerceIn(0f, 1f)), h * 0.006f)
        }
    }

    // MARK: Природа

    private fun flower(ctx: Ctx, base: Offset, height: Float, t: Double, p: P) {
        if (height <= 2) return
        val green = rgb(0.2, 0.62, 0.25)
        val sway = sn(t * 1.4) * height * 0.05f
        val top = Offset(base.x + sway, base.y - height)
        ctx.stroke(curve(base, top, Offset(base.x - sway, base.y - height * 0.5f)), green, max(height * 0.06f, 2f))
        ctx.fill(Path().apply { addOval(Rect(base.x, base.y - height * 0.45f, base.x + height * 0.26f, base.y - height * 0.33f)) }, green)
        val r = height * 0.16f
        val petal = p.color("pink")
        for (i in 0 until 6) {
            val a = i * PI / 3 + t * 0.2
            ctx.fill(disc(pt(top.x + cs(a) * r, top.y + sn(a) * r), r * 0.62f), petal)
        }
        ctx.fill(disc(top, r * 0.6f), rgb(1.0, 0.86, 0.3))
    }

    private fun tree(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val sway = sn(t * 0.9) * s * 0.02f
        ctx.fill(poly(listOf(pt(c.x - s * 0.07f, c.y), pt(c.x + s * 0.07f, c.y), pt(c.x + s * 0.045f + sway, c.y - s * 0.5f), pt(c.x - s * 0.045f + sway, c.y - s * 0.5f))), rgb(0.55, 0.36, 0.2))
        val crown = p.shade("green")
        val blobs = listOf(Triple(-0.2f, 0.52f, 0.22f), Triple(0.2f, 0.52f, 0.22f), Triple(0f, 0.72f, 0.27f))
        blobs.forEachIndexed { i, b ->
            val move = sway * (1 + i)
            ctx.fill(disc(pt(c.x + b.first * s + move, c.y - b.second * s), b.third * s), if (i == 2) crown.color else crown.deep.color)
        }
        ctx.fill(disc(pt(c.x - s * 0.07f + sway * 3, c.y - s * 0.8f), s * 0.09f), crown.light.color.copy(alpha = 0.7f))
    }

    private fun grass(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = p.wide(0.3)
        val n = p.count(5)
        val color = p.color("darkgreen")
        for (i in 0 until n) {
            val x = if (n > 1) c.x + (i.toFloat() / (n - 1) - 0.5f) * w else c.x
            for (j in -1..1) {
                val lean = j * s * 0.35f + sn(t * 1.6 + i) * s * 0.12f
                ctx.stroke(curve(pt(x, c.y), pt(x + lean, c.y - s), pt(x, c.y - s * 0.6f)), color, s * 0.14f)
            }
        }
    }

    private fun leaf(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2
        ctx.moved(c.x + sn(t * 1.1) * s * 0.12f, c.y + sn(t * 1.7) * s * 0.07f, -0.6 + 0.35 * sin(t * 1.3)) { f ->
            val path = Path().apply { moveTo(-r, 0f); quadraticTo(0f, -r * 0.95f, r, 0f); quadraticTo(0f, r * 0.95f, -r, 0f) }
            val tint = p.shade("green")
            f.fill(path, tint.color)
            f.stroke(line(pt(-r * 1.25f, 0f), pt(r * 0.8f, 0f)), tint.deep.color, r * 0.1f)
        }
    }

    private fun mountain(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val tint = p.shade("grey")
        val top = pt(c.x, c.y - s)
        ctx.fill(poly(listOf(pt(c.x - s * 0.9f, c.y), top, pt(c.x + s * 0.9f, c.y))), vertical(tint.light.color, tint.deep.color, top.y, c.y))
        ctx.fill(poly(listOf(pt(c.x - s * 0.27f, c.y - s * 0.7f), top, pt(c.x + s * 0.27f, c.y - s * 0.7f),
            pt(c.x + s * 0.1f, c.y - s * 0.62f), pt(c.x, c.y - s * 0.72f), pt(c.x - s * 0.12f, c.y - s * 0.62f))), Color.White)
        twinkle(ctx, pt(c.x + s * 0.06f, c.y - s * 0.84f), s * 0.04f, Color(0.6f, 0.8f, 1f, (0.5 + 0.5 * sin(t * 2.5)).toFloat().coerceIn(0f, 1f)))
    }

    private fun looksLeft(p: P): Boolean {
        val to = p.item.to
        if (to != null && to.size >= 2 && abs(to[0] - p.item.x) > 0.01) return to[0] < p.item.x
        return p.item.flip
    }

    private fun bird(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        ctx.moved(c.x, c.y + sn(t * 2) * s * 0.1f, sx = if (looksLeft(p)) -1f else 1f) { f ->
            val tint = p.shade("blue")
            f.fill(poly(listOf(pt(-s * 0.4f, 0f), pt(-s * 0.85f, -s * 0.2f), pt(-s * 0.8f, s * 0.1f))), tint.deep.color)
            f.fill(oval(Offset.Zero, s * 0.5f, s * 0.32f), tint.color)
            f.fill(poly(listOf(pt(s * 0.6f, -s * 0.27f), pt(s * 0.88f, -s * 0.18f), pt(s * 0.6f, -s * 0.1f))), rgb(1.0, 0.62, 0.2))
            f.fill(disc(pt(s * 0.42f, -s * 0.2f), s * 0.23f), tint.color)
            f.fill(disc(pt(s * 0.48f, -s * 0.25f), s * 0.05f), dark)
            val flap = sn(t * 9)
            f.fill(poly(listOf(pt(-s * 0.2f, -s * 0.05f), pt(s * 0.2f, -s * 0.05f), pt(-s * 0.08f, -s * 0.05f - s * 0.55f * flap))), tint.deep.color)
        }
    }

    private fun bee(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        ctx.moved(c.x + sn(t * 2.3) * s * 0.25f, c.y + sn(t * 3.1) * s * 0.18f, sx = if (looksLeft(p)) -1f else 1f) { f ->
            val flutter = 0.6f + 0.4f * sn(t * 28)
            for (dx in listOf(-0.12f, 0.14f)) f.fill(oval(pt(s * dx, -s * 0.42f), s * 0.2f, s * 0.26f * flutter), Color.White.copy(alpha = 0.75f))
            f.fill(oval(Offset.Zero, s * 0.5f, s * 0.36f), rgb(1.0, 0.8, 0.2))
            for (dx in listOf(-0.2f, 0.04f)) f.fill(oval(pt(s * dx, 0f), s * 0.07f, s * 0.32f), dark)
            f.fill(poly(listOf(pt(-s * 0.48f, -s * 0.06f), pt(-s * 0.68f, 0f), pt(-s * 0.48f, s * 0.06f))), dark)
            f.fill(disc(pt(s * 0.3f, -s * 0.08f), s * 0.05f), dark)
            f.stroke(curve(pt(s * 0.24f, s * 0.1f), pt(s * 0.4f, s * 0.08f), pt(s * 0.33f, s * 0.18f)), dark, s * 0.04f)
        }
    }

    private fun wind(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val len = p.wide(0.3)
        val dir = if (p.item.flip) -1f else 1f
        val n = p.count(3)
        val color = p.color("white")
        for (i in 0 until n) {
            val k = loop(t * 0.35 + i * 0.37)
            val y = c.y + (i - (n - 1) / 2f) * s * 0.55f
            val x0 = c.x - dir * len / 2 + dir * k.toFloat() * len * 0.4f
            val x1 = x0 + dir * len * 0.6f
            val r = s * 0.14f
            val path = Path().apply {
                moveTo(x0, y)
                quadraticTo((x0 + x1) / 2, y + sn(t * 2 + i) * s * 0.12f, x1, y)
                for (j in 1..8) {
                    val a = PI / 2 - dir * j * 0.5
                    val rr = r * (1 - j * 0.07f)
                    lineTo(x1 + cs(a) * rr, y - r + sn(a) * rr)
                }
            }
            ctx.stroke(path, color.copy(alpha = (0.85 * sin(k * PI)).toFloat().coerceIn(0f, 1f)), s * 0.07f)
        }
    }

    private fun seaweed(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val color = p.color("darkgreen")
        for (i in -1..1) {
            val x0 = c.x + i * s * 0.14f
            val height = s * (if (i == 0) 1f else 0.7f)
            val path = Path().apply { moveTo(x0, c.y) }
            for (j in 0 until 4) {
                val dir = if (j % 2 == 0) 1f else -1f
                val y0 = c.y - height * j / 4
                val bend = dir * s * 0.12f + sn(t * 1.3 + i + j * 0.5) * s * 0.06f
                path.quadraticTo(x0 + bend, y0 - height / 8, x0, y0 - height / 4)
            }
            ctx.stroke(path, color, s * 0.08f)
        }
    }

    private fun fish(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        ctx.moved(c.x, c.y + sn(t * 1.5) * s * 0.06f, sx = if (looksLeft(p)) -1f else 1f) { f ->
            val tint = p.shade("orange")
            val half = s * 0.8f
            val wag = sn(t * 6) * s * 0.18f
            f.fill(poly(listOf(pt(-half * 0.8f, 0f), pt(-half * 1.45f, -s * 0.38f + wag), pt(-half * 1.25f, wag * 0.5f), pt(-half * 1.45f, s * 0.38f + wag))), tint.deep.color)
            f.fill(poly(listOf(pt(-half * 0.35f, -s * 0.4f), pt(half * 0.05f, -s * 0.72f), pt(half * 0.35f, -s * 0.38f))), tint.deep.color)
            f.fill(oval(Offset.Zero, half, s * 0.5f), vertical(tint.light.color, tint.color, -s * 0.5f, s * 0.5f))
            val flap = sn(t * 4) * s * 0.05f
            f.fill(poly(listOf(pt(-s * 0.05f, s * 0.12f), pt(-s * 0.32f, s * 0.34f + flap), pt(s * 0.08f, s * 0.3f))), tint.deep.color)
            val eye = pt(half * 0.55f, -s * 0.12f)
            f.fill(disc(eye, s * 0.13f), Color.White)
            val blink = loop(t / 3.6) > 0.958
            f.fill(oval(pt(eye.x + s * 0.03f, eye.y), s * 0.07f, if (blink) s * 0.012f else s * 0.07f), dark)
            f.fill(oval(pt(half * 0.42f, s * 0.14f), s * 0.1f, s * 0.06f), Color(1f, 0.5f, 0.5f, 0.45f))
            if (p.on) {
                val gulp = 0.5f + 0.5f * sn(t * 3)
                f.fill(oval(pt(half * 0.93f, s * 0.1f), s * 0.05f, s * (0.03f + 0.06f * gulp)), dark)
                for (i in 0 until 3) {
                    val x = half * 0.2f - i * s * 0.11f
                    val open = s * (0.03f + 0.05f * (1 - gulp))
                    f.stroke(curve(pt(x, -s * 0.26f), pt(x, s * 0.26f), pt(x - open * 3, 0f)), rgb(0.8, 0.2, 0.2), s * 0.035f)
                }
            } else {
                f.stroke(curve(pt(half * 0.72f, s * 0.1f), pt(half * 0.94f, s * 0.06f), pt(half * 0.84f, s * 0.2f)), dark, s * 0.04f)
            }
        }
    }

    // MARK: Дом и вещи

    private fun houseShape(ctx: Ctx, c: Offset, s: Float, lit: Boolean, wall: Color, t: Double) {
        val w = s * 0.9f; val body = s * 0.58f
        ctx.fill(box(c.x - w / 2, c.y - body, w, body), wall)
        ctx.fill(poly(listOf(pt(c.x - w * 0.62f, c.y - body), pt(c.x, c.y - s), pt(c.x + w * 0.62f, c.y - body))), rgb(0.9, 0.33, 0.28))
        ctx.fill(box(c.x + w * 0.1f, c.y - body * 0.62f, w * 0.24f, body * 0.62f, w * 0.04f), rgb(0.55, 0.36, 0.2))
        val pane = w * 0.28f
        val win = pt(c.x - w * 0.2f, c.y - body * 0.55f)
        if (lit) glow(ctx, win, pane * 2, rgb(1.0, 0.9, 0.4), 0.6 + 0.15 * sin(t * 2))
        ctx.fill(box(win.x - pane / 2, win.y - pane / 2, pane, pane, pane * 0.12f), if (lit) rgb(1.0, 0.88, 0.35) else rgb(0.62, 0.86, 1.0))
        val cross = Path().apply { moveTo(win.x - pane / 2, win.y); lineTo(win.x + pane / 2, win.y); moveTo(win.x, win.y - pane / 2); lineTo(win.x, win.y + pane / 2) }
        ctx.line(cross, Color.White.copy(alpha = 0.9f), max(pane * 0.08f, 1f))
    }

    private fun house(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val chimney = pt(c.x + s * 0.24f, c.y - s * 0.8f)
        ctx.fill(box(chimney.x - s * 0.05f, chimney.y, s * 0.1f, s * 0.2f), rgb(0.7, 0.3, 0.25))
        for (i in 0 until 3) {
            val k = loop(t * 0.25 + i / 3.0)
            val q = pt(chimney.x + sn(t + i * 2) * s * 0.03f + k.toFloat() * s * 0.08f, chimney.y - k.toFloat() * s * 0.35f)
            ctx.fill(disc(q, s * (0.03f + 0.04f * k.toFloat())), Color.White.copy(alpha = (0.7 * sin(k * PI)).toFloat().coerceIn(0f, 1f)))
        }
        houseShape(ctx, c, s, p.on, p.color("cream"), t)
    }

    private fun kidHead(ctx: Ctx, c: Offset, r: Float, t: Double, mood: String?) {
        ctx.fill(disc(c, r), rgb(0.45, 0.28, 0.16))
        val skin = rgb(1.0, 0.84, 0.68)
        for (side in listOf(-1f, 1f)) ctx.fill(disc(pt(c.x + side * r * 0.9f, c.y + r * 0.22f), r * 0.16f), skin)
        val mid = pt(c.x, c.y + r * 0.18f)
        ctx.fill(oval(mid, r * 0.88f, r * 0.8f), skin)
        face(ctx, pt(mid.x, mid.y - r * 0.02f), r * 0.8f, t, mood)
        ctx.stroke(curve(pt(mid.x - r * 0.06f, mid.y + r * 0.04f), pt(mid.x + r * 0.06f, mid.y + r * 0.04f), pt(mid.x, mid.y + r * 0.12f)), rgb(0.8, 0.5, 0.4), r * 0.05f)
    }

    private fun child(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val skin = rgb(1.0, 0.84, 0.68)
        val legs = rgb(0.16, 0.24, 0.55)
        for (side in listOf(-1f, 1f)) {
            ctx.stroke(line(pt(c.x + side * s * 0.08f, c.y - s * 0.3f), pt(c.x + side * s * 0.09f, c.y - s * 0.04f)), legs, s * 0.09f)
            ctx.fill(oval(pt(c.x + side * s * 0.11f, c.y - s * 0.02f), s * 0.08f, s * 0.04f), dark)
        }
        val wave = sn(t * 3) * s * 0.06f
        ctx.stroke(line(pt(c.x - s * 0.14f, c.y - s * 0.56f), pt(c.x - s * 0.28f, c.y - s * 0.4f)), skin, s * 0.07f)
        ctx.stroke(line(pt(c.x + s * 0.14f, c.y - s * 0.56f), pt(c.x + s * 0.3f + wave, c.y - s * 0.72f)), skin, s * 0.07f)
        ctx.fill(box(c.x - s * 0.16f, c.y - s * 0.64f, s * 0.32f, s * 0.38f, s * 0.1f), p.color("red"))
        kidHead(ctx, pt(c.x, c.y - s * 0.8f + sn(t * 1.4) * s * 0.01f), s * 0.2f, t, p.item.mood)
    }

    private fun bed(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = s * 2
        val wood = rgb(0.55, 0.36, 0.2)
        ctx.fill(box(c.x - w / 2, c.y - s, s * 0.14f, s, s * 0.06f), wood)
        ctx.fill(box(c.x + w / 2 - s * 0.12f, c.y - s * 0.6f, s * 0.12f, s * 0.6f, s * 0.05f), wood)
        ctx.fill(box(c.x - w / 2, c.y - s * 0.42f, w, s * 0.2f, s * 0.05f), wood)
        ctx.fill(box(c.x - w / 2 + s * 0.12f, c.y - s * 0.6f, w - s * 0.22f, s * 0.22f, s * 0.08f), Color.White)
        val pillow = pt(c.x - w * 0.3f, c.y - s * 0.66f)
        ctx.fill(oval(pillow, s * 0.3f, s * 0.12f), rgb(0.93, 0.95, 1.0))
        if (p.on) kidHead(ctx, pt(pillow.x, pillow.y - s * 0.14f), s * 0.2f, t, "sleepy")
        val breath = s * 0.03f * sn(t * 1.5)
        ctx.fill(box(c.x - w * 0.16f, c.y - s * 0.74f - breath, w * 0.62f, s * 0.36f + breath, s * 0.1f), p.color("blue"))
    }

    private fun zzz(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val color = p.color("white")
        for (i in 0 until 3) {
            val k = loop(t * 0.3 + i / 3.0)
            val r = s * (0.1f + 0.12f * k.toFloat())
            val q = pt(c.x + k.toFloat() * s * 0.6f + sn(t * 2 + i) * s * 0.04f, c.y - k.toFloat() * s)
            val z = Path().apply { moveTo(q.x - r, q.y - r); lineTo(q.x + r, q.y - r); lineTo(q.x - r, q.y + r); lineTo(q.x + r, q.y + r) }
            ctx.stroke(z, color.copy(alpha = sin(k * PI).toFloat().coerceIn(0f, 1f)), r * 0.3f)
        }
    }

    private fun kettle(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val w = s * 0.9f; val h = s * 0.66f
        val tint = p.shade("red")
        val tip = pt(c.x + w * 0.86f, c.y - h * 1.02f)
        if (p.item.on ?: true) steamLines(ctx, pt(tip.x, tip.y - s * 0.04f), s * 0.7f, s * 0.35f, 3, t)
        ctx.stroke(curve(pt(c.x - w * 0.42f, c.y - h * 0.82f), pt(c.x - w * 0.42f, c.y - h * 0.22f), pt(c.x - w * 0.95f, c.y - h * 0.52f)), dark, s * 0.07f)
        ctx.fill(poly(listOf(pt(c.x + w * 0.4f, c.y - h * 0.45f), pt(tip.x - s * 0.02f, tip.y + s * 0.07f), tip, pt(c.x + w * 0.4f, c.y - h * 0.78f))), tint.deep.color)
        ctx.fill(box(c.x - w / 2, c.y - h, w, h, s * 0.2f), vertical(tint.light.color, tint.color, c.y - h, c.y))
        ctx.fill(oval(pt(c.x, c.y - h), w * 0.32f, s * 0.06f), tint.deep.color)
        ctx.fill(disc(pt(c.x, c.y - h - s * 0.08f), s * 0.055f), dark)
        face(ctx, pt(c.x, c.y - h * 0.5f), s * 0.26f, t, p.item.mood)
    }

    private fun lamp(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val lit = p.item.on ?: true
        val r = s * 0.36f
        val glass = pt(c.x, c.y - s * 0.12f)
        if (lit) {
            glow(ctx, glass, s * 1.1f, rgb(1.0, 0.9, 0.4), 0.55 + 0.12 * sin(t * 3))
            for (i in 0 until 8) {
                val a = i * PI / 4 + t * 0.3
                val far = r * (1.5f + 0.1f * sn(t * 3 + i))
                ctx.stroke(line(pt(glass.x + cs(a) * r * 1.2f, glass.y + sn(a) * r * 1.2f), pt(glass.x + cs(a) * far, glass.y + sn(a) * far)), rgb(1.0, 0.82, 0.25), s * 0.035f)
            }
        }
        ctx.fill(box(c.x - s * 0.13f, glass.y + r * 0.8f, s * 0.26f, s * 0.24f, s * 0.05f), rgb(0.6, 0.62, 0.68))
        val inner = if (lit) rgb(1.0, 0.96, 0.6) else rgb(0.9, 0.92, 0.95)
        val outer = if (lit) rgb(1.0, 0.8, 0.22) else rgb(0.72, 0.76, 0.82)
        ctx.fill(disc(glass, r), radial(inner, outer, pt(glass.x - r * 0.3f, glass.y - r * 0.3f), 0f, r * 1.3f))
        face(ctx, glass, r, t, p.item.mood ?: if (!lit) "sleepy" else null)
    }

    private fun fire(ctx: Ctx, c: Offset, s: Float, t: Double) {
        glow(ctx, pt(c.x, c.y - s * 0.4f), s * 1.3f, rgb(1.0, 0.6, 0.2), 0.5 + 0.15 * sin(t * 5))
        val wood = rgb(0.5, 0.32, 0.18)
        ctx.stroke(line(pt(c.x - s * 0.42f, c.y), pt(c.x + s * 0.42f, c.y - s * 0.12f)), wood, s * 0.12f)
        ctx.stroke(line(pt(c.x + s * 0.42f, c.y), pt(c.x - s * 0.42f, c.y - s * 0.12f)), wood, s * 0.12f)
        val layers = listOf(1f to rgb(0.98, 0.4, 0.15), 0.7f to rgb(1.0, 0.65, 0.15), 0.42f to rgb(1.0, 0.9, 0.4))
        val y0 = c.y - s * 0.08f
        layers.forEachIndexed { i, layer ->
            val height = s * 0.9f * layer.first * (1 + 0.1f * sn(t * 7 + i * 2))
            val half = s * 0.32f * layer.first
            val tip = pt(c.x + sn(t * 5 + i) * s * 0.06f, y0 - height)
            val flame = Path().apply {
                moveTo(c.x - half, y0)
                quad(tip, pt(c.x - half * 1.15f, y0 - height * 0.5f))
                quad(pt(c.x + half, y0), pt(c.x + half * 1.15f, y0 - height * 0.5f))
                quad(pt(c.x - half, y0), pt(c.x, y0 + half * 0.7f))
            }
            ctx.fill(flame, layer.second)
        }
        for (i in 0 until 4) {
            val k = loop(t * 0.5 + i / 4.0)
            val q = pt(c.x + (rnd(i + 3.0) - 0.5).toFloat() * s * 0.5f, y0 - s * 0.5f - k.toFloat() * s * 0.9f)
            ctx.fill(disc(q, s * 0.02f), Color(1f, 0.8f, 0.3f, sin(k * PI).toFloat().coerceIn(0f, 1f)))
        }
    }

    // MARK: Понятия

    private fun earth(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2
        var light = PI
        val sunAt = p.target(pt(c.x - 100, c.y))
        val dx = (sunAt.x - c.x).toDouble(); val dy = (sunAt.y - c.y).toDouble()
        if (abs(dx) + abs(dy) > 1) light = atan2(dy, dx)
        var phase = p.item.phase
        val end = p.item.phaseTo
        val dur = p.item.dur
        if (end != null) phase += (end - phase) * ease(p.local / max(dur ?: 5.0, 0.1))
        else if (dur != null && dur > 0.1) phase += p.local / dur
        else if (!p.on) phase += p.local * 0.03
        val turn = light + phase * 2 * PI
        glow(ctx, c, r * 1.5f, rgb(0.5, 0.8, 1.0), 0.4 + 0.08 * sin(t * 1.5))
        ctx.fill(disc(c, r), radial(rgb(0.45, 0.75, 1.0), rgb(0.16, 0.45, 0.9), c, 0f, r))
        val lands = listOf(Triple(0.3, 0.45f, 0.3f), Triple(1.2, 0.5f, 0.22f), Triple(2.6, 0.4f, 0.34f), Triple(3.4, 0.62f, 0.18f), Triple(4.6, 0.5f, 0.28f), Triple(5.4, 0.2f, 0.16f))
        for (land in lands) {
            val a = turn + land.first
            ctx.fill(disc(pt(c.x + cs(a) * r * land.second, c.y + sn(a) * r * land.second), r * land.third), rgb(0.42, 0.78, 0.4))
        }
        val shade = (0..24).map { i -> val a = light + PI / 2 + PI * i / 24; pt(c.x + cs(a) * r, c.y + sn(a) * r) }
        ctx.fill(poly(shade), Color(0.03f, 0.05f, 0.2f, 0.66f))
        ctx.line(disc(c, r), Color.White.copy(alpha = 0.35f), max(r * 0.03f, 1f))
        if (!p.on) return
        ctx.moved(c.x + cs(turn) * r * 0.97f, c.y + sn(turn) * r * 0.97f, turn + PI / 2) { m ->
            houseShape(m, Offset.Zero, r * 0.46f, cos(turn - light) < 0, rgb(1.0, 0.93, 0.8), t)
        }
    }

    private fun arrow(ctx: Ctx, a: Offset, s: Float, t: Double, p: P) {
        val b = p.target(pt(a.x + s * 2, a.y))
        val bend = if (p.item.flip) -0.25f else 0.25f
        val ctrl = pt((a.x + b.x) / 2 + (b.y - a.y) * bend, (a.y + b.y) / 2 - (b.x - a.x) * bend)
        val k = ease(p.local / max(p.item.dur ?: 1.5, 0.1)).toFloat()
        if (k <= 0.03f) return
        fun along(u: Float): Offset {
            val v = 1 - u
            return Offset(v * v * a.x + 2 * v * u * ctrl.x + u * u * b.x, v * v * a.y + 2 * v * u * ctrl.y + u * u * b.y)
        }
        val path = Path().apply { move(a); for (i in 1..20) lineTo(along(k * i / 20f)) }
        val tip = along(k); val before = along(k * 0.9f)
        val angle = atan2((tip.y - before.y).toDouble(), (tip.x - before.x).toDouble())
        val color = p.color("white").copy(alpha = (0.8 + 0.2 * sin(t * 4)).toFloat().coerceIn(0f, 1f))
        ctx.stroke(path, color, s * 0.3f)
        ctx.fill(poly(listOf(pt(tip.x + cs(angle) * s * 0.6f, tip.y + sn(angle) * s * 0.6f),
            pt(tip.x + cs(angle + 2.3) * s * 0.6f, tip.y + sn(angle + 2.3) * s * 0.6f),
            pt(tip.x + cs(angle - 2.3) * s * 0.6f, tip.y + sn(angle - 2.3) * s * 0.6f))), color)
    }

    private fun heart(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2 * (1 + 0.08f * sn(t * 4))
        val path = Path().apply {
            moveTo(c.x, c.y + r)
            cubicTo(c.x - r * 0.5f, c.y + r * 0.55f, c.x - r, c.y + r * 0.15f, c.x - r, c.y - r * 0.3f)
            arc(pt(c.x - r * 0.5f, c.y - r * 0.3f), r * 0.5f, 180f, 360f)
            arc(pt(c.x + r * 0.5f, c.y - r * 0.3f), r * 0.5f, 180f, 360f)
            cubicTo(c.x + r, c.y + r * 0.15f, c.x + r * 0.5f, c.y + r * 0.55f, c.x, c.y + r)
            close()
        }
        ctx.fill(path, p.color("red"))
        ctx.fill(oval(pt(c.x - r * 0.5f, c.y - r * 0.4f), r * 0.16f, r * 0.1f), Color.White.copy(alpha = 0.6f))
    }

    private fun warm(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2 * (1 + 0.06f * sn(t * 2))
        glow(ctx, c, r, p.tint?.color ?: rgb(1.0, 0.62, 0.2), 0.5 + 0.12 * sin(t * 2.4))
    }

    private fun cold(ctx: Ctx, c: Offset, s: Float, t: Double, p: P) {
        val r = s / 2 * (1 + 0.06f * sn(t * 2))
        glow(ctx, c, r, p.tint?.color ?: rgb(0.55, 0.8, 1.0), 0.55 + 0.12 * sin(t * 2.4))
        for (i in 0 until 6) {
            val n = i.toDouble()
            val a = n * PI / 3 + t * 0.2
            val far = r * (0.45f + 0.3f * rnd(n + 2).toFloat())
            twinkle(ctx, pt(c.x + cs(a) * far, c.y + sn(a) * far), r * 0.08f, Color.White.copy(alpha = (0.5 + 0.4 * sin(t * 2 + n)).toFloat().coerceIn(0f, 1f)))
        }
    }
}

package com.aiqcha.kid.ui

import android.media.audiofx.Visualizer
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Мимика Мишки — порт BearFace.swift. У bear.glb нет лицевого рига, поэтому поверх нарисованной мордочки
// рисуются веки и рот: рот открывается в такт голосу, веки моргают, по настроению глаза улыбаются, грустят
// или задумываются, от удивления рот делает «о». Точки лица прикреплены к кости Head и каждый кадр
// проецируются на экран, поэтому детали двигаются вместе с головой.

/** Голос, который сейчас звучит: по его громкости Мишка открывает рот. */
object BearMouth {
    private var visualizer: Visualizer? = null
    @Volatile private var playing = false

    /** Плеер голоса Мишки начал говорить (audioSessionId его MediaPlayer). */
    fun watch(session: Int) {
        stop()
        playing = true
        visualizer = try {
            Visualizer(session).apply {
                measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
                enabled = true
            }
        } catch (e: Exception) { null }       // нет разрешения на микрофон — рот просто не двигается
    }

    fun stop() {
        playing = false
        visualizer?.let { runCatching { it.enabled = false; it.release() } }
        visualizer = null
    }

    /** Громкость голоса 0…1. */
    fun level(): Float {
        val v = visualizer ?: return 0f
        if (!playing) return 0f
        val m = Visualizer.MeasurementPeakRms()
        return try {
            v.getMeasurementPeakRms(m)
            val db = m.mRms / 100f                    // миллибелы → дБ, примерно −96…0
            ((db + 36f) / 28f).coerceIn(0f, 1f)
        } catch (e: Exception) { 0f }
    }
}

/** Настроение и веки — как BearFace в iOS. */
object BearFace {
    private var mood = "neutral"
    private var moodUntil = 0L

    fun feel(value: String?, seconds: Double = 6.0) {
        val v = (value ?: "neutral").lowercase()
        mood = if (v in setOf("happy", "joy", "surprised", "thinking", "sad")) v else "neutral"
        moodUntil = System.currentTimeMillis() + (seconds * 1000).toLong()
    }

    fun react(clip: String) {
        val c = clip.lowercase()
        when {
            listOf("cheer", "happy_jump", "hop", "jazz", "dance", "motivational").any { c.contains(it) } -> feel("happy", 3.0)
            c.contains("confused") || c.contains("shrug") -> feel("thinking", 2.5)
            c.contains("dumbfounded") -> feel("surprised", 1.5)
        }
    }

    private val current get() = if (System.currentTimeMillis() < moodUntil) mood else "neutral"

    // Где на модели нарисована мордочка (координаты сетки bear.glb, замерено по текстуре; см. Scripts/bear-face.md в iOS).
    const val EYE_X = 0.198f; const val EYE_Y = 0.540f; const val EYE_Z = 0.305f
    const val EYE_W = 0.146f; const val EYE_H = 0.166f
    const val MOUTH_Y = 0.360f; const val MOUTH_Z = 0.468f
    const val MOUTH_W = 0.085f; const val MOUTH_H = 0.05f

    /** Обратная матрица привязки кости Head (сетка → кость головы), по столбцам. */
    val toHead = floatArrayOf(
        44.9509506f, 1.4114407f, -1.4893634f, 0f,
        -1.489364f, 44.9094887f, -2.3911319f, 0f,
        1.4114397f, 2.4379435f, 44.909481f, 0f,
        0.4726965f, -10.7774401f, 4.0530286f, 1f,
    )

    private var open = 0f
    private var nextBlink = System.currentTimeMillis() + 2000
    private var blinkUntil = 0L
    private var upNow = 0f
    private var lowNow = 0f

    /** Шаг кадра: (верхнее веко, нижнее веко, ширина рта, высота рта) — всё 0…1. */
    fun tick(): FloatArray {
        val mood = current
        val now = System.currentTimeMillis()
        val target = BearMouth.level()
        open += (target - open) * (if (target > open) 0.6f else 0.35f)
        var height = open
        var width = if (mood == "happy" || mood == "joy") 1.15f else 1f
        if (mood == "surprised") { height = maxOf(height, 0.75f); width = 0.65f }
        if (now >= nextBlink) { blinkUntil = now + 130; nextBlink = now + (2200..5500).random() }
        var up = when (mood) { "sad" -> 0.45f; "thinking" -> 0.3f; else -> 0f }
        var low = if (mood == "happy" || mood == "joy") 0.42f else 0f
        if (now < blinkUntil) { up = 1f; low = 0f }
        upNow += (up - upNow) * (if (up > upNow) 0.7f else 0.4f)
        lowNow += (low - lowNow) * 0.3f
        return floatArrayOf(upNow, lowNow, width, height)
    }
}

/** Точки лица на экране (в пикселях вида сцены) и состояние век и рта на этот кадр. */
class FaceFrame {
    var eyes by mutableStateOf<List<Pair<Offset, Offset>>>(emptyList())   // центр глаза и вектор «вправо» на полширины
    var mouth by mutableStateOf<Pair<Offset, Offset>?>(null)              // верх рта и вектор «вправо» на полширины
    var state by mutableStateOf(floatArrayOf(0f, 0f, 1f, 0f))
}

/** Рисует веки и рот поверх 3D-Мишки по точкам кадра. */
@Composable
fun FaceOverlay(frame: FaceFrame) {
    val lid = rememberAsset("bear_lid.png") ?: return
    val low = rememberAsset("bear_lid_low.png") ?: return
    val mouthImg = rememberAsset("bear_mouth.png") ?: return
    val d = LocalDensity.current.density
    val (up, lo, mw, mh) = frame.state.let { listOf(it[0], it[1], it[2], it[3]) }
    for ((c, right) in frame.eyes) {
        val half = hypot(right.x, right.y)
        if (half < 1f) continue
        val angle = Math.toDegrees(atan2(right.y, right.x).toDouble()).toFloat()
        val w = half * 2; val h = w * BearFace.EYE_H / BearFace.EYE_W
        // нормаль «вниз» в плоскости экрана, повернутая как голова
        val down = Offset(-sin(Math.toRadians(angle.toDouble())).toFloat(), cos(Math.toRadians(angle.toDouble())).toFloat())
        if (up > 0.03f) {
            val top = c - down * (h / 2)
            Image(lid, null, Modifier.offset(((top.x - w / 2) / d).dpx(), (top.y / d).dpx()).size((w / d).dpx(), (h / d).dpx())
                .graphicsLayer { transformOrigin = TransformOrigin(0.5f, 0f); rotationZ = angle; scaleY = up }, contentScale = ContentScale.FillBounds)
        }
        if (lo > 0.03f) {
            val bottom = c + down * (h / 2)
            Image(low, null, Modifier.offset(((bottom.x - w / 2) / d).dpx(), ((bottom.y - h) / d).dpx()).size((w / d).dpx(), (h / d).dpx())
                .graphicsLayer { transformOrigin = TransformOrigin(0.5f, 1f); rotationZ = angle; scaleY = lo }, contentScale = ContentScale.FillBounds)
        }
    }
    val m = frame.mouth
    if (m != null && mh > 0.06f) {
        val (top, right) = m
        val half = hypot(right.x, right.y)
        val angle = Math.toDegrees(atan2(right.y, right.x).toDouble()).toFloat()
        val w = half * 2; val h = w * BearFace.MOUTH_H / BearFace.MOUTH_W
        Box(Modifier.offset(((top.x - w / 2) / d).dpx(), (top.y / d).dpx()).size((w / d).dpx(), (h / d).dpx())
            .graphicsLayer { transformOrigin = TransformOrigin(0.5f, 0f); rotationZ = angle; scaleX = mw; scaleY = mh }) {
            Image(mouthImg, null, Modifier.size((w / d).dpx(), (h / d).dpx()), contentScale = ContentScale.FillBounds)
        }
    }
}

private fun Float.dpx() = androidx.compose.ui.unit.Dp(this)

/** Перемножение матриц 4×4 по столбцам: a·b. */
fun mul4(a: FloatArray, b: FloatArray): FloatArray {
    val r = FloatArray(16)
    for (c in 0 until 4) for (row in 0 until 4) {
        var s = 0f
        for (k in 0 until 4) s += a[k * 4 + row] * b[c * 4 + k]
        r[c * 4 + row] = s
    }
    return r
}

/** Точка (x, y, z, 1) через матрицу по столбцам. */
fun apply4(m: FloatArray, x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
    m[0] * x + m[4] * y + m[8] * z + m[12],
    m[1] * x + m[5] * y + m[9] * z + m[13],
    m[2] * x + m[6] * y + m[10] * z + m[14],
    m[3] * x + m[7] * y + m[11] * z + m[15],
)


package com.aiqcha.kid.why

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aiqcha.kid.Lang

/** Что сейчас открыто: какая сказка, какая страница, идёт ли вопрос-проверка и что выбрал ребёнок. */
data class WhyStoryState(val story: Story, val page: Int, val quiz: Boolean = false, val picked: Int? = null, val started: Double = nowSeconds())

/** Картинка-вопрос в «Почему?»: наклейка и вопрос (его Мишка и задаст). */
data class WhyTile(val sticker: String, val q: String) {
    companion object {
        fun starters(lang: Lang) = if (lang == Lang.UZ) listOf(
            WhyTile("sun", "Quyosh nega porlaydi?"), WhyTile("raincloud", "Yomg‘ir qayerdan keladi?"),
            WhyTile("moon", "Kechasi nega qorong‘i?"), WhyTile("fish", "Baliqlar qanday nafas oladi?"),
        ) else listOf(
            WhyTile("sun", "Почему солнце светит?"), WhyTile("raincloud", "Откуда берётся дождь?"),
            WhyTile("moon", "Почему ночью темно?"), WhyTile("fish", "Как дышат рыбки?"),
        )
    }
}

/** Где стоят сцена и Мишка, когда идёт рассказ: сцена слева (после кнопки «домой»), Мишка справа от неё. */
object WhyLayout {
    data class Frames(val stageX: Dp, val stageY: Dp, val stageW: Dp, val stageH: Dp, val bearX: Dp, val bearW: Dp, val bearH: Dp)

    fun frames(w: Dp, h: Dp): Frames {
        val left = 88.dp
        val top = 12.dp
        val ground = h - 10.dp
        val available = maxOf(ground - top, 80.dp)
        val bearZone = (w * 0.25f).coerceIn(150.dp, 320.dp)
        val stageW = maxOf(w - left - bearZone - 10.dp, 120.dp)
        val stageH = minOf(available, stageW / 1.45f)
        val stageTop = top + (available - stageH) / 2
        val bearH = maxOf(minOf(available, bearZone / 0.72f), 80.dp)
        return Frames(left, stageTop, stageW, stageH, w - bearZone, bearZone, bearH)
    }
}

@Composable
fun WhyStoryView(state: WhyStoryState, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val now = frameClock()
    val shape = RoundedCornerShape(26.dp)
    Box(modifier.shadow(14.dp, shape).clip(shape).border(5.dp, Color.White.copy(alpha = 0.92f), shape)) {
        val page = state.story.pages.getOrNull(state.page)
        Canvas(Modifier.fillMaxSize()) {
            if (page != null) StoryArt.draw(this, page, (now - state.started).coerceAtLeast(0.0))
        }
        if (state.quiz) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    state.story.quiz.options.forEachIndexed { n, picture ->
                        val ring = when {
                            state.picked == null -> Color.White
                            n == state.story.quiz.right -> Color(0xFF62BE6B)
                            n == state.picked -> Color(0xFFE0533D)
                            else -> Color.White.copy(alpha = 0.4f)
                        }
                        val tile = RoundedCornerShape(22.dp)
                        Box(
                            Modifier.size(150.dp).shadow(10.dp, tile).clip(tile).background(Color.White).border(6.dp, ring, tile)
                                .clickable(remember { MutableInteractionSource() }, null) { onPick(n) }
                        ) {
                            Canvas(Modifier.fillMaxSize().padding(6.dp)) { StoryArt.picture(this, picture, now - state.started) }
                        }
                    }
                }
            }
        }
    }
}

/** Четыре картинки-вопроса по бокам от Мишки: нажал — Мишка рассказывает. */
@Composable
fun WhyIdeas(tiles: List<WhyTile>, w: Dp, h: Dp, onTap: (WhyTile) -> Unit) {
    val bob by rememberInfiniteTransition(label = "tiles").animateFloat(-5f, 5f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "y")
    val side = minOf(h * 0.38f, w * 0.17f, 190.dp)
    val xs = listOf(0.12f, 0.31f, 0.69f, 0.88f)
    tiles.take(4).forEachIndexed { n, tile ->
        WhyStickers.load(tile.sticker)
        val shape = RoundedCornerShape(side * 0.2f)
        Box(
            Modifier.offset(w * xs[n] - side / 2, h * 0.42f - side / 2 + bob.dp).size(side).clip(shape)
                .background(Color.White.copy(alpha = 0.14f)).border(2.dp, Color.White.copy(alpha = 0.35f), shape)
                .clickable(remember { MutableInteractionSource() }, null) { onTap(tile) },
            contentAlignment = Alignment.Center,
        ) {
            WhyStickers.images[tile.sticker]?.let { Image(it.asImageBitmap(), tile.q, Modifier.size(side * 0.82f)) }
        }
    }
}

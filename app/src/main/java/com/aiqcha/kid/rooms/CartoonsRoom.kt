package com.aiqcha.kid.rooms

import android.annotation.SuppressLint
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Lang
import com.aiqcha.kid.games.GameSound
import com.aiqcha.kid.net.Live
import com.aiqcha.kid.net.Loudness
import kotlinx.coroutines.delay

// «Мультики» — порт CartoonsRoom.swift: заставка серии 2,2 с, потом готовая серия на весь экран;
// когда серия закончилась — звон и обратно на полянку. Паузы «скажи вместе со мной» записаны в самом видео.

object CartoonsData {
    private const val CDN = "https://d2ol7oe51mr4n9.cloudfront.net/user_3HaMNTOdMMuWYnveub5vigDeECD/"
    data class Toon(val id: String, val titleUz: String, val titleRu: String, val partUz: String, val partRu: String, val src720: String, val src1080: String)

    val realToons = listOf(
        Toon("farm1", "Hayvonlar va ovozlar", "Животные и звуки", "1-qism", "Серия 1",
            CDN + "1fb613f1-a449-4277-b1a1-b819ed3676fc.mp4", CDN + "b5ce8c68-df25-487b-8796-bfe1475c4e9a.mp4"),
    )
}

@SuppressLint("UnsafeOptInUsageError")
@UnstableApi
@Composable
fun CartoonsRoomView(model: AppModel) {
    val context = LocalContext.current
    val toon = CartoonsData.realToons.first()
    val uz = model.lang == Lang.UZ
    var titleOn by remember { mutableStateOf(true) }
    val sound = remember { GameSound(context) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            val big = maxOf(context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels) >= 1700
            setMediaItem(MediaItem.fromUri(if (big) toon.src1080 else toon.src720))
            volume = Loudness.level
            prepare()                                  // грузится, пока висит заставка
        }
    }
    DisposableEffect(Unit) { onDispose { player.release(); sound.stop() } }

    LaunchedEffect(Unit) {
        Live.event("block", "мультик ${toon.id}")
        delay(2200)
        titleOn = false
        player.play()
        var waiting = 0
        while (true) {
            delay(200)
            if (player.volume != Loudness.level) player.volume = Loudness.level   // родитель поменял громкость посреди серии
            if (player.playbackState == Player.STATE_ENDED) break
            if (player.playerError != null) { Live.event("error", "мультик: ${player.playerError?.message}"); break }
            if (player.playbackState == Player.STATE_READY) { waiting = 0; if (!player.playWhenReady) player.play() }
            else if (++waiting > 150) break               // сеть так и не отдала видео
        }
        sound.chime()
        delay(450)
        model.backToGlade()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(titleOn, exit = fadeOut(tween(600))) {
            BoxWithConstraints(
                Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF6A3FB3), Color(0xFF1D0F3A)))),
                contentAlignment = Alignment.Center,
            ) {
                val size = (maxWidth.value * 0.05f).coerceIn(28f, 64f)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("🎬", fontSize = size.sp)
                    Text(if (uz) toon.titleUz else toon.titleRu, fontSize = size.sp, fontWeight = FontWeight.Black, color = Color.White)
                    Text(if (uz) toon.partUz else toon.partRu, fontSize = (size * 0.5f).sp, fontWeight = FontWeight.Black, color = Color(0xFFE8D5FF))
                }
            }
        }
    }
}

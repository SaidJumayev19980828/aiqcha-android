package com.aiqcha.kid.ui

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Видео-мишка как на сайте: клип (wave, happy) один раз, потом idle по кругу. Без звука. */
@OptIn(UnstableApi::class)
@Composable
fun VideoBear(clip: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply { volume = 0f }
    }
    LaunchedEffect(clip) {
        player.setMediaItem(MediaItem.fromUri(Uri.parse("asset:///$clip.mp4")))
        player.repeatMode = if (clip == "idle") Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.prepare()
        player.play()
    }
    DisposableEffect(Unit) {
        val back = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && player.repeatMode == Player.REPEAT_MODE_OFF) {
                    player.setMediaItem(MediaItem.fromUri(Uri.parse("asset:///idle.mp4")))
                    player.repeatMode = Player.REPEAT_MODE_ONE
                    player.prepare(); player.play()
                }
            }
        }
        player.addListener(back)
        onDispose { player.removeListener(back); player.release() }
    }
    AndroidView(modifier = modifier, factory = {
        PlayerView(it).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            this.player = player
        }
    })
}

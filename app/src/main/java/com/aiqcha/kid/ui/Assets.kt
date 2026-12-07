package com.aiqcha.kid.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext

/** Картинка из assets по имени файла (как UIImage(named:) в iOS). */
@Composable
fun rememberAsset(name: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(name) {
        try { context.assets.open(name).use { BitmapFactory.decodeStream(it)?.asImageBitmap() } } catch (e: Exception) { null }
    }
}

@Composable
fun AssetImage(name: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit) {
    val bitmap = rememberAsset(name) ?: return
    Image(bitmap, contentDescription = null, modifier = modifier, contentScale = scale)
}

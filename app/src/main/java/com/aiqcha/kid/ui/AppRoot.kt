package com.aiqcha.kid.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Screen

@Composable
fun AppRoot(model: AppModel) {
    // «Назад» из комнаты — на полянку; с полянки и выбора языка ребёнок случайно не выйдет
    BackHandler {
        if (model.screen is Screen.Room) model.backToGlade()
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedContent(targetState = model.screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
            when (s) {
                Screen.Language -> LanguageScreen(model)
                Screen.Glade -> GladeScreen(model)
                is Screen.Room -> RoomScreen(model, s.portal)
            }
        }
    }
}

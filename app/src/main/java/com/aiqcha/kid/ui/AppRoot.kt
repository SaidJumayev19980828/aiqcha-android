package com.aiqcha.kid.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.aiqcha.kid.AppModel
import com.aiqcha.kid.Screen

@Composable
fun AppRoot(model: AppModel) {
    // «Назад» из комнаты — на полянку; с полянки и выбора языка ребёнок случайно не выйдет
    BackHandler {
        if (model.parentsOpen) model.parentsOpen = false
        else if (model.screen is Screen.Room) model.backToGlade()
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AnimatedContent(targetState = model.screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
            when (s) {
                Screen.Language -> LanguageScreen(model)
                Screen.Glade -> GladeScreen(model)
                is Screen.Room -> RoomScreen(model, s.portal)
                Screen.Rest -> RestScreen()
                Screen.Honey -> HoneyScreen(model)
                Screen.Wait -> com.aiqcha.kid.plan.WaitScreen(model)
                is Screen.Plan -> com.aiqcha.kid.plan.PlanScreen(model, s.session)
            }
        }
        // в демо в углу полянки — горшочек мёда: сколько игры на сегодня осталось
        if (model.screen == Screen.Glade && !model.planAccess && !com.aiqcha.kid.net.BearLink.talkOnly) {
            HoneyGauge(Modifier.align(Alignment.TopStart).padding(top = 10.dp, start = 12.dp))
        }
        // уголок для взрослого: подключить Мишку к приложению родителей (держать секунду или три нажатия)
        if (!model.parentsOpen) {
            ParentsCorner(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp)) { model.parentsOpen = true }
        }
        if (model.parentsOpen) ParentsScreen { model.parentsOpen = false }
    }
}

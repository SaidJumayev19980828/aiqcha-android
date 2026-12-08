package com.aiqcha.kid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiqcha.kid.net.BearLink

/**
 * Значок в углу для взрослого: держать секунду или нажать три раза — откроется экран «Для родителей».
 * Ребёнок случайно туда не попадёт.
 */
@Composable
fun ParentsCorner(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    var taps by remember { mutableStateOf(0L to 0) }
    Box(
        modifier.size(64.dp).pointerInput(Unit) {
            detectTapGestures(
                onLongPress = { onOpen() },
                onTap = {
                    val now = System.currentTimeMillis()
                    val count = if (now - taps.first < 600) taps.second + 1 else 1
                    taps = now to count
                    if (count >= 3) onOpen()
                },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.28f)), contentAlignment = Alignment.Center) {
            Text("👪", fontSize = 20.sp)
        }
    }
}

/** Экран «Для родителей»: код для привязки и что подключено. Здесь слова можно — его читает взрослый. */
@Composable
fun ParentsScreen(onClose: () -> Unit) {
    var confirmAgain by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        BearLink.parentsOpened()
        onDispose { BearLink.parentsClosed() }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF15181D)).clickable(enabled = false) {}) {
        Row(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 28.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Для родителей", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black)
                Text("Ota-onalar uchun", color = Color.White.copy(alpha = 0.6f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (BearLink.access == "PLAN" && BearLink.paired) "Режим: занятия по плану · Reja bo‘yicha mashg‘ulotlar"
                    else "Режим: демо, ребёнок сам выбирает портал · Demo",
                    color = Color(0xFFFFD54A), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                )
                if (BearLink.talkOnly) {
                    Text("Включено «только общение» · Faqat suhbat", color = Color(0xFF8FD3FF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Text(help(), color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Color.White).clickable { onClose() }
                        .padding(horizontal = 26.dp, vertical = 11.dp)
                ) { Text("Готово · Tayyor", color = Color(0xFF15181D), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            }
            Column(
                Modifier.width(300.dp).clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.08f)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (val s = BearLink.state) {
                    is BearLink.State.Paired -> {
                        Text("✅", fontSize = 48.sp)
                        Text(if (s.nickname.isEmpty()) "Мишка подключён" else "Мишка подключён: ${s.nickname}",
                            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Text("Мишка № ${BearLink.shortBearId}", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        Box(
                            Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(50))
                                .border(1.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50)).clickable { confirmAgain = true },
                            contentAlignment = Alignment.Center,
                        ) { Text("Подключить заново · Qayta ulash", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                    is BearLink.State.Waiting -> {
                        val code = s.code
                        Text(if (code.length == 6) code.take(3) + " " + code.takeLast(3) else code,
                            color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Black)
                        Text("Код действует 10 минут", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
                    }
                    BearLink.State.Unpaired -> {
                        if (BearLink.offline) {
                            Text("📶", fontSize = 40.sp)
                            Text("Сервер не отвечает. Проверьте интернет.", color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        } else {
                            CircularProgressIndicator(color = Color.White)
                            Text("Получаем код…", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
    if (confirmAgain) {
        AlertDialog(
            onDismissRequest = { confirmAgain = false },
            title = { Text("Подключить заново? · Qayta ulash?") },
            text = { Text("Устройство отвяжется от этого Мишки и покажет новый код.\nQurilma bu Ayiqchadan uziladi va yangi kodni ko‘rsatadi.") },
            confirmButton = { TextButton({ confirmAgain = false; BearLink.pairAgain() }) { Text("Отвязать · Uzish") } },
            dismissButton = { TextButton({ confirmAgain = false }) { Text("Отмена · Bekor qilish") } },
        )
    }
}

private fun help(): String = when (BearLink.state) {
    is BearLink.State.Paired ->
        if (BearLink.access == "PLAN") "Это устройство привязано. Мишка занимается по плану, который вы настроили в приложении «AiQcha для родителей»."
        else "Это устройство привязано. Мишка помнит ребёнка, а в приложении «AiQcha для родителей» видно, о чём они говорили."
    else -> "Откройте приложение «AiQcha для родителей» на своём телефоне, выберите «Подключить Мишку» и введите эти цифры.\n\n" +
        "O‘z telefoningizdagi ota-onalar ilovasida «Ayiqchani ulash»ni tanlang va shu raqamlarni kiriting."
}

/** Мишка отдыхает (пауза от родителя или время сна): тёмная комната, Мишка спит. Слов нет — ребёнок их не читает. */
@Composable
fun RestScreen() {
    Box(Modifier.fillMaxSize()) {
        AssetImage("room.jpg", Modifier.fillMaxSize(), androidx.compose.ui.layout.ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color(0xCC0B1030)))
        Text("🌙", fontSize = 64.sp, modifier = Modifier.align(Alignment.TopEnd).padding(40.dp))
        Bear3D("Idle_9", Modifier.align(Alignment.BottomCenter).size(width = 260.dp, height = 340.dp))
        Text("z z z", color = Color.White.copy(alpha = 0.8f), fontSize = 34.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center).padding(start = 220.dp, bottom = 120.dp))
    }
}

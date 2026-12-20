package com.yola.client

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Violet = Color(0xFF9B6DFF)
private val Background = Color(0xFF100D18)
private val Surface = Color(0xFF211A30)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var overlayEnabled by remember { mutableStateOf(false) }
            var crosshair by remember { mutableStateOf(true) }
            var watermark by remember { mutableStateOf(true) }
            var arrayList by remember { mutableStateOf(true) }
            var language by remember { mutableStateOf("Русский") }

            MaterialTheme(colorScheme = darkColorScheme(
                primary = Violet, background = Background, surface = Surface,
                onPrimary = Color.White, onBackground = Color.White, onSurface = Color.White
            )) {
                Surface(Modifier.fillMaxSize(), color = Background) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Text("YOLA CLIENT", color = Violet, fontSize = 28.sp)
                            Text("Версия 1.0.0 • Bedrock companion", color = Color.LightGray)
                        }
                        item { Section("OVERLAY") {
                            Text("Плавающая кнопка поверх других приложений", color = Color.LightGray)
                            Button(onClick = {
                                if (!Settings.canDrawOverlays(this@MainActivity)) {
                                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:$packageName")))
                                } else {
                                    val intent = Intent(this@MainActivity, OverlayService::class.java)
                                    if (overlayEnabled) stopService(intent) else startService(intent)
                                    overlayEnabled = !overlayEnabled
                                }
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (overlayEnabled) "Отключить overlay" else "Включить overlay")
                            }
                            Text("Для работы Android попросит разрешение «Поверх других приложений».", color = Color.Gray, fontSize = 12.sp)
                        } }
                        item { Section("VISUAL HUD") {
                            SettingRow("Crosshair (экран приложения)", crosshair) { crosshair = it }
                            SettingRow("Watermark", watermark) { watermark = it }
                            SettingRow("ArrayList", arrayList) { arrayList = it }
                            Text("HUD пока отображается только в интерфейсе YOLA. Доступ к игровому кадру и состоянию мира не используется.", color = Color.Gray, fontSize = 12.sp)
                        } }
                        item { Section("SETTINGS") {
                            Text("Язык интерфейса")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("Русский", "English").forEach {
                                    FilterChip(selected = language == it, onClick = { language = it }, label = { Text(it) })
                                }
                            }
                            Text("Minecraft package: com.mojang.minecraftpe", color = Color.Gray, fontSize = 12.sp)
                            Text("Совместимость с конкретной версией игры не проверяется приложением.", color = Color.Gray, fontSize = 12.sp)
                        } }
                        item {
                            Text("YOLA Client — независимый визуальный companion. Не изменяет файлы Minecraft, не использует root, Accessibility, NDK или инъекции.",
                                color = Color.Gray, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = Violet, fontSize = 13.sp)
        content()
    }
}

@Composable
private fun SettingRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

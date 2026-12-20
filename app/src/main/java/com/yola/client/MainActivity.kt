package com.yola.client

import android.content.Intent
import android.net.Uri
import android.os.Build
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
private val Panel = Color(0xFF211A30)
private const val PREFS = "yola_settings"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        setContent {
            var overlayEnabled by remember { mutableStateOf(prefs.getBoolean("service_enabled", false)) }
            var crosshair by remember { mutableStateOf(prefs.getBoolean("crosshair", true)) }
            var watermark by remember { mutableStateOf(prefs.getBoolean("watermark", true)) }
            var arrayList by remember { mutableStateOf(prefs.getBoolean("arraylist", true)) }
            var clock by remember { mutableStateOf(prefs.getBoolean("clock", false)) }
            var battery by remember { mutableStateOf(prefs.getBoolean("battery", false)) }
            var crosshairStyle by remember { mutableStateOf(prefs.getString("crosshair_style", "plus") ?: "plus") }
            var crosshairSize by remember { mutableFloatStateOf(prefs.getFloat("crosshair_size", 1f)) }
            var customLabel by remember { mutableStateOf(prefs.getString("custom_label", "YOLA CLIENT") ?: "YOLA CLIENT") }
            var language by remember { mutableStateOf(prefs.getString("language", "Русский") ?: "Русский") }
            var theme by remember { mutableStateOf(prefs.getString("theme", "purple") ?: "purple") }
            var hudScale by remember { mutableFloatStateOf(prefs.getFloat("hud_scale", 1f)) }
            var hudMargin by remember { mutableFloatStateOf(prefs.getFloat("hud_margin", 14f)) }
            var configMessage by remember { mutableStateOf("") }

            val en = language == "English"
            fun refreshOverlay() {
                if (overlayEnabled) {
                    startService(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_REFRESH))
                }
            }
            fun persistBoolean(key: String, value: Boolean) {
                prefs.edit().putBoolean(key, value).apply()
                refreshOverlay()
            }
            fun startOrStopOverlay() {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    return
                }
                if (overlayEnabled) {
                    stopService(Intent(this@MainActivity, OverlayService::class.java))
                    prefs.edit().putBoolean("service_enabled", false).apply()
                    overlayEnabled = false
                } else {
                    val serviceIntent = Intent(this@MainActivity, OverlayService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
                    else startService(serviceIntent)
                    overlayEnabled = true
                    prefs.edit().putBoolean("service_enabled", true).apply()
                }
            }

            MaterialTheme(colorScheme = darkColorScheme(
                primary = Violet,
                background = Background,
                surface = Panel,
                onPrimary = Color.White,
                onBackground = Color.White,
                onSurface = Color.White
            )) {
                Surface(Modifier.fillMaxSize(), color = Background) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Text("YOLA CLIENT", color = Violet, fontSize = 28.sp)
                            Text(if (en) "Version 1.0.0 • Bedrock companion" else "Версия 1.0.0 • Bedrock companion", color = Color.LightGray)
                            Text(if (en) "Visual companion only — no game data is read." else "Только визуальный companion — данные игры не читаются.",
                                color = Color.Gray, fontSize = 12.sp)
                        }
                        item {
                            Section(if (en) "OVERLAY" else "ОВЕРЛЕЙ") {
                                Text(if (en) "Floating button and HUD above other apps" else "Плавающая кнопка и HUD поверх приложений", color = Color.LightGray)
                                Button(onClick = { startOrStopOverlay() }, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        if (!Settings.canDrawOverlays(this@MainActivity))
                                            if (en) "Grant overlay permission" else "Выдать разрешение overlay"
                                        else if (overlayEnabled)
                                            if (en) "Stop overlay" else "Отключить overlay"
                                        else if (en) "Start overlay" else "Включить overlay"
                                    )
                                }
                                Text(
                                    if (en) "Android requires the «Display over other apps» permission." else "Android запросит разрешение «Поверх других приложений».",
                                    color = Color.Gray, fontSize = 12.sp
                                )
                            }
                        }
                        item {
                            Section(if (en) "VISUAL HUD" else "ВИЗУАЛЬНЫЙ HUD") {
                                SettingRow("Crosshair", crosshair) {
                                    crosshair = it
                                    persistBoolean("crosshair", it)
                                }
                                SettingRow("Watermark", watermark) {
                                    watermark = it
                                    persistBoolean("watermark", it)
                                }
                                SettingRow("ArrayList", arrayList) {
                                    arrayList = it
                                    persistBoolean("arraylist", it)
                                }
                                Text(
                                    if (en) "These widgets are drawn by Android as non-touchable overlays. They do not inspect Minecraft or alter its files."
                                    else "Эти элементы рисуются Android как прозрачные для касаний оверлеи. Они не анализируют Minecraft и не меняют его файлы.",
                                    color = Color.Gray, fontSize = 12.sp
                                )
                            }
                        }
                        item {
                            Section(if (en) "HUD EDITOR" else "РЕДАКТОР HUD") {
                                Text(if (en) "HUD size" else "Размер HUD")
                                Text("${(hudScale * 100).toInt()}%", color = Violet)
                                Slider(
                                    value = hudScale,
                                    onValueChange = {
                                        hudScale = it
                                        prefs.edit().putFloat("hud_scale", it).apply()
                                        refreshOverlay()
                                    },
                                    valueRange = 0.6f..1.8f
                                )
                                Text(if (en) "Side margin" else "Отступ от края")
                                Text("${hudMargin.toInt()} dp", color = Violet)
                                Slider(
                                    value = hudMargin,
                                    onValueChange = {
                                        hudMargin = it
                                        prefs.edit().putFloat("hud_margin", it).apply()
                                        refreshOverlay()
                                    },
                                    valueRange = 0f..48f
                                )
                                Text(
                                    if (en) "Drag the Y button to move it. HUD size and edge spacing are saved automatically."
                                    else "Перетаскивай кнопку Y, чтобы переместить её. Размер HUD и отступы сохраняются автоматически.",
                                    color = Color.Gray, fontSize = 12.sp
                                )
                            }
                        }
                        item {
                            Section(if (en) "THEMES" else "ТЕМЫ") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("purple", "blue", "red", "green", "amber").forEach { item ->
                                        FilterChip(
                                            selected = theme == item,
                                            onClick = {
                                                theme = item
                                                prefs.edit().putString("theme", item).apply()
                                                refreshOverlay()
                                            },
                                            label = { Text(
                                                when (item) {
                                                    "blue" -> if (en) "Blue" else "Синяя"
                                                    "red" -> if (en) "Red" else "Красная"
                                                    else -> if (en) "Purple" else "Фиолетовая"
                                                }
                                            ) }
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            Section(if (en) "CONFIGURATION" else "КОНФИГУРАЦИЯ") {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = {
                                            getSharedPreferences("yola_config", MODE_PRIVATE).edit()
                                                .putBoolean("crosshair", crosshair)
                                                .putBoolean("watermark", watermark)
                                                .putBoolean("arraylist", arrayList)
                                                .putString("theme", theme)
                                                .putFloat("hud_scale", hudScale)
                                                .putFloat("hud_margin", hudMargin)
                                                .apply()
                                            configMessage = if (en) "Configuration saved on this device." else "Конфигурация сохранена на устройстве."
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text(if (en) "Save" else "Сохранить") }
                                    OutlinedButton(
                                        onClick = {
                                            val saved = getSharedPreferences("yola_config", MODE_PRIVATE)
                                            crosshair = saved.getBoolean("crosshair", crosshair)
                                            watermark = saved.getBoolean("watermark", watermark)
                                            arrayList = saved.getBoolean("arraylist", arrayList)
                                            theme = saved.getString("theme", theme) ?: theme
                                            hudScale = saved.getFloat("hud_scale", hudScale)
                                            hudMargin = saved.getFloat("hud_margin", hudMargin)
                                            prefs.edit()
                                                .putBoolean("crosshair", crosshair)
                                                .putBoolean("watermark", watermark)
                                                .putBoolean("arraylist", arrayList)
                                                .putString("theme", theme)
                                                .putFloat("hud_scale", hudScale)
                                                .putFloat("hud_margin", hudMargin)
                                                .apply()
                                            refreshOverlay()
                                            configMessage = if (en) "Configuration loaded." else "Конфигурация загружена."
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text(if (en) "Load" else "Загрузить") }
                                }
                                if (configMessage.isNotEmpty()) Text(configMessage, color = Violet, fontSize = 12.sp)
                                Text(
                                    if (en) "The default configuration is stored locally; no account or cloud sync is used."
                                    else "Конфигурация хранится локально; аккаунт и облачная синхронизация не используются.",
                                    color = Color.Gray, fontSize = 12.sp
                                )
                            }
                        }
                        item {
                            Section(if (en) "APP SETTINGS" else "НАСТРОЙКИ ПРИЛОЖЕНИЯ") {
                                Text(if (en) "Language" else "Язык")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("Русский", "English").forEach {
                                        FilterChip(
                                            selected = language == it,
                                            onClick = {
                                                language = it
                                                prefs.edit().putString("language", it).apply()
                                            },
                                            label = { Text(it) }
                                        )
                                    }
                                }
                                Text("Minecraft package: com.mojang.minecraftpe", color = Color.Gray, fontSize = 12.sp)
                                Text(
                                    if (en) "Compatibility with a specific Minecraft version has not been verified."
                                    else "Совместимость с конкретной версией Minecraft не подтверждена.",
                                    color = Color.Gray, fontSize = 12.sp
                                )
                            }
                        }
                        item {
                            Text(
                                if (en) "YOLA Client is an independent visual companion. It does not use root, Accessibility services, NDK, injection, or game-memory access."
                                else "YOLA Client — независимый визуальный companion. Не использует root, Accessibility, NDK, инъекции или доступ к памяти игры.",
                                color = Color.Gray, fontSize = 12.sp
                            )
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
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(16.dp),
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

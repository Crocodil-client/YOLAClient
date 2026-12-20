package com.yola.client

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val PREFS = "yola_settings"
private val Bg = Color(0xFF0D0A14)
private val Panel = Color(0xFF1B1528)
private val Muted = Color(0xFFAAA0BC)

private fun themeColor(theme: String): Color = when (theme) {
    "blue" -> Color(0xFF5596FF)
    "red" -> Color(0xFFF05C79)
    "green" -> Color(0xFF49C99A)
    "amber" -> Color(0xFFFFB84D)
    else -> Color(0xFFAA7AFF)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        setContent {
            YolaApp(
                prefs = prefs,
                canDrawOverlay = { Settings.canDrawOverlays(this@MainActivity) },
                requestOverlay = {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                },
                startOverlay = {
                    prefs.edit().putBoolean("service_enabled", true).apply()
                    val intent = Intent(this@MainActivity, OverlayService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                },
                stopOverlay = {
                    prefs.edit().putBoolean("service_enabled", false).apply()
                    stopService(Intent(this@MainActivity, OverlayService::class.java))
                },
                refreshOverlay = {
                    if (Settings.canDrawOverlays(this@MainActivity) && prefs.getBoolean("service_enabled", false)) {
                        val refreshIntent = Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_REFRESH)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(refreshIntent) else startService(refreshIntent)
                    }
                }
            )
        }
    }
}

@Composable
private fun YolaApp(
    prefs: android.content.SharedPreferences,
    canDrawOverlay: () -> Boolean,
    requestOverlay: () -> Unit,
    startOverlay: () -> Unit,
    stopOverlay: () -> Unit,
    refreshOverlay: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var overlayEnabled by remember { mutableStateOf(prefs.getBoolean("service_enabled", false)) }
    var crosshair by remember { mutableStateOf(prefs.getBoolean("crosshair", true)) }
    var watermark by remember { mutableStateOf(prefs.getBoolean("watermark", true)) }
    var arrayList by remember { mutableStateOf(prefs.getBoolean("arraylist", true)) }
    var clock by remember { mutableStateOf(prefs.getBoolean("clock", false)) }
    var battery by remember { mutableStateOf(prefs.getBoolean("battery", false)) }
    var compass by remember { mutableStateOf(prefs.getBoolean("compass", false)) }
    var date by remember { mutableStateOf(prefs.getBoolean("date", false)) }
    var deviceInfo by remember { mutableStateOf(prefs.getBoolean("device_info", false)) }
    var stopwatch by remember { mutableStateOf(prefs.getBoolean("stopwatch", false)) }
    var editMode by remember { mutableStateOf(prefs.getBoolean("hud_edit_mode", false)) }
    var floatingButton by remember { mutableStateOf(prefs.getBoolean("show_floating_button", true)) }
    var profile by remember { mutableStateOf("profile_1") }
    var crosshairStyle by remember { mutableStateOf(prefs.getString("crosshair_style", "plus") ?: "plus") }
    var crosshairSize by remember { mutableFloatStateOf(prefs.getFloat("crosshair_size", 1f)) }
    var crosshairColor by remember { mutableStateOf(prefs.getString("crosshair_color", "accent") ?: "accent") }
    var customLabel by remember { mutableStateOf(prefs.getString("custom_label", "YOLA CLIENT") ?: "YOLA CLIENT") }
    var language by remember { mutableStateOf(prefs.getString("language", "Русский") ?: "Русский") }
    var theme by remember { mutableStateOf(prefs.getString("theme", "purple") ?: "purple") }
    var hudScale by remember { mutableFloatStateOf(prefs.getFloat("hud_scale", 1f)) }
    var hudMargin by remember { mutableFloatStateOf(prefs.getFloat("hud_margin", 14f)) }
    var panelOpacity by remember { mutableFloatStateOf(prefs.getFloat("hud_opacity", .92f)) }
    var panelRadius by remember { mutableFloatStateOf(prefs.getFloat("panel_radius", 12f)) }
    var hudPanels by remember { mutableStateOf(prefs.getBoolean("hud_panels", true)) }
    var crosshairGlow by remember { mutableStateOf(prefs.getBoolean("crosshair_glow", true)) }
    var message by remember { mutableStateOf("") }

    val en = language == "English"
    val accent = themeColor(theme)

    fun refresh() = refreshOverlay()
    fun saveBool(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        refresh()
    }
    fun saveFloat(key: String, value: Float) {
        prefs.edit().putFloat(key, value).apply()
    }
    fun saveProfile(slot: String) {
        val editor = prefs.edit()
            .putBoolean(slot + "_crosshair", crosshair).putBoolean(slot + "_watermark", watermark)
            .putBoolean(slot + "_arraylist", arrayList).putBoolean(slot + "_clock", clock)
            .putBoolean(slot + "_battery", battery).putBoolean(slot + "_compass", compass)
            .putBoolean(slot + "_date", date).putBoolean(slot + "_device_info", deviceInfo)
            .putBoolean(slot + "_stopwatch", stopwatch).putString(slot + "_theme", theme)
            .putString(slot + "_crosshair_style", crosshairStyle).putString(slot + "_crosshair_color", crosshairColor)
            .putFloat(slot + "_crosshair_size", crosshairSize).putString(slot + "_custom_label", customLabel)
            .putFloat(slot + "_hud_scale", hudScale).putFloat(slot + "_hud_margin", hudMargin)
            .putFloat(slot + "_hud_opacity", panelOpacity).putFloat(slot + "_panel_radius", panelRadius)
            .putBoolean(slot + "_hud_panels", hudPanels).putBoolean(slot + "_crosshair_glow", crosshairGlow)
            .putBoolean(slot + "_hud_edit_mode", editMode)
            .putBoolean(slot + "_show_floating_button", floatingButton)

        val widgetKeys = listOf("watermark", "clock", "date", "battery", "compass", "device_info", "stopwatch", "arraylist", "crosshair")
        widgetKeys.forEach { key ->
            listOf("x", "y").forEach { axis ->
                val sourceKey = "pos_" + key + "_" + axis
                if (prefs.contains(sourceKey)) editor.putInt(slot + "_" + sourceKey, prefs.getInt(sourceKey, 0))
                else editor.remove(slot + "_" + sourceKey)
            }
        }
        listOf("button_x", "button_y").forEach { sourceKey ->
            if (prefs.contains(sourceKey)) editor.putInt(slot + "_" + sourceKey, prefs.getInt(sourceKey, 0))
            else editor.remove(slot + "_" + sourceKey)
        }
        editor.apply()
        message = if (en) "Saved " + slot.uppercase() else "Сохранён " + slot.uppercase()
    }
    fun loadProfile(slot: String) {
        crosshair = prefs.getBoolean(slot + "_crosshair", crosshair)
        watermark = prefs.getBoolean(slot + "_watermark", watermark)
        arrayList = prefs.getBoolean(slot + "_arraylist", arrayList)
        clock = prefs.getBoolean(slot + "_clock", clock)
        battery = prefs.getBoolean(slot + "_battery", battery)
        compass = prefs.getBoolean(slot + "_compass", compass)
        date = prefs.getBoolean(slot + "_date", date)
        deviceInfo = prefs.getBoolean(slot + "_device_info", deviceInfo)
        stopwatch = prefs.getBoolean(slot + "_stopwatch", stopwatch)
        theme = prefs.getString(slot + "_theme", theme) ?: theme
        crosshairStyle = prefs.getString(slot + "_crosshair_style", crosshairStyle) ?: crosshairStyle
        crosshairColor = prefs.getString(slot + "_crosshair_color", crosshairColor) ?: crosshairColor
        crosshairSize = prefs.getFloat(slot + "_crosshair_size", crosshairSize)
        customLabel = prefs.getString(slot + "_custom_label", customLabel) ?: customLabel
        hudScale = prefs.getFloat(slot + "_hud_scale", hudScale)
        hudMargin = prefs.getFloat(slot + "_hud_margin", hudMargin)
        panelOpacity = prefs.getFloat(slot + "_hud_opacity", panelOpacity)
        panelRadius = prefs.getFloat(slot + "_panel_radius", panelRadius)
        hudPanels = prefs.getBoolean(slot + "_hud_panels", hudPanels)
        crosshairGlow = prefs.getBoolean(slot + "_crosshair_glow", crosshairGlow)
        editMode = prefs.getBoolean(slot + "_hud_edit_mode", editMode)
        floatingButton = prefs.getBoolean(slot + "_show_floating_button", floatingButton)

        val editor = prefs.edit().putBoolean("crosshair", crosshair).putBoolean("watermark", watermark)
            .putBoolean("arraylist", arrayList).putBoolean("clock", clock).putBoolean("battery", battery)
            .putBoolean("compass", compass).putBoolean("date", date).putBoolean("device_info", deviceInfo)
            .putBoolean("stopwatch", stopwatch).putString("theme", theme)
            .putString("crosshair_style", crosshairStyle).putString("crosshair_color", crosshairColor)
            .putFloat("crosshair_size", crosshairSize).putString("custom_label", customLabel)
            .putFloat("hud_scale", hudScale).putFloat("hud_margin", hudMargin)
            .putFloat("hud_opacity", panelOpacity).putFloat("panel_radius", panelRadius)
            .putBoolean("hud_panels", hudPanels).putBoolean("crosshair_glow", crosshairGlow)
            .putBoolean("hud_edit_mode", editMode).putBoolean("show_floating_button", floatingButton)

        val widgetKeys = listOf("watermark", "clock", "date", "battery", "compass", "device_info", "stopwatch", "arraylist", "crosshair")
        widgetKeys.forEach { key ->
            listOf("x", "y").forEach { axis ->
                val targetKey = "pos_" + key + "_" + axis
                val profileKey = slot + "_" + targetKey
                if (prefs.contains(profileKey)) editor.putInt(targetKey, prefs.getInt(profileKey, 0))
                else editor.remove(targetKey)
            }
        }
        listOf("button_x", "button_y").forEach { targetKey ->
            val profileKey = slot + "_" + targetKey
            if (prefs.contains(profileKey)) editor.putInt(targetKey, prefs.getInt(profileKey, 0))
            else editor.remove(targetKey)
        }
        editor.apply()
        message = if (en) "Loaded " + slot.uppercase() else "Загружен " + slot.uppercase()
        refresh()
    }
    fun applyPreset(preset: String) {
        when (preset) {
            "minimal" -> {
                crosshair = true; watermark = true; arrayList = false; clock = false; battery = false; compass = false
                theme = "purple"; hudScale = .9f; hudPanels = false
            }
            "classic" -> {
                crosshair = true; watermark = true; arrayList = true; clock = false; battery = false; compass = false
                theme = "blue"; hudScale = 1f; hudPanels = true
            }
            else -> {
                crosshair = true; watermark = true; arrayList = true; clock = true; battery = true; compass = true
                theme = "amber"; hudScale = 1.1f; hudPanels = true
            }
        }
        prefs.edit().putBoolean("crosshair", crosshair).putBoolean("watermark", watermark)
            .putBoolean("arraylist", arrayList).putBoolean("clock", clock).putBoolean("battery", battery)
            .putBoolean("compass", compass).putString("theme", theme).putFloat("hud_scale", hudScale)
            .putBoolean("hud_panels", hudPanels).apply()
        message = if (en) "Preset applied." else "Пресет применён."
        refresh()
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accent, secondary = accent.copy(alpha = .75f), background = Bg,
            surface = Panel, onPrimary = Color.White, onBackground = Color.White, onSurface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF151020), contentColor = Color.White) {
                    val labels = if (en) listOf("Home", "HUD", "Style", "Settings") else listOf("Главная", "HUD", "Стиль", "Настройки")
                    val icons = listOf("⌂", "✣", "✧", "⚙")
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Text(icons[index], fontSize = 19.sp) },
                            label = { Text(label, fontSize = 10.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = accent, selectedTextColor = accent,
                                indicatorColor = accent.copy(alpha = .16f),
                                unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0xFF171025), Bg, Color(0xFF09070F))))
                    .padding(innerPadding)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(accent, accent.copy(alpha = .38f)))),
                        contentAlignment = Alignment.Center
                    ) { Text("Y", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Color.White) }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text("YOLA CLIENT", fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                        Text("VISUAL COMPANION  •  v1.0.0", fontSize = 9.sp, color = Muted, letterSpacing = 1.sp)
                    }
                    Box(
                        Modifier.clip(CircleShape).background((if (overlayEnabled) Color(0xFF42C995) else Color(0xFF6E657C)).copy(alpha = .16f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(if (overlayEnabled) "● LIVE" else "○ OFF", color = if (overlayEnabled) Color(0xFF67E0B0) else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    item { HeroCard(accent, overlayEnabled, en) }
                    when (tab) {
                        0 -> {
                            item {
                                SectionCard(if (en) "OVERLAY CONTROL" else "УПРАВЛЕНИЕ OVERLAY", accent) {
                                    Text(if (en) "Floating Y button, compact ClickGUI and on-screen HUD." else "Плавающая кнопка Y, компактный ClickGUI и HUD поверх экрана.", color = Muted, fontSize = 12.sp)
                                    Button(
                                        onClick = {
                                            if (!canDrawOverlay()) requestOverlay()
                                            else {
                                                if (overlayEnabled) stopOverlay() else startOverlay()
                                                overlayEnabled = !overlayEnabled
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                                    ) {
                                        Text(
                                            if (!canDrawOverlay()) { if (en) "ALLOW DISPLAY OVER OTHER APPS" else "РАЗРЕШИТЬ ПОВЕРХ ДРУГИХ ПРИЛОЖЕНИЙ" }
                                            else if (overlayEnabled) { if (en) "STOP OVERLAY" else "ОСТАНОВИТЬ OVERLAY" }
                                            else { if (en) "START OVERLAY" else "ЗАПУСТИТЬ OVERLAY" },
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            item {
                                SectionCard(if (en) "QUICK PRESETS" else "БЫСТРЫЕ ПРЕСЕТЫ", accent) {
                                    Text(if (en) "One tap changes modules and colors." else "Одним нажатием меняются модули и оформление.", color = Muted, fontSize = 12.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        PresetButton(if (en) "Minimal" else "Минимал", accent, Modifier.weight(1f)) { applyPreset("minimal") }
                                        PresetButton(if (en) "Classic" else "Классика", accent, Modifier.weight(1f)) { applyPreset("classic") }
                                        PresetButton(if (en) "Streamer" else "Стример", accent, Modifier.weight(1f)) { applyPreset("streamer") }
                                    }
                                    if (message.isNotEmpty()) Text(message, color = accent, fontSize = 11.sp)
                                }
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    StatCard("9", if (en) "HUD widgets" else "HUD-модулей", accent, Modifier.weight(1f))
                                    StatCard("5", if (en) "Color themes" else "Цветовых тем", accent, Modifier.weight(1f))
                                    StatCard("2", if (en) "Languages" else "Языка", accent, Modifier.weight(1f))
                                }
                            }
                            item {
                                SectionCard(if (en) "FEATURE NOTE" else "ВАЖНО О ФУНКЦИЯХ", accent) {
                                    Text(
                                        if (en) "YOLA is an Android visual companion. It does not read Minecraft memory or game state. Clock, compass and battery are real Android device information."
                                        else "YOLA — визуальный companion для Android. Он не читает память или состояние Minecraft. Часы, компас и батарея показывают реальные данные устройства.",
                                        color = Muted, fontSize = 12.sp
                                    )
                                }
                            }
                        }
                        1 -> {
                            item {
                                SectionCard(if (en) "HUD MODULES" else "МОДУЛИ HUD", accent) {
                                    ModuleSwitch("Crosshair", if (en) "Center-screen reticle" else "Прицел по центру экрана", crosshair, accent) { crosshair = it; saveBool("crosshair", it) }
                                    ModuleSwitch("Watermark", if (en) "Custom corner label" else "Своя подпись в углу", watermark, accent) { watermark = it; saveBool("watermark", it) }
                                    ModuleSwitch("ArrayList", if (en) "List of enabled YOLA widgets" else "Список включённых модулей YOLA", arrayList, accent) { arrayList = it; saveBool("arraylist", it) }
                                    ModuleSwitch("Clock", if (en) "Live Android device clock" else "Часы устройства в реальном времени", clock, accent) { clock = it; saveBool("clock", it) }
                                    ModuleSwitch("Battery", if (en) "Android battery percentage" else "Процент заряда Android", battery, accent) { battery = it; saveBool("battery", it) }
                                    ModuleSwitch("Compass", if (en) "Device magnetic heading" else "Направление по датчикам устройства", compass, accent) { compass = it; saveBool("compass", it) }
                                    ModuleSwitch("Date", if (en) "Current device date" else "Текущая дата устройства", date, accent) { date = it; saveBool("date", it) }
                                    ModuleSwitch("Device Info", if (en) "Android RAM and data-volume space" else "Свободная RAM и место на разделе данных Android", deviceInfo, accent) { deviceInfo = it; saveBool("device_info", it) }
                                    ModuleSwitch("Stopwatch", if (en) "Overlay session timer" else "Таймер сессии overlay", stopwatch, accent) { stopwatch = it; saveBool("stopwatch", it) }
                                }
                            }
                            item {
                                SectionCard(if (en) "CROSSHAIR LAB" else "ЛАБОРАТОРИЯ ПРИЦЕЛА", accent) {
                                    Text(if (en) "Shape" else "Форма", color = Muted, fontSize = 12.sp)
                                    ChoiceRow(listOf("plus", "dot", "x", "circle", "square", "diamond"), crosshairStyle, accent) {
                                        crosshairStyle = it; prefs.edit().putString("crosshair_style", it).apply(); refresh()
                                    }
                                    SliderLabel(if (en) "Size" else "Размер", (crosshairSize * 100).toInt().toString() + "%")
                                    Slider(value = crosshairSize, onValueChange = { crosshairSize = it; saveFloat("crosshair_size", it) }, onValueChangeFinished = { refresh() }, valueRange = .5f..2f)
                                    Text(if (en) "Color" else "Цвет", color = Muted, fontSize = 12.sp)
                                    ChoiceRow(listOf("accent", "white", "cyan", "lime", "pink", "gold"), crosshairColor, accent) {
                                        crosshairColor = it; prefs.edit().putString("crosshair_color", it).apply(); refresh()
                                    }
                                    ModuleSwitch(if (en) "Glow effect" else "Свечение", if (en) "Soft glow around the reticle" else "Мягкое свечение вокруг прицела", crosshairGlow, accent) {
                                        crosshairGlow = it; saveBool("crosshair_glow", it)
                                    }
                                }
                            }
                            item {
                                SectionCard(if (en) "HUD LAYOUT" else "РАСПОЛОЖЕНИЕ HUD", accent) {
                                    SliderLabel(if (en) "HUD scale" else "Масштаб HUD", (hudScale * 100).toInt().toString() + "%")
                                    Slider(value = hudScale, onValueChange = { hudScale = it; saveFloat("hud_scale", it) }, onValueChangeFinished = { refresh() }, valueRange = .6f..1.8f)
                                    SliderLabel(if (en) "Screen edge margin" else "Отступ от края", hudMargin.toInt().toString() + " dp")
                                    Slider(value = hudMargin, onValueChange = { hudMargin = it; saveFloat("hud_margin", it) }, onValueChangeFinished = { refresh() }, valueRange = 0f..48f)
                                    Text(
                                        if (en) "Enable HUD edit mode in Style → Panel finish, then drag each widget directly on screen."
                                        else "Включи «Редактор позиций HUD» в разделе «Стиль → Оформление панелей», затем перетаскивай каждый виджет прямо на экране.",
                                        color = Muted, fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        2 -> {
                            item {
                                SectionCard(if (en) "COLOR COLLECTION" else "КОЛЛЕКЦИЯ ЦВЕТОВ", accent) {
                                    val themes = listOf("purple", "blue", "red", "green", "amber")
                                    themes.chunked(3).forEach { group ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            group.forEach { name ->
                                                ThemeTile(name, theme == name, themeColor(name), Modifier.weight(1f)) {
                                                    theme = name; prefs.edit().putString("theme", name).apply(); refresh()
                                                }
                                            }
                                            repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                            item {
                                SectionCard(if (en) "PANEL FINISH" else "ОФОРМЛЕНИЕ ПАНЕЛЕЙ", accent) {
                                    ModuleSwitch(if (en) "HUD glass panels" else "Стеклянные панели HUD", if (en) "Dark translucent backgrounds" else "Тёмный полупрозрачный фон", hudPanels, accent) {
                                        hudPanels = it; saveBool("hud_panels", it)
                                    }
                                    ModuleSwitch(if (en) "HUD edit mode" else "Редактор позиций HUD", if (en) "Drag widgets directly on screen" else "Перетаскивай элементы прямо на экране", editMode, accent) {
                                        editMode = it; saveBool("hud_edit_mode", it)
                                    }
                                    ModuleSwitch(if (en) "Floating Y button" else "Плавающая кнопка Y", if (en) "Show or hide overlay launcher" else "Показывать или скрывать кнопку запуска", floatingButton, accent) {
                                        floatingButton = it; saveBool("show_floating_button", it)
                                    }
                                    SliderLabel(if (en) "Panel opacity" else "Непрозрачность панелей", (panelOpacity * 100).toInt().toString() + "%")
                                    Slider(value = panelOpacity, onValueChange = { panelOpacity = it; saveFloat("hud_opacity", it) }, onValueChangeFinished = { refresh() }, valueRange = .25f..1f)
                                    SliderLabel(if (en) "Corner roundness" else "Скругление углов", panelRadius.toInt().toString() + " dp")
                                    Slider(value = panelRadius, onValueChange = { panelRadius = it; saveFloat("panel_radius", it) }, onValueChangeFinished = { refresh() }, valueRange = 4f..26f)
                                }
                            }
                            item {
                                SectionCard(if (en) "WATERMARK" else "ВОДЯНОЙ ЗНАК", accent) {
                                    OutlinedTextField(
                                        value = customLabel,
                                        onValueChange = { customLabel = it.take(24); prefs.edit().putString("custom_label", customLabel).apply(); refresh() },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(if (en) "Your label (24 chars max)" else "Твоя подпись (до 24 символов)") },
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accent, focusedLabelColor = accent, cursorColor = accent)
                                    )
                                    Text(if (en) "Preview" else "Предпросмотр", color = Muted, fontSize = 11.sp)
                                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF09070F)).padding(14.dp)) {
                                        Text(customLabel.ifBlank { "YOLA CLIENT" }, color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        else -> {
                            item {
                                SectionCard(if (en) "LANGUAGE" else "ЯЗЫК", accent) {
                                    ChoiceRow(listOf("Русский", "English"), language, accent) {
                                        language = it; prefs.edit().putString("language", it).apply()
                                    }
                                }
                            }
                            item {
                                SectionCard(if (en) "CONFIGURATION" else "КОНФИГУРАЦИЯ", accent) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                        Button(
                                            onClick = {
                                                prefs.edit().putBoolean("crosshair", crosshair).putBoolean("watermark", watermark)
                                                    .putBoolean("arraylist", arrayList).putBoolean("clock", clock).putBoolean("battery", battery)
                                                    .putBoolean("compass", compass).putString("crosshair_style", crosshairStyle)
                                                    .putFloat("crosshair_size", crosshairSize).putString("crosshair_color", crosshairColor)
                                                    .putString("custom_label", customLabel).putString("theme", theme)
                                                    .putFloat("hud_scale", hudScale).putFloat("hud_margin", hudMargin)
                                                    .putFloat("hud_opacity", panelOpacity).putFloat("panel_radius", panelRadius)
                                                    .putBoolean("hud_panels", hudPanels).putBoolean("crosshair_glow", crosshairGlow).apply()
                                                message = if (en) "Configuration saved locally." else "Конфигурация сохранена локально."
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(containerColor = accent)
                                        ) { Text(if (en) "SAVE" else "СОХРАНИТЬ") }
                                        OutlinedButton(
                                            onClick = {
                                                crosshair = prefs.getBoolean("crosshair", true)
                                                watermark = prefs.getBoolean("watermark", true)
                                                arrayList = prefs.getBoolean("arraylist", true)
                                                clock = prefs.getBoolean("clock", false)
                                                battery = prefs.getBoolean("battery", false)
                                                compass = prefs.getBoolean("compass", false)
                                                crosshairStyle = prefs.getString("crosshair_style", "plus") ?: "plus"
                                                crosshairSize = prefs.getFloat("crosshair_size", 1f)
                                                crosshairColor = prefs.getString("crosshair_color", "accent") ?: "accent"
                                                customLabel = prefs.getString("custom_label", "YOLA CLIENT") ?: "YOLA CLIENT"
                                                theme = prefs.getString("theme", "purple") ?: "purple"
                                                hudScale = prefs.getFloat("hud_scale", 1f)
                                                hudMargin = prefs.getFloat("hud_margin", 14f)
                                                panelOpacity = prefs.getFloat("hud_opacity", .92f)
                                                panelRadius = prefs.getFloat("panel_radius", 12f)
                                                hudPanels = prefs.getBoolean("hud_panels", true)
                                                crosshairGlow = prefs.getBoolean("crosshair_glow", true)
                                                message = if (en) "Configuration restored." else "Настройки восстановлены."
                                                refresh()
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text(if (en) "LOAD" else "ЗАГРУЗИТЬ") }
                                    }
                                    if (message.isNotEmpty()) Text(message, color = accent, fontSize = 11.sp)
                                }
                            }
                            item {
                                SectionCard(if (en) "PROFILES" else "ПРОФИЛИ", accent) {
                                    Text(if (en) "Save three independent HUD layouts and themes." else "Сохраняй три независимых набора HUD и оформления.", color = Muted, fontSize = 11.sp)
                                    ChoiceRow(listOf("profile_1", "profile_2", "profile_3"), profile, accent) { profile = it }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { saveProfile(profile) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = accent)) {
                                            Text(if (en) "SAVE SLOT" else "СОХРАНИТЬ")
                                        }
                                        OutlinedButton(onClick = { loadProfile(profile) }, modifier = Modifier.weight(1f)) {
                                            Text(if (en) "LOAD SLOT" else "ЗАГРУЗИТЬ")
                                        }
                                    }
                                    if (message.isNotEmpty()) Text(message, color = accent, fontSize = 11.sp)
                                }
                            }
                            item {
                                SectionCard(if (en) "MAINTENANCE" else "СБРОС И ИНФОРМАЦИЯ", accent) {
                                    OutlinedButton(onClick = {
                                        prefs.edit().remove("button_x").remove("button_y").apply()
                                        refresh()
                                        message = if (en) "Floating button position reset." else "Позиция плавающей кнопки сброшена."
                                    }, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (en) "RESET FLOATING BUTTON POSITION" else "СБРОСИТЬ ПОЗИЦИЮ КНОПКИ")
                                    }
                                    OutlinedButton(onClick = {
                                        val editor = prefs.edit().remove("button_x").remove("button_y")
                                        listOf("watermark", "clock", "date", "battery", "compass", "device_info", "stopwatch", "arraylist", "crosshair")
                                            .forEach { key ->
                                                editor.remove("pos_" + key + "_x").remove("pos_" + key + "_y")
                                            }
                                        editor.apply()
                                        refresh()
                                        message = if (en) "All HUD widget positions reset." else "Позиции всех HUD-виджетов сброшены."
                                    }, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (en) "RESET ALL HUD POSITIONS" else "СБРОСИТЬ ВСЕ ПОЗИЦИИ HUD")
                                    }
                                    Text("Minecraft package: com.mojang.minecraftpe", color = Muted, fontSize = 11.sp)
                                    Text(
                                        if (en) "No root, Accessibility, NDK, injection or Minecraft memory access. Overlay availability depends on Android and device policies."
                                        else "Без root, Accessibility, NDK, инъекций и доступа к памяти Minecraft. Работа overlay зависит от ограничений Android и устройства.",
                                        color = Muted, fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCard(accent: Color, active: Boolean, en: Boolean) {
    Card(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF211832))) {
        Column(
            Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(accent.copy(alpha = .28f), Color(0xFF211832), Color(0xFF171123)))).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(if (en) "YOUR VISUAL SPACE" else "ТВОЁ ВИЗУАЛЬНОЕ ПРОСТРАНСТВО", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("YOLA", fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Text(if (en) "Customize your overlay. Make it yours." else "Настраивай HUD. Создай свой стиль.", color = Color(0xFFD6CDE4), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                SmallTag(if (active) "OVERLAY ACTIVE" else "READY", if (active) Color(0xFF43D39A) else accent)
                SmallTag("BEDROCK COMPANION", Color(0xFFC6B7E5))
            }
        }
    }
}

@Composable
private fun SmallTag(text: String, color: Color) {
    Box(Modifier.clip(CircleShape).background(color.copy(alpha = .14f)).padding(horizontal = 9.dp, vertical = 5.dp)) {
        Text(text, color = color, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = .5.sp)
    }
}

@Composable
private fun SectionCard(title: String, accent: Color, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(19.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(15.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
                Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
            }
            content()
        }
    }
}

@Composable
private fun ModuleSwitch(title: String, subtitle: String, checked: Boolean, accent: Color, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF241D33)).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent))
    }
}

@Composable
private fun PresetButton(text: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.height(42.dp), contentPadding = PaddingValues(horizontal = 4.dp), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, accent.copy(alpha = .65f))) {
        Text(text, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun StatCard(value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(13.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = accent, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text(label, color = Muted, fontSize = 9.sp)
        }
    }
}

@Composable
private fun ChoiceRow(options: List<String>, selected: String, accent: Color, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(option.uppercase(), fontSize = 10.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = .24f), selectedLabelColor = Color.White, labelColor = Muted)
            )
        }
    }
}

@Composable
private fun ThemeTile(name: String, selected: Boolean, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier.height(74.dp), shape = RoundedCornerShape(14.dp), color = if (selected) color.copy(alpha = .18f) else Color(0xFF241D33), border = if (selected) BorderStroke(1.dp, color) else null) {
        Column(Modifier.fillMaxSize().padding(9.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(color))
            Spacer(Modifier.height(5.dp))
            Text(name.uppercase(), color = if (selected) color else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SliderLabel(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontSize = 11.sp)
        Text(value, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

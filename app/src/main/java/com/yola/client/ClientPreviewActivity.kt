package com.yola.client

import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.content.Context
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject

private val PreviewBg = Color(0xFF0C0913)
private val PreviewPanel = Color(0xFF191326)
private val PreviewMuted = Color(0xFFB4A9C5)
private val PreviewAccent = Color(0xFFAE80FF)
private val PreviewGreen = Color(0xFF70E0AD)

class ClientPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val modulePrefs = getSharedPreferences("yola_module_profile", MODE_PRIVATE)
        val previewPrefs = getSharedPreferences("yola_preview_settings", MODE_PRIVATE)
        val enabled = readEnabledModules(modulePrefs.getString("profile_json", null))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = PreviewAccent, background = PreviewBg, surface = PreviewPanel, onSurface = Color.White)) {
                ClientPreviewScreen(enabled, previewPrefs) { finish() }
            }
        }
    }

    private fun readEnabledModules(json: String?): Set<String> {
        if (json.isNullOrBlank()) return emptySet()
        return try {
            val entries = JSONObject(json).getJSONArray("modules")
            buildSet {
                for (i in 0 until entries.length()) {
                    val item = entries.getJSONObject(i)
                    if (item.optBoolean("enabled", false)) add(item.getString("id"))
                }
            }
        } catch (_: Exception) { emptySet() }
    }
}

@Composable
private fun ClientPreviewScreen(enabled: Set<String>, prefs: SharedPreferences, onBack: () -> Unit) {
    var x by remember { mutableIntStateOf(prefs.getInt("coordinate_x", 120)) }
    var y by remember { mutableIntStateOf(prefs.getInt("coordinate_y", 64)) }
    var z by remember { mutableIntStateOf(prefs.getInt("coordinate_z", -35)) }
    var armor by remember { mutableIntStateOf(prefs.getInt("armor_demo", 16).coerceIn(0, 20)) }
    var lastKey by remember { mutableStateOf("—") }
    var crosshairSize by remember { mutableFloatStateOf(prefs.getFloat("crosshair_size", 18f).coerceIn(8f, 36f)) }
    var crosshairColor by remember { mutableIntStateOf(prefs.getInt("crosshair_color", Color.White.toArgb())) }
    var preset by remember { mutableStateOf(prefs.getString("preview_performance", "Баланс") ?: "Баланс") }
    val clicks = remember { mutableStateListOf<Long>() }
    var cps by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val refreshHz = remember(context) { screenRefreshRateHz(context) }

    val keyboardFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        keyboardFocusRequester.requestFocus()
        while (true) {
            delay(100)
            val cutoff = SystemClock.elapsedRealtime() - 1000L
            clicks.removeAll { it < cutoff }
            cps = clicks.size
        }
    }

    fun move(key: String) {
        lastKey = key
        when (key) {
            "W" -> z -= 1
            "A" -> x -= 1
            "S" -> z += 1
            "D" -> x += 1
            "Y+" -> y += 1
            "Y-" -> y -= 1
        }
        prefs.edit().putInt("coordinate_x", x).putInt("coordinate_y", y).putInt("coordinate_z", z).apply()
    }

    fun tap() {
        val now = SystemClock.elapsedRealtime()
        clicks.add(now)
        clicks.removeAll { now - it > 1000L }
        cps = clicks.size
    }

    val keyInput = Modifier.focusRequester(keyboardFocusRequester).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) false else {
            val pressed = when (event.key) {
                Key.W -> "W"
                Key.A -> "A"
                Key.S -> "S"
                Key.D -> "D"
                else -> null
            }
            if (pressed == null) false else { move(pressed); true }
        }
    }.focusable()

    Surface(Modifier.fillMaxSize(), color = PreviewBg) {
        Column(
            Modifier.fillMaxSize().then(keyInput).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("YOLA CLIENT LAB", color = PreviewAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Предпросмотр HUD", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black)
                }
                TextButton(onClick = onBack) { Text("НАЗАД", color = Color.White) }
            }

            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PreviewPanel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ТЕСТОВАЯ СЦЕНА", color = PreviewMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Box(Modifier.fillMaxWidth().height(310.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF111A24))) {
                        Canvas(Modifier.fillMaxSize()) {
                            val count = when (preset) { "Экономия" -> 0; "Качество" -> 22; else -> 12 }
                            if (count > 0) {
                                val step = size.width / count
                                for (i in 0..count) {
                                    val pos = i * step
                                    drawLine(Color(0xFF314153).copy(alpha = 0.48f), Offset(pos, 0f), Offset(pos, size.height), 1.dp.toPx())
                                }
                                val rowStep = size.height / (count / 2f)
                                var row = 0f
                                while (row < size.height) {
                                    drawLine(Color(0xFF314153).copy(alpha = 0.38f), Offset(0f, row), Offset(size.width, row), 1.dp.toPx())
                                    row += rowStep
                                }
                            }
                        }
                        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                if ("coordinates" in enabled) Chip("XYZ  $x, $y, $z")
                                if ("fps_hud" in enabled) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Chip(if (refreshHz > 0) "ЭКРАН  $refreshHz Гц" else "Гц недоступны")
                                        Text("это не FPS Minecraft", color = PreviewMuted, fontSize = 8.sp)
                                    }
                                }
                            }
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                if ("crosshair" in enabled) {
                                    Canvas(Modifier.size(58.dp)) {
                                        val cx = size.width / 2f
                                        val cy = size.height / 2f
                                        val arm = crosshairSize.dp.toPx()
                                        val gap = arm * 0.22f
                                        val paint = Color(crosshairColor)
                                        val stroke = 2.dp.toPx()
                                        drawLine(paint, Offset(cx, cy-gap), Offset(cx, cy-arm), stroke, cap = StrokeCap.Round)
                                        drawLine(paint, Offset(cx, cy+gap), Offset(cx, cy+arm), stroke, cap = StrokeCap.Round)
                                        drawLine(paint, Offset(cx-gap, cy), Offset(cx-arm, cy), stroke, cap = StrokeCap.Round)
                                        drawLine(paint, Offset(cx+gap, cy), Offset(cx+arm, cy), stroke, cap = StrokeCap.Round)
                                    }
                                } else Text("YOLA SANDBOX", color = Color.White.copy(alpha = 0.35f), fontSize = 11.sp)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                if ("cps_counter" in enabled) Chip("CPS  $cps")
                                if ("armor_status" in enabled) Chip("БРОНЯ  $armor/20")
                                if ("keystrokes" in enabled) Chip("KEY  $lastKey")
                            }
                        }
                    }
                    Text("Данные сцены демонстрационные. HUD работает только в YOLA и не рисуется поверх Minecraft.", color = PreviewMuted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }

            if ("cps_counter" in enabled) PanelCard("CPS COUNTER") {
                Text("Счётчик нажатий тестовой кнопки за последнюю секунду.", color = PreviewMuted, fontSize = 12.sp)
                Button(::tap, Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = PreviewAccent)) {
                    Text("TAP / CLICK  •  $cps CPS", fontWeight = FontWeight.Bold)
                }
            }

            if ("keystrokes" in enabled || "coordinates" in enabled) PanelCard("УПРАВЛЕНИЕ И КООРДИНАТЫ") {
                Text("Кнопки меняют демо-позицию. Также работают физические клавиши W, A, S, D.", color = PreviewMuted, fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("W", "A", "S", "D").forEach { key -> KeyButton(key) { move(key) } }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("Y+", "Y-").forEach { key -> KeyButton(key) { move(key) } }
                }
                Text("Тестовая позиция: X $x  •  Y $y  •  Z $z", color = Color.White, fontSize = 13.sp)
            }

            if ("armor_status" in enabled) PanelCard("ARMOR STATUS • ДЕМО") {
                Text("Ручное тестовое значение; инвентарь Minecraft не читается.", color = PreviewMuted, fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$armor / 20", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KeyButton("−") { armor = (armor - 1).coerceAtLeast(0); prefs.edit().putInt("armor_demo", armor).apply() }
                        KeyButton("+") { armor = (armor + 1).coerceAtMost(20); prefs.edit().putInt("armor_demo", armor).apply() }
                    }
                }
                Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF332B40))) {
                    Box(Modifier.fillMaxWidth(armor / 20f).height(9.dp).background(PreviewGreen))
                }
            }

            if ("crosshair" in enabled) PanelCard("CROSSHAIR") {
                Text("Размер и цвет прицела применяются к сцене выше.", color = PreviewMuted, fontSize = 12.sp)
                Text("Размер: " + crosshairSize.toInt(), color = Color.White, fontSize = 12.sp)
                Slider(crosshairSize, onValueChange = {
                    crosshairSize = it
                    prefs.edit().putFloat("crosshair_size", it).apply()
                }, valueRange = 8f..36f)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(Color.White, Color(0xFF7CF8B4), Color(0xFFFFD166), Color(0xFFFF6B8A)).forEach { chosen ->
                        Box(Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).background(chosen).clickable {
                            crosshairColor = chosen.toArgb()
                            prefs.edit().putInt("crosshair_color", crosshairColor).apply()
                        })
                    }
                }
            }

            if ("performance_profile" in enabled) PanelCard("PERFORMANCE PROFILE") {
                Text("Меняет плотность графики только в предпросмотре YOLA, не в Minecraft.", color = PreviewMuted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Экономия", "Баланс", "Качество").forEach { option ->
                        Button(onClick = {
                            preset = option
                            prefs.edit().putString("preview_performance", option).apply()
                        }, colors = ButtonDefaults.buttonColors(containerColor = if (preset == option) PreviewAccent else Color(0xFF302640))) {
                            Text(option, fontSize = 10.sp, color = Color.White)
                        }
                    }
                }
            }

            if (enabled.isEmpty()) PanelCard("МОДУЛИ НЕ ВКЛЮЧЕНЫ") {
                Text("Вернись на главный экран YOLA и включи нужные модули в разделе Client Modules.", color = PreviewMuted, fontSize = 12.sp)
            }

            OutlinedButton(
                onClick = {
                    x = 120
                    y = 64
                    z = -35
                    armor = 16
                    lastKey = "—"
                    cps = 0
                    clicks.clear()
                    crosshairSize = 18f
                    crosshairColor = Color.White.toArgb()
                    preset = "Баланс"
                    prefs.edit().clear().apply()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("СБРОСИТЬ ДЕМО-НАСТРОЙКИ")
            }

            Text("РЕЖИМ ЛАБОРАТОРИИ • НЕ ВНУТРИ ИГРЫ", Modifier.fillMaxWidth(), color = PreviewMuted, textAlign = TextAlign.Center, fontSize = 9.sp)
        }
    }
}

@Composable
private fun Chip(value: String) {
    Surface(color = Color(0xCC090B10), shape = RoundedCornerShape(8.dp)) {
        Text(value, Modifier.padding(horizontal = 8.dp, vertical = 6.dp), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PanelCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PreviewPanel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, color = PreviewAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun KeyButton(label: String, onClick: () -> Unit) {
    Box(Modifier.size(width = 44.dp, height = 42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF342746)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}


@Suppress("DEPRECATION")
private fun screenRefreshRateHz(context: Context): Int =
    context.getSystemService(WindowManager::class.java)
        ?.defaultDisplay
        ?.refreshRate
        ?.toInt()
        ?.coerceAtLeast(1)
        ?: 0

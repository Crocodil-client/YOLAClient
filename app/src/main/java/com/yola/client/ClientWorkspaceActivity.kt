package com.yola.client

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

private val WorkspaceBg = Color(0xFF0C0913)
private val WorkspacePanel = Color(0xFF191326)
private val WorkspaceMuted = Color(0xFFB4A9C5)
private val WorkspaceAccent = Color(0xFFAE80FF)
private val WorkspaceGreen = Color(0xFF70E0AD)

private data class WorkspaceModule(
    val id: String,
    val title: String,
    val category: String,
    val description: String,
    val enabled: Boolean
)

private fun readWorkspaceModules(profileJson: String?): List<WorkspaceModule> {
    if (!YolaNativeBridge.isAvailable) return emptyList()

    return try {
        val enabledIds = mutableSetOf<String>()
        if (!profileJson.isNullOrBlank() && YolaNativeBridge.validateProfile(profileJson) == "ok") {
            val savedModules = JSONObject(profileJson).getJSONArray("modules")
            for (index in 0 until savedModules.length()) {
                val item = savedModules.getJSONObject(index)
                if (item.optBoolean("enabled", false)) enabledIds += item.getString("id")
            }
        }

        val catalog = JSONObject(YolaNativeBridge.moduleCatalog()).getJSONArray("modules")
        (0 until catalog.length()).map { index ->
            val item = catalog.getJSONObject(index)
            val id = item.getString("id")
            WorkspaceModule(
                id = id,
                title = item.getString("title"),
                category = item.getString("category"),
                description = item.getString("description"),
                enabled = id in enabledIds
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

class ClientWorkspaceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val modulePreferences = getSharedPreferences("yola_module_profile", MODE_PRIVATE)
        val layoutPreferences = getSharedPreferences("yola_hud_layout", MODE_PRIVATE)
        val previewPreferences = getSharedPreferences("yola_preview_settings", MODE_PRIVATE)
        val profileStore = YolaProfileStore(modulePreferences)
        val initialModules = readWorkspaceModules(profileStore.activeProfileJson())

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = WorkspaceAccent,
                    background = WorkspaceBg,
                    surface = WorkspacePanel,
                    onSurface = Color.White
                )
            ) {
                ClientWorkspaceScreen(
                    initialModules = initialModules,
                    profileStore = profileStore,
                    layoutPreferences = layoutPreferences,
                    previewPreferences = previewPreferences,
                    onBack = { finish() }
                )
            }
        }
    }
}

@Composable
private fun ClientWorkspaceScreen(
    initialModules: List<WorkspaceModule>,
    profileStore: YolaProfileStore,
    layoutPreferences: SharedPreferences,
    previewPreferences: SharedPreferences,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var modules by remember { mutableStateOf(initialModules) }
    var activeTab by remember { mutableStateOf("ClickGUI") }
    var selectedCategory by remember { mutableStateOf("Все") }
    var search by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var layoutResetToken by remember { mutableIntStateOf(0) }
    var profileNames by remember { mutableStateOf(profileStore.profileNames()) }
    var activeProfileName by remember { mutableStateOf(profileStore.activeProfileName()) }
    var newProfileName by remember { mutableStateOf("PvP") }
    var importProfileName by remember { mutableStateOf("Imported") }
    var importProfileJson by remember { mutableStateOf("") }
    var showImportProfile by remember { mutableStateOf(false) }
    var crosshairSize by remember {
        mutableFloatStateOf(
            layoutPreferences.getFloat(
                "crosshair_size",
                previewPreferences.getFloat("crosshair_size", 18f)
            ).coerceIn(8f, 36f)
        )
    }

    fun refreshProfileState() {
        profileNames = profileStore.profileNames()
        activeProfileName = profileStore.activeProfileName()
        modules = readWorkspaceModules(profileStore.activeProfileJson())
    }

    fun saveModules(updated: List<WorkspaceModule>) {
        if (!YolaNativeBridge.isAvailable) {
            message = "Rust-каталог недоступен: изменения не сохранены."
            return
        }

        val previousSettings = try {
            JSONObject(profileStore.activeProfileJson())
        } catch (_: Exception) {
            JSONObject()
        }
        val settingsById = mutableMapOf<String, JSONObject>()
        val previousModules = previousSettings.optJSONArray("modules") ?: JSONArray()
        for (index in 0 until previousModules.length()) {
            val entry = previousModules.optJSONObject(index) ?: continue
            settingsById[entry.optString("id")] = entry.optJSONObject("settings") ?: JSONObject()
        }

        val profile = JSONObject().apply {
            put("schema_version", 1)
            put("modules", JSONArray().apply {
                updated.forEach { module ->
                    put(JSONObject().apply {
                        put("id", module.id)
                        put("enabled", module.enabled)
                        put("settings", settingsById[module.id] ?: JSONObject())
                    })
                }
            })
        }.toString()

        val validation = profileStore.updateActiveProfile(profile)
        if (validation != null) {
            message = "Rust отклонил профиль: " + validation
            return
        }

        modules = updated
        message = "Профиль «" + activeProfileName + "» проверен Rust и сохранён."
    }

    val visibleModules = modules.filter { module ->
        (selectedCategory == "Все" || module.category == selectedCategory) &&
            (search.isBlank() ||
                module.title.contains(search, ignoreCase = true) ||
                module.description.contains(search, ignoreCase = true))
    }

    Surface(Modifier.fillMaxSize(), color = WorkspaceBg) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("YOLA CLIENT", color = WorkspaceAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("ClickGUI + HUD Editor", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black)
                }
                TextButton(onClick = onBack) { Text("НАЗАД", color = Color.White) }
            }

            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = WorkspacePanel),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("ПРОФИЛИ КЛИЕНТА", color = WorkspaceAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("Активен: " + activeProfileName, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(profileNames.size.toString() + "/8", color = WorkspaceMuted, fontSize = 11.sp)
                    }

                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        profileNames.forEach { name ->
                            Button(
                                onClick = {
                                    if (profileStore.selectProfile(name)) {
                                        refreshProfileState()
                                        message = "Загружен профиль «" + name + "»."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (name == activeProfileName) WorkspaceAccent else Color(0xFF302640)
                                )
                            ) {
                                Text(name, color = Color.White, fontSize = 11.sp)
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newProfileName,
                            onValueChange = { newProfileName = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("Новый профиль") }
                        )
                        Button(
                            onClick = {
                                val result = profileStore.createProfile(newProfileName)
                                if (result == null) {
                                    newProfileName = ""
                                    refreshProfileState()
                                    message = "Создан профиль «" + activeProfileName + "» из текущих настроек."
                                } else {
                                    message = "Не удалось создать профиль: " + result
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = WorkspaceAccent)
                        ) {
                            Text("СОЗДАТЬ", color = Color.White, fontSize = 10.sp)
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                if (clipboard == null) {
                                    message = "Буфер обмена недоступен."
                                } else {
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText("YOLA profile", profileStore.exportActiveProfile())
                                    )
                                    message = "JSON профиля скопирован в буфер обмена."
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("ЭКСПОРТ JSON", fontSize = 10.sp) }

                        OutlinedButton(
                            onClick = { showImportProfile = !showImportProfile },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (showImportProfile) "СКРЫТЬ ИМПОРТ" else "ИМПОРТ JSON", fontSize = 10.sp) }

                        OutlinedButton(
                            onClick = {
                                if (profileStore.deleteActiveProfile()) {
                                    refreshProfileState()
                                    message = "Профиль удалён. Активен «" + activeProfileName + "»."
                                } else {
                                    message = "Нельзя удалить последний профиль."
                                }
                            },
                            enabled = profileNames.size > 1,
                            modifier = Modifier.weight(1f)
                        ) { Text("УДАЛИТЬ", fontSize = 10.sp) }
                    }

                    if (showImportProfile) {
                        OutlinedTextField(
                            value = importProfileName,
                            onValueChange = { importProfileName = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Имя импортируемого профиля") }
                        )
                        OutlinedTextField(
                            value = importProfileJson,
                            onValueChange = { importProfileJson = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            label = { Text("Вставь JSON профиля") }
                        )
                        Button(
                            onClick = {
                                val result = profileStore.importProfile(importProfileName, importProfileJson)
                                if (result == null) {
                                    importProfileJson = ""
                                    showImportProfile = false
                                    refreshProfileState()
                                    message = "Профиль «" + activeProfileName + "» импортирован и проверен Rust."
                                } else {
                                    message = "Импорт отклонён: " + result
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = WorkspaceAccent)
                        ) {
                            Text("ПРОВЕРИТЬ И ИМПОРТИРОВАТЬ", color = Color.White)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkspaceTab("ClickGUI", activeTab == "ClickGUI", Modifier.weight(1f)) { activeTab = "ClickGUI" }
                WorkspaceTab("HUD Editor", activeTab == "HUD Editor", Modifier.weight(1f)) { activeTab = "HUD Editor" }
            }

            if (activeTab == "ClickGUI") {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = WorkspacePanel),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("MODULE MANAGER", color = WorkspaceAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text(modules.count { it.enabled }.toString() + " / " + modules.size + " включено", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                            Text("v1", color = WorkspaceMuted, fontSize = 11.sp)
                        }
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Поиск модулей") },
                            colors = androidx.compose.material3.TextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedLabelColor = WorkspaceAccent,
                                unfocusedLabelColor = WorkspaceMuted,
                                focusedIndicatorColor = WorkspaceAccent,
                                unfocusedIndicatorColor = WorkspaceMuted,
                                focusedContainerColor = Color(0xFF100C19),
                                unfocusedContainerColor = Color(0xFF100C19)
                            )
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Все", "HUD", "Visual", "Performance").forEach { category ->
                                Button(
                                    onClick = { selectedCategory = category },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selectedCategory == category) WorkspaceAccent else Color(0xFF302640)
                                    )
                                ) {
                                    Text(category, fontSize = 9.sp, color = Color.White)
                                }
                            }
                        }
                        if (visibleModules.isEmpty()) {
                            Text(
                                if (modules.isEmpty()) "Rust-каталог модулей недоступен." else "Модули не найдены.",
                                color = WorkspaceMuted,
                                fontSize = 12.sp
                            )
                        } else {
                            visibleModules.forEach { module ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(module.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        Text(module.category.uppercase(), color = WorkspaceAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        Text(module.description, color = WorkspaceMuted, fontSize = 11.sp, lineHeight = 15.sp)
                                    }
                                    Switch(
                                        checked = module.enabled,
                                        onCheckedChange = { enabled ->
                                            val updated = modules.map {
                                                if (it.id == module.id) it.copy(enabled = enabled) else it
                                            }
                                            saveModules(updated)
                                        }
                                    )
                                }
                                if (module != visibleModules.last()) {
                                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF302640)))
                                }
                            }
                        }
                    }
                }

                InfoCard(
                    title = "СОСТОЯНИЕ ИНТЕГРАЦИИ",
                    body = "Переключатели сохраняются в профиле Rust и управляют компонентами лаборатории YOLA. Внутриигровой мост Minecraft ещё не подключён, поэтому эти модули пока не работают в самой игре."
                )
            } else {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = WorkspacePanel),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("HUD LAYOUT", color = WorkspaceAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("Перетаскивай элементы по сцене", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Позиции сохраняются автоматически. Элементы показаны как редакторский макет, а не как данные текущего мира Minecraft.",
                            color = WorkspaceMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                        HudEditorCanvas(modules, layoutPreferences, layoutResetToken, crosshairSize)
                        Text("Размер прицела: " + crosshairSize.roundToInt() + " dp", color = Color.White, fontSize = 12.sp)
                        Slider(
                            value = crosshairSize,
                            onValueChange = {
                                crosshairSize = it
                                layoutPreferences.edit().putFloat("crosshair_size", it).apply()
                                previewPreferences.edit().putFloat("crosshair_size", it).apply()
                            },
                            valueRange = 8f..36f
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    layoutPreferences.edit().clear().putFloat("crosshair_size", 18f).apply()
                                    previewPreferences.edit().putFloat("crosshair_size", 18f).apply()
                                    crosshairSize = 18f
                                    layoutResetToken += 1
                                    message = "Раскладка HUD сброшена."
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("СБРОСИТЬ") }
                            Button(
                                onClick = { message = "Раскладка уже сохранена на устройстве." },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = WorkspaceAccent)
                            ) { Text("СОХРАНЕНО", color = Color.White) }
                        }
                    }
                }

                InfoCard(
                    title = "ПОДСКАЗКА",
                    body = "Включи нужные HUD-модули во вкладке ClickGUI. Затем перетащи их на удобные места в этой сцене. Положение каждого виджета хранится отдельно."
                )
            }

            if (message.isNotBlank()) {
                Text(message, color = WorkspaceGreen, fontSize = 11.sp, lineHeight = 16.sp)
            }
            Text(
                "YOLA LAB • ЭТОТ HUD НЕ ОТОБРАЖАЕТСЯ ПОВЕРХ MINECRAFT",
                Modifier.fillMaxWidth(),
                color = WorkspaceMuted,
                textAlign = TextAlign.Center,
                fontSize = 9.sp
            )
        }
    }
}

@Composable
private fun WorkspaceTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) WorkspaceAccent else Color(0xFF302640)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = WorkspacePanel),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = WorkspaceAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(body, color = WorkspaceMuted, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun HudEditorCanvas(
    modules: List<WorkspaceModule>,
    prefs: SharedPreferences,
    resetToken: Int,
    crosshairSize: Float
) {
    val enabledIds = modules.filter { it.enabled }.map { it.id }.toSet()
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(320.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF101821))
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()

        Canvas(Modifier.fillMaxSize()) {
            val grid = 28.dp.toPx()
            var x = 0f
            while (x <= size.width) {
                drawLine(Color(0xFF334354).copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                x += grid
            }
            var y = 0f
            while (y <= size.height) {
                drawLine(Color(0xFF334354).copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                y += grid
            }
            if ("crosshair" in enabledIds) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val arm = crosshairSize.dp.toPx()
                val gap = arm * 0.24f
                val paint = Color.White.copy(alpha = 0.9f)
                val stroke = 2.dp.toPx()
                drawLine(paint, Offset(cx - arm, cy), Offset(cx - gap, cy), stroke, cap = StrokeCap.Round)
                drawLine(paint, Offset(cx + gap, cy), Offset(cx + arm, cy), stroke, cap = StrokeCap.Round)
                drawLine(paint, Offset(cx, cy - arm), Offset(cx, cy - gap), stroke, cap = StrokeCap.Round)
                drawLine(paint, Offset(cx, cy + gap), Offset(cx, cy + arm), stroke, cap = StrokeCap.Round)
            }
        }

        Text(
            "YOLA PREVIEW • DRAG WIDGETS",
            Modifier.align(Alignment.Center).padding(top = 76.dp),
            color = Color.White.copy(alpha = 0.18f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )

        if ("fps_hud" in enabledIds) {
            DraggableHudChip("FPS • НЕТ ДАННЫХ", "fps", 0.03f, 0.05f, widthPx, heightPx, prefs, resetToken)
        }
        if ("coordinates" in enabledIds) {
            DraggableHudChip("XYZ • DEMO", "coordinates", 0.03f, 0.78f, widthPx, heightPx, prefs, resetToken)
        }
        if ("cps_counter" in enabledIds) {
            DraggableHudChip("CPS • DEMO", "cps", 0.70f, 0.78f, widthPx, heightPx, prefs, resetToken)
        }
        if ("keystrokes" in enabledIds) {
            DraggableHudChip("WASD • DEMO", "keys", 0.68f, 0.05f, widthPx, heightPx, prefs, resetToken)
        }
        if ("armor_status" in enabledIds) {
            DraggableHudChip("ARMOR • DEMO", "armor", 0.35f, 0.88f, widthPx, heightPx, prefs, resetToken)
        }
        if (enabledIds.isEmpty()) {
            Text(
                "Включи HUD-модули во вкладке ClickGUI",
                Modifier.align(Alignment.Center).padding(horizontal = 18.dp),
                color = WorkspaceMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DraggableHudChip(
    label: String,
    id: String,
    defaultX: Float,
    defaultY: Float,
    containerWidthPx: Float,
    containerHeightPx: Float,
    prefs: SharedPreferences,
    resetToken: Int
) {
    var x by remember(id, resetToken) { mutableFloatStateOf(prefs.getFloat("hud_" + id + "_x", defaultX).coerceIn(0f, 0.78f)) }
    var y by remember(id, resetToken) { mutableFloatStateOf(prefs.getFloat("hud_" + id + "_y", defaultY).coerceIn(0f, 0.86f)) }
    val latestX by rememberUpdatedState(x)
    val latestY by rememberUpdatedState(y)

    Box(
        Modifier
            .offset { IntOffset((x * containerWidthPx).roundToInt(), (y * containerHeightPx).roundToInt()) }
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xE6090B10))
            .pointerInput(id, containerWidthPx, containerHeightPx) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val nextX = (latestX + dragAmount.x / containerWidthPx.coerceAtLeast(1f)).coerceIn(0f, 0.78f)
                    val nextY = (latestY + dragAmount.y / containerHeightPx.coerceAtLeast(1f)).coerceIn(0f, 0.86f)
                    x = nextX
                    y = nextY
                    prefs.edit()
                        .putFloat("hud_" + id + "_x", nextX)
                        .putFloat("hud_" + id + "_y", nextY)
                        .apply()
                }
            }
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

package com.yola.client

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import java.util.Locale
import java.util.concurrent.Executors
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val MINECRAFT_PACKAGE = "com.mojang.minecraftpe"

private const val MIN_MINECRAFT_RAM_BYTES = 1L * 1024L * 1024L * 1024L
private const val MIN_MINECRAFT_STORAGE_BYTES = 1L * 1024L * 1024L * 1024L
private const val MIN_MINECRAFT_GLES_VERSION = 0x00030001

private val Background = Color(0xFF0C0913)
private val Panel = Color(0xFF191326)
private val Muted = Color(0xFFB4A9C5)
private val Accent = Color(0xFFAE80FF)
private val Success = Color(0xFF68D9A8)

private data class MinecraftInstallation(
    val versionName: String?,
    val versionCode: Long
)

private data class DeviceCompatibility(
    val deviceLabel: String,
    val details: List<String>,
    val warnings: List<String>
)

private data class YolaModule(
    val id: String,
    val title: String,
    val category: String,
    val description: String,
    val enabled: Boolean
)

class MainActivity : ComponentActivity() {
    private var minecraftInstallation by mutableStateOf<MinecraftInstallation?>(null)
    private var statusMessage by mutableStateOf<String?>(null)
    private var deviceCompatibility by mutableStateOf<DeviceCompatibility?>(null)
    private var nativeRuntimeStatus by mutableStateOf("Проверка Rust-ядра...")
    private var modules by mutableStateOf<List<YolaModule>>(emptyList())
    private var moduleMessage by mutableStateOf<String?>(null)
    private var importedGame by mutableStateOf<ImportedMinecraftApk?>(null)
    private var runtimePreflight by mutableStateOf<MinecraftPackagePreflight?>(null)
    private var isImportingGame by mutableStateOf(false)
    private var isRestoringImportedGame by mutableStateOf(false)
    private var waitingForMinecraftReturn = false
    private var launcherSessionMessage by mutableStateOf<String?>(null)
    private val importExecutor = Executors.newSingleThreadExecutor()
    private val gameApkPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importGameApk(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshMinecraftInstallation()
        restoreImportedGame()
        nativeRuntimeStatus = YolaNativeBridge.status()
        loadModuleProfile()

        setContent {
            YolaLauncherApp(
                installation = minecraftInstallation,
                statusMessage = statusMessage,
                launcherSessionMessage = launcherSessionMessage,
                deviceCompatibility = deviceCompatibility,
                nativeRuntimeStatus = nativeRuntimeStatus,
                modules = modules,
                moduleMessage = moduleMessage,
                importedGame = importedGame,
                runtimePreflight = runtimePreflight,
                isImportingGame = isImportingGame,
                isRestoringImportedGame = isRestoringImportedGame,
                onImportGameApk = ::openGameApkPicker,
                onToggleModule = ::toggleModule,
                onLaunchMinecraft = ::launchMinecraft,
                onRefresh = ::refreshMinecraftInstallation,
                onOpenStore = ::openMinecraftStore,
                onOpenPreview = ::openClientPreview
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val returnedFromMinecraft = waitingForMinecraftReturn
        waitingForMinecraftReturn = false
        refreshMinecraftInstallation()
        if (returnedFromMinecraft) {
            launcherSessionMessage =
                "YOLA снова активна. Настройки профиля сохранены; игровой процесс Minecraft в этой версии пока не подключён к YOLA."
        }
    }

    @Suppress("DEPRECATION")
    private fun refreshMinecraftInstallation() {
        minecraftInstallation = try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    MINECRAFT_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                packageManager.getPackageInfo(MINECRAFT_PACKAGE, 0)
            }
            MinecraftInstallation(
                versionName = packageInfo.versionName,
                versionCode = packageInfo.longVersionCode
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        deviceCompatibility = inspectDeviceCompatibility()
        statusMessage = null
    }

    private fun inspectDeviceCompatibility(): DeviceCompatibility {
        val warnings = mutableListOf<String>()
        val activityManager = getSystemService(ActivityManager::class.java)
        var totalMemoryBytes = 0L
        var glVersion = 0

        if (activityManager == null) {
            warnings += "Не удалось определить характеристики устройства."
        } else {
            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            totalMemoryBytes = memoryInfo.totalMem
            if (memoryInfo.totalMem <= MIN_MINECRAFT_RAM_BYTES) {
                warnings += "ОЗУ ниже предварительного порога YOLA в 1 ГиБ; это не официальный системный тест Minecraft."
            }

            glVersion = activityManager.deviceConfigurationInfo.reqGlEsVersion
            if (glVersion < MIN_MINECRAFT_GLES_VERSION) {
                warnings += "Заявленная версия OpenGL ES ниже предварительной цели YOLA 3.1."
            }
        }

        val availableStorage = StatFs(filesDir.absolutePath).availableBytes
        if (availableStorage < MIN_MINECRAFT_STORAGE_BYTES) {
            warnings += "Свободного внутреннего места меньше 1 ГиБ; импорт большого APK может не поместиться."
        }

        val manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL
        val glMajor = glVersion ushr 16
        val glMinor = glVersion and 0xffff
        val details = buildList {
            add("Android API: ${Build.VERSION.SDK_INT} • ${Build.VERSION.RELEASE}")
            add("ABI: ${Build.SUPPORTED_ABIS.take(4).joinToString().ifBlank { "не определены" }}")
            add("OpenGL ES заявлено системой: ${if (glVersion == 0) "не определено" else "$glMajor.$glMinor"}")
            add("Физическая ОЗУ: ${formatGiB(totalMemoryBytes)} ГиБ")
            add("Свободное место YOLA: ${formatGiB(availableStorage)} ГиБ")
        }
        return DeviceCompatibility(
            deviceLabel = "$manufacturer $model",
            details = details,
            warnings = warnings
        )
    }

    private fun formatGiB(bytes: Long): String =
        String.format(Locale.US, "%.2f", bytes.toDouble() / (1024.0 * 1024.0 * 1024.0))

    private fun loadModuleProfile() {
        if (!YolaNativeBridge.isAvailable) {
            modules = emptyList()
            moduleMessage = "Каталог недоступен: Rust-ядро не загрузилось."
            return
        }

        try {
            val catalog = JSONObject(YolaNativeBridge.moduleCatalog())
            val catalogModules = catalog.getJSONArray("modules")
            val preferences = getSharedPreferences("yola_module_profile", MODE_PRIVATE)
            val savedProfile = preferences.getString("profile_json", null)
            val enabledIds = mutableSetOf<String>()

            if (!savedProfile.isNullOrBlank()) {
                val validation = YolaNativeBridge.validateProfile(savedProfile)
                if (validation == "ok") {
                    val profileModules = JSONObject(savedProfile).getJSONArray("modules")
                    for (index in 0 until profileModules.length()) {
                        val entry = profileModules.getJSONObject(index)
                        if (entry.optBoolean("enabled", false)) {
                            enabledIds += entry.getString("id")
                        }
                    }
                } else {
                    moduleMessage = "Сохранённый профиль отклонён Rust: $validation"
                }
            }

            modules = (0 until catalogModules.length()).map { index ->
                val item = catalogModules.getJSONObject(index)
                val id = item.getString("id")
                YolaModule(
                    id = id,
                    title = item.getString("title"),
                    category = item.getString("category"),
                    description = item.getString("description"),
                    enabled = enabledIds.contains(id)
                )
            }
            if (moduleMessage == null) {
                moduleMessage = "Профиль сохранён. Модули доступны в тестовой сцене YOLA."
            }
        } catch (_: Exception) {
            modules = emptyList()
            moduleMessage = "Не удалось прочитать каталог модулей Rust."
        }
    }

    private fun toggleModule(moduleId: String, enabled: Boolean) {
        val updated = modules.map { module ->
            if (module.id == moduleId) module.copy(enabled = enabled) else module
        }
        val profile = JSONObject().apply {
            put("schema_version", 1)
            put("modules", JSONArray().apply {
                updated.forEach { module ->
                    put(JSONObject().apply {
                        put("id", module.id)
                        put("enabled", module.enabled)
                        put("settings", JSONObject())
                    })
                }
            })
        }.toString()

        val validation = YolaNativeBridge.validateProfile(profile)
        if (validation != "ok") {
            moduleMessage = "Rust отклонил профиль: $validation"
            return
        }

        getSharedPreferences("yola_module_profile", MODE_PRIVATE)
            .edit()
            .putString("profile_json", profile)
            .apply()
        modules = updated
        moduleMessage = "Профиль проверен Rust и сохранён. Открой предпросмотр HUD, чтобы проверить модули."
    }

    private fun restoreImportedGame() {
        isRestoringImportedGame = true
        importExecutor.execute {
            val result = runCatching { MinecraftApkImporter.restore(this) }
            val preflight = result.getOrNull()?.let { imported ->
                MinecraftRuntimePreflight.inspect(this, imported)
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    importedGame = result.getOrNull()
                    runtimePreflight = preflight
                    isRestoringImportedGame = false
                    if (result.isFailure) {
                        statusMessage = "Не удалось проверить сохранённый APK: ${result.exceptionOrNull()?.message ?: "ошибка проверки"}"
                    }
                }
            }
        }
    }

    private fun openGameApkPicker() {
        if (isImportingGame) return
        gameApkPicker.launch(
            arrayOf(
                "application/vnd.android.package-archive",
                "application/octet-stream"
            )
        )
    }

    private fun importGameApk(uri: Uri) {
        if (isImportingGame) return
        isImportingGame = true
        statusMessage = "Импорт APK: копирование и проверка архива..."

        importExecutor.execute {
            try {
                val result = MinecraftApkImporter.import(this, uri)
                val preflight = MinecraftRuntimePreflight.inspect(this, result)
                runOnUiThread {
                    importedGame = result
                    runtimePreflight = preflight
                    isImportingGame = false
                    statusMessage = null
                    launcherSessionMessage =
                        "APK Bedrock ${result.versionName} сохранён для статического анализа. Для запуска игры импорт не требуется."
                }
            } catch (error: Exception) {
                runOnUiThread {
                    isImportingGame = false
                    statusMessage = "Импорт не выполнен: ${error.message ?: "неизвестная ошибка"}"
                }
            }
        }
    }

    override fun onDestroy() {
        importExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun launchMinecraft() {
        val launchIntent = packageManager.getLaunchIntentForPackage(MINECRAFT_PACKAGE)
        if (launchIntent == null) {
            waitingForMinecraftReturn = false
            statusMessage = "Minecraft найден, но Android не предоставил экран запуска. Проверьте установку игры."
            return
        }

        try {
            launcherSessionMessage = null
            waitingForMinecraftReturn = true
            startActivity(launchIntent)
            statusMessage = null
        } catch (_: ActivityNotFoundException) {
            waitingForMinecraftReturn = false
            statusMessage = "Android не смог открыть Minecraft. Проверьте, что игра установлена и обновлена."
        } catch (_: SecurityException) {
            waitingForMinecraftReturn = false
            statusMessage = "Android запретил запуск Minecraft. Откройте игру вручную и проверьте её разрешения."
        }
    }

    private fun openClientPreview() {
        startActivity(Intent(this, ClientWorkspaceActivity::class.java))
    }

    private fun openMinecraftStore() {
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=$MINECRAFT_PACKAGE")
        )
        try {
            startActivity(marketIntent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=$MINECRAFT_PACKAGE")
                    )
                )
            } catch (_: ActivityNotFoundException) {
                statusMessage = "Не удалось открыть Google Play на этом устройстве."
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun YolaLauncherApp(
    installation: MinecraftInstallation?,
    statusMessage: String?,
    launcherSessionMessage: String?,
    deviceCompatibility: DeviceCompatibility?,
    nativeRuntimeStatus: String,
    modules: List<YolaModule>,
    moduleMessage: String?,
    importedGame: ImportedMinecraftApk?,
    runtimePreflight: MinecraftPackagePreflight?,
    isImportingGame: Boolean,
    isRestoringImportedGame: Boolean,
    onImportGameApk: () -> Unit,
    onToggleModule: (String, Boolean) -> Unit,
    onLaunchMinecraft: () -> Unit,
    onRefresh: () -> Unit,
    onOpenStore: () -> Unit,
    onOpenPreview: () -> Unit
) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Background,
            surface = Panel,
            onSurface = Color.White
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF1B1328), Background, Color(0xFF08060D))
                        )
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LauncherHeader()

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "MINECRAFT BEDROCK",
                            color = Muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (installation != null) "Игра установлена" else "Игра не найдена",
                                    color = Color.White,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    when {
                                        installation == null -> "Проверьте установку Minecraft из Google Play."
                                        else -> "versionName: ${installation.versionName ?: "не указан"} • versionCode: ${installation.versionCode}"
                                    },
                                    color = Muted,
                                    fontSize = 12.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(30.dp))
                                    .background(
                                        (if (installation != null) Success else Muted)
                                            .copy(alpha = 0.14f)
                                    )
                                    .padding(horizontal = 11.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    if (installation != null) "НАЙДЕНА" else "НЕТ",
                                    color = if (installation != null) Success else Muted,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (installation != null) {
                            Text(
                                "YOLA пока не подтвердила совместимость этой сборки с внутриигровыми функциями. Запуск Minecraft доступен отдельно.",
                                color = Muted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }

                        Button(
                            onClick = if (installation != null) onLaunchMinecraft else onOpenStore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(15.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent)
                        ) {
                            Text(
                                if (installation != null) "ЗАПУСТИТЬ MINECRAFT" else "УСТАНОВИТЬ MINECRAFT",
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                        }

                        OutlinedButton(
                            onClick = onRefresh,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(15.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Text("ПРОВЕРИТЬ УСТАНОВКУ")
                        }

                        Text(
                            "Импорт APK не нужен для запуска. Эта дополнительная функция только сохраняет копию игры и проверяет её структуру; она не подключает модули YOLA к Minecraft.",
                            color = Muted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        OutlinedButton(
                            onClick = onImportGameApk,
                            enabled = !isImportingGame && !isRestoringImportedGame,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(15.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Text(
                                when {
                                    isRestoringImportedGame -> "ПРОВЕРКА СОХРАНЁННОГО APK..."
                                    isImportingGame -> "ИМПОРТ APK..."
                                    else -> "ДОПОЛНИТЕЛЬНО: АНАЛИЗ APK BEDROCK"
                                }
                            )
                        }

                        if (importedGame != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "APK ДЛЯ СТАТИЧЕСКОГО АНАЛИЗА: ${importedGame.buildVersion ?: importedGame.versionName}",
                                    color = Success,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Версия распознана по метаданным APK. Совместимость с YOLA не подтверждена; импорт не влияет на запуск установленной игры.",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                Text(
                                    "ARM64 • ${importedGame.sizeBytes / (1024L * 1024L)} МБ • SHA-256 ${importedGame.sha256.take(16)}…",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "libminecraftpe.so: ${importedGame.gameLibrarySizeBytes / (1024L * 1024L)} МБ • SHA-256 ${importedGame.gameLibrarySha256.take(16)}…",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "Извлечено ARM64-библиотек: ${importedGame.nativeLibraryCount} • ${importedGame.nativeLibraryBytes / (1024L * 1024L)} МБ",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "ELF SONAME: ${importedGame.gameLibrarySoname ?: "не указан"}",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "DT_NEEDED (${importedGame.gameLibraryNeededLibraries.size}): ${importedGame.gameLibraryNeededLibraries.take(5).joinToString(", ")}${if (importedGame.gameLibraryNeededLibraries.size > 5) ", …" else ""}",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                Text(
                                    "ELF .dynsym: ${importedGame.gameLibraryDynamicSymbolCount?.toString() ?: "не найден"} символов • ${importedGame.gameLibraryExportedFunctionSymbols.size} видимых функций",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                val nativeEntrySymbols = importedGame.gameLibraryExportedFunctionSymbols
                                    .filter { it == "JNI_OnLoad" || it == "ANativeActivity_onCreate" || it.startsWith("Java_") }
                                Text(
                                    "Экспортированные JNI/Activity кандидаты: ${nativeEntrySymbols.take(6).joinToString(", ").ifBlank { "не найдены" }}",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                importedGame.gameLibraryDynamicSymbolParseDiagnostic?.let { diagnostic ->
                                    Text(
                                        "ELF .dynsym: $diagnostic",
                                        color = Color(0xFFFFC2CE),
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                                Text(
                                    "Экспорт символа не подтверждает совместимость ABI и не означает, что его можно безопасно вызвать из YOLA.",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                Text(
                                    "План packaged .so: ${importedGame.nativeLoadOrder.take(5).joinToString(" → ")}${if (importedGame.nativeLoadOrder.size > 5) " → …" else ""}",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                Text(
                                    "Не найдены в APK (проверить на устройстве): ${importedGame.nonPackagedDependencies.size}",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                                Text(
                                    "Подпись: ${importedGame.signerSha256?.take(16) ?: "не получена"}…",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                                Text(
                                    if (importedGame.signatureVerifiedAgainstInstalledGame) {
                                        "Подпись совпадает с установленным Minecraft."
                                    } else {
                                        "Подпись не подтверждена установленной игрой. Загрузка нативного runtime должна оставаться заблокированной."
                                    },
                                    color = if (importedGame.signatureVerifiedAgainstInstalledGame) Success else Color(0xFFFFC2CE),
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                Text(
                                    "APK и ARM64 .so сохранены в приватном хранилище. Код игры не выполнялся, native-библиотеки не загружались.",
                                    color = Muted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                                runtimePreflight?.let { report ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "СТРУКТУРА APK",
                                        color = Accent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Статус: ${report.status}",
                                        color = if (report.status == MinecraftPackagePreflight.Status.INVENTORY_ONLY) Success else Color(0xFFFFC2CE),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        "DEX: ${report.dexEntries.size} • ${report.dexEntries.take(5).joinToString(", ").ifBlank { "не найдены" }}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "DEX разобрано: ${report.parsedDexFiles} из ${report.dexEntries.size}",
                                        color = Muted,
                                        fontSize = 11.sp
                                    )
                                    report.activitySuperclasses.take(4).forEach { hierarchy ->
                                        Text(
                                            "Иерархия Activity: $hierarchy",
                                            color = Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "DEX native-методы: ${report.nativeMethodsDeclared}",
                                        color = Muted,
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        "Совпадения JNI в корневой игровой .so: ${report.nativeMethodsMatchingRootExports.size}",
                                        color = Muted,
                                        fontSize = 11.sp
                                    )
                                    report.nativeMethodsMatchingRootExports.take(4).forEach { match ->
                                        Text(
                                            "JNI: $match",
                                            color = Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "JNI_OnLoad: ${if (report.jniOnLoadExported) "экспортирован" else "не найден"} • ANativeActivity_onCreate: ${if (report.nativeActivityEntryExported) "экспортирован" else "не найден"}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "Внешние функции ELF (SHN_UNDEF): ${report.nativeImportedFunctionSymbols.size}",
                                        color = Muted,
                                        fontSize = 11.sp
                                    )
                                    report.nativeImportedFunctionSymbols.take(8).forEach { symbol ->
                                        Text(
                                            "Импорт: $symbol",
                                            color = Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "Кандидатные совпадения с экспортами других .so: ${report.nativePackagedSymbolCandidates.size}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    report.nativePackagedSymbolCandidates.take(6).forEach { candidate ->
                                        Text(
                                            "Поставщик-кандидат: $candidate",
                                            color = Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "Без совпадения в packaged .so: ${report.nativeImportsWithoutPackagedProvider.size} (возможны Android system libraries или weak imports)",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    report.nativeImportsWithoutPackagedProvider.take(6).forEach { symbol ->
                                        Text(
                                            "Не найдено среди APK-библиотек: $symbol",
                                            color = Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    report.nativePackagedSymbolAnalysisDiagnostic?.let { diagnostic ->
                                        Text(
                                            "Проверка packaged symbols неполная: $diagnostic",
                                            color = Color(0xFFFFC2CE),
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "Без совпадения имени в корневой .so: ${report.nativeMethodsWithoutRootExport} (возможны RegisterNatives или другая библиотека)",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    report.nativeSymbolAnalysisDiagnostic?.let { diagnostic ->
                                        Text(
                                            "ELF .dynsym: $diagnostic",
                                            color = Color(0xFFFFC2CE),
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    report.dexAnalysisDiagnostics.take(3).forEach { diagnostic ->
                                        Text(
                                            "DEX-проверка: $diagnostic",
                                            color = Color(0xFFFFC2CE),
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "Application class: ${report.applicationClass ?: "не объявлен"}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "Объявленные Activity: ${report.declaredActivities.take(4).joinToString(", ").ifBlank { "не найдены" }}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "android.app.lib_name: ${report.nativeLibraryName ?: "не указан"}",
                                        color = Muted,
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        "Объявлен в: ${report.nativeLibraryMetadata.take(4).joinToString(", ").ifBlank { "метаданные не найдены" }}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "Ожидаемая библиотека Activity: ${report.nativeActivityLibraryExpectedFileName ?: "не определена"}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "Есть в APK: ${when (report.nativeActivityLibraryPackaged) { true -> "да"; false -> "нет"; null -> "не проверено" }}",
                                        color = if (report.nativeActivityLibraryPackaged == false) Color(0xFFFFC2CE) else Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    report.nativeActivityLibraryMetadataDiagnostic?.let { diagnostic ->
                                        Text(
                                            "Проверка android.app.lib_name: $diagnostic",
                                            color = Color(0xFFFFC2CE),
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "Native Activity: ${report.nativeActivityName ?: "не выбрана"}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    report.nativeActivitySelectionDiagnostic?.let { diagnostic ->
                                        Text(
                                            "Выбор native Activity: $diagnostic",
                                            color = Color(0xFFFFC2CE),
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        "Native entrypoint: ${report.nativeEntrypointFunctionName ?: "не определён"}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "Источник entrypoint: ${report.nativeEntrypointFunctionSource ?: "не определён"}",
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        "Экспорт в Activity .so: ${when (report.nativeEntrypointFunctionExported) { true -> "да"; false -> "нет"; null -> "не проверено" }}",
                                        color = if (report.nativeEntrypointFunctionExported == false) Color(0xFFFFC2CE) else Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    report.nativeFunctionMetadata.take(3).forEach { entrypoint ->
                                        Text(
                                            "android.app.func_name: $entrypoint",
                                            color = Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    Text(
                                        report.explanation,
                                        color = Muted,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text(
                            "СОВМЕСТИМОСТЬ УСТРОЙСТВА",
                            color = Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.3.sp
                        )
                        Text(
                            deviceCompatibility?.deviceLabel ?: "Определение устройства...",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        deviceCompatibility?.details?.forEach { detail ->
                            Text(
                                detail,
                                color = Muted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                        if (deviceCompatibility == null || deviceCompatibility.warnings.isEmpty()) {
                            Text(
                                "Базовые проверки ОС, ОЗУ и графики не выявили ограничений. Это предварительная проверка, а не гарантия запуска игры.",
                                color = Muted,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                        } else {
                            deviceCompatibility.warnings.forEach { warning ->
                                Text(
                                    "- $warning",
                                    color = Color(0xFFFFC2CE),
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text(
                            "YOLA CLIENT",
                            color = Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            "Статус интеграции",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Rust runtime",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            nativeRuntimeStatus,
                            color = Muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                        Text(
                            "Rust-ядро загружается внутри YOLA и проверяет конфигурации модулей. Оно пока не загружается в процесс Minecraft: внутриигровые ClickGUI, HUD и игровые модули ещё не подключены.",
                            color = Muted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "CLIENT MODULES",
                            color = Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            "Профиль модулей",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Переключатели сохраняют профиль модулей YOLA. Подробное меню и редактор расположения HUD открываются ниже; интеграция с Minecraft пока не подключена.",
                            color = Muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                        if (modules.isEmpty()) {
                            Text(
                                "Каталог модулей недоступен.",
                                color = Muted,
                                fontSize = 12.sp
                            )
                        } else {
                            modules.forEach { module ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            module.title,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "${module.category} • ${module.description}",
                                            color = Muted,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                    androidx.compose.material3.Switch(
                                        checked = module.enabled,
                                        onCheckedChange = { enabled ->
                                            onToggleModule(module.id, enabled)
                                        }
                                    )
                                }
                            }
                        }
                        if (!moduleMessage.isNullOrBlank()) {
                            Text(
                                moduleMessage,
                                color = Muted,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenPreview,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("ОТКРЫТЬ YOLA CLICKGUI + HUD EDITOR")
                        }
                    }
                }

                if (!launcherSessionMessage.isNullOrBlank()) {
                    Text(
                        text = launcherSessionMessage,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        color = Muted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }

                if (!statusMessage.isNullOrBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = Color(0xFF35202B)
                        )
                    ) {
                        Text(
                            text = statusMessage,
                            modifier = Modifier.padding(15.dp),
                            color = Color(0xFFFFC2CE),
                            fontSize = 12.sp
                        )
                    }
                }

                Text(
                    "YOLA LAUNCHER  •  ANDROID  •  v${BuildConfig.VERSION_NAME}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    color = Muted.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun LauncherHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Accent, Color(0xFF6842B0))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Text(
                "Y",
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Black
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            androidx.compose.material3.Text(
                "YOLA LAUNCHER",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp
            )
            androidx.compose.material3.Text(
                "MINECRAFT BEDROCK • ANDROID",
                color = Muted,
                fontSize = 9.sp,
                letterSpacing = 1.sp
            )
        }
    }
}

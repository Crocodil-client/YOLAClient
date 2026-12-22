package com.yola.client

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Read-only inspection of an imported Bedrock APK and its extracted ARM64 libraries.
 *
 * This inventories manifest/DEX/ELF metadata only. It never creates a DexClassLoader,
 * defines an imported class, loads a native library, or starts an Activity from the archive.
 */
internal data class MinecraftPackagePreflight(
    val packageName: String?,
    val applicationClass: String?,
    val declaredActivities: List<String>,
    val dexEntries: List<String>,
    val nativeLibraryName: String?,
    val nativeLibraryMetadata: List<String>,
    val nativeFunctionMetadata: List<String>,
    val nativeActivityName: String?,
    val nativeActivitySelectionDiagnostic: String?,
    val nativeEntrypointFunctionName: String?,
    val nativeEntrypointFunctionSource: String?,
    val nativeEntrypointFunctionExported: Boolean?,
    val nativeActivityLibraryExpectedFileName: String?,
    val nativeActivityLibraryPackaged: Boolean?,
    val nativeActivityLibraryMetadataDiagnostic: String?,
    val parsedDexFiles: Int,
    val activitySuperclasses: List<String>,
    val dexAnalysisDiagnostics: List<String>,
    val nativeMethodsDeclared: Int,
    val nativeMethodsMatchingRootExports: List<String>,
    val nativeMethodsWithoutRootExport: Int,
    val jniOnLoadExported: Boolean,
    val nativeActivityEntryExported: Boolean,
    val nativeSymbolAnalysisDiagnostic: String?,
    val nativeImportedFunctionSymbols: List<String>,
    val nativePackagedSymbolCandidates: List<String>,
    val nativeImportsWithoutPackagedProvider: List<String>,
    val nativePackagedSymbolAnalysisDiagnostic: String?,
    val signerMatchesInstalledGame: Boolean,
    val status: Status,
    val explanation: String
) {
    enum class Status {
        INVALID_ARCHIVE,
        SIGNER_NOT_VERIFIED,
        MISSING_DEX,
        MISSING_ACTIVITY,
        INVENTORY_ONLY
    }
}

internal object MinecraftRuntimePreflight {
    private const val EXPECTED_PACKAGE = "com.mojang.minecraftpe"
    private const val GAME_ACTIVITY_LIBRARY_METADATA = "android.app.lib_name"
    private const val NATIVE_ACTIVITY_FUNCTION_METADATA = "android.app.func_name"
    private const val MAX_DEX_ENTRIES = 128
    private const val MAX_ACTIVITY_NAMES = 128

    fun inspect(
        context: Context,
        imported: ImportedMinecraftApk
    ): MinecraftPackagePreflight {
        val apk = runCatching { File(imported.filePath).canonicalFile }.getOrNull()
            ?: return invalid("Не удалось определить путь импортированного APK.")
        val importRoot = runCatching { File(context.filesDir, "game-apks").canonicalFile }.getOrNull()
            ?: return invalid("Не удалось определить приватную папку импортированных APK.")

        if (!apk.isFile ||
            !apk.path.startsWith(importRoot.path + File.separator) ||
            !imported.sha256.matches(Regex("^[a-fA-F0-9]{64}$"))
        ) {
            return invalid("APK отсутствует или находится вне приватной папки импорта YOLA.")
        }

        val actualSha256 = runCatching { sha256(apk) }.getOrNull()
            ?: return invalid("Не удалось проверить SHA-256 импортированного APK.")
        if (!actualSha256.equals(imported.sha256, ignoreCase = true)) {
            return invalid("SHA-256 APK изменился после импорта. Проверка runtime остановлена.")
        }

        val packageInfo = readPackageInfo(context.packageManager, apk)
            ?: return invalid("Android PackageManager не смог разобрать манифест APK.")
        val packageName = packageInfo.packageName
        if (packageName != EXPECTED_PACKAGE) {
            return invalid("Идентификатор пакета не совпадает с Minecraft Bedrock.")
        }

        val dexEntries = try {
            ZipFile(apk).use { archive ->
                val found = mutableListOf<String>()
                val entries = archive.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (!isDexEntryName(name)) continue
                    if (found.size >= MAX_DEX_ENTRIES) {
                        return invalid("В APK обнаружено больше $MAX_DEX_ENTRIES DEX-файлов.")
                    }
                    found += name
                }
                found.distinct().sortedWith(compareBy<String> { if (it == "classes.dex") 0 else 1 }.thenBy { it })
            }
        } catch (failure: Exception) {
            return invalid("Не удалось прочитать ZIP-каталог APK: ${failure.message ?: "ошибка архива"}.")
        }

        val activities = packageInfo.activities
            .orEmpty()
            .mapNotNull { activity -> normalizeComponentName(packageName, activity.name) }
            .distinct()
            .take(MAX_ACTIVITY_NAMES)
        val applicationClass = packageInfo.applicationInfo?.className
            ?.takeIf { it.isNotBlank() }
            ?.let { normalizeComponentName(packageName, it) }
        val dexHierarchy = runCatching {
            DexClassHierarchyReader.readArchive(apk)
        }.getOrElse { failure ->
            DexClassHierarchySnapshot(
                superclasses = emptyMap(),
                parsedDexFiles = 0,
                diagnostics = listOf(failure.message ?: "Не удалось прочитать DEX-таблицы.")
            )
        }
        val activityReports = activities.associateWith { activityName ->
            dexHierarchy.inspectActivity(activityName)
        }
        val activitySuperclasses = activityReports.values.map { report ->
            "${report.kind}: ${report.chain.joinToString(" → ")}"
        }
        val rootLibraryExports = imported.gameLibraryExportedFunctionSymbols.toHashSet()
        val nativeMethodMatches = DexNativeMethodExportMatcher.match(
            dexHierarchy.nativeMethods,
            rootLibraryExports,
            dexHierarchy.overloadedMethodKeys
        ).map { match ->
            val method = match.method
            "${method.ownerClassName}.${method.name}${method.signature} → ${match.exportedSymbol}"
        }
        val jniOnLoadExported = "JNI_OnLoad" in rootLibraryExports
        val nativeActivityEntryExported = "ANativeActivity_onCreate" in rootLibraryExports
        val applicationNativeLibraryName = runCatching {
            packageInfo.applicationInfo?.metaData
                ?.getString(GAME_ACTIVITY_LIBRARY_METADATA)
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
        val nativeLibraryMetadata = buildList {
            if (applicationNativeLibraryName != null) {
                add("application=$applicationNativeLibraryName")
            }

            packageInfo.activities.orEmpty().forEach { activity ->
                val libraryName = runCatching {
                    activity.metaData
                        ?.getString(GAME_ACTIVITY_LIBRARY_METADATA)
                        ?.takeIf { it.isNotBlank() }
                }.getOrNull() ?: return@forEach
                val component = normalizeComponentName(packageName, activity.name)
                    ?: activity.name
                add("$component=$libraryName")
            }
        }.distinct()

        val nativeFunctionMetadata = packageInfo.activities.orEmpty().mapNotNull { activity ->
            val functionName = runCatching {
                activity.metaData
                    ?.getString(NATIVE_ACTIVITY_FUNCTION_METADATA)
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull() ?: return@mapNotNull null
            val component = normalizeComponentName(packageName, activity.name)
                ?: activity.name
            "$component=$functionName"
        }.distinct()

        val nativeActivityCandidates = packageInfo.activities.orEmpty().mapNotNull { activity ->
            val component = normalizeComponentName(packageName, activity.name)
                ?: return@mapNotNull null
            NativeActivityCandidate(
                activityName = component,
                superclassKind = activityReports[component]?.kind,
                declaredFunctionName = runCatching {
                    activity.metaData
                        ?.getString(NATIVE_ACTIVITY_FUNCTION_METADATA)
                        ?.takeIf { it.isNotBlank() }
                }.getOrNull(),
                declaredLibraryName = runCatching {
                    activity.metaData
                        ?.getString(GAME_ACTIVITY_LIBRARY_METADATA)
                        ?.takeIf { it.isNotBlank() }
                }.getOrNull()
            )
        }.distinctBy { it.activityName }
        val nativeActivitySelection = AndroidNativeActivitySelector.select(nativeActivityCandidates)
        val selectedNativeActivity = nativeActivitySelection.activity
        val nativeLibraryName = selectNativeLibraryName(
            nativeLibraryMetadata,
            selectedNativeActivity?.activityName
        )
        val nativeEntrypointResolution = AndroidNativeEntrypointResolver.resolve(
            declaredFunctionName = selectedNativeActivity?.declaredFunctionName,
            activitySuperclassKind = selectedNativeActivity?.superclassKind
        )

        val packagedSymbolInspection = inspectPackagedSymbols(
            context,
            imported,
            nativeLibraryName,
            nativeEntrypointResolution.functionName
        )

        val signerVerified = imported.signatureVerifiedAgainstInstalledGame
        val status: MinecraftPackagePreflight.Status
        val explanation: String
        when {
            !signerVerified -> {
                status = MinecraftPackagePreflight.Status.SIGNER_NOT_VERIFIED
                explanation = "Подпись APK не подтверждена установленным Minecraft. Выполнение кода и загрузка библиотек заблокированы."
            }
            "classes.dex" !in dexEntries -> {
                status = MinecraftPackagePreflight.Status.MISSING_DEX
                explanation = "В APK нет базового classes.dex. Игровой runtime нельзя считать полным."
            }
            activities.isEmpty() -> {
                status = MinecraftPackagePreflight.Status.MISSING_ACTIVITY
                explanation = "PackageManager не обнаружил объявленных Activity в манифесте APK."
            }
            else -> {
                status = MinecraftPackagePreflight.Status.INVENTORY_ONLY
                explanation = "Архив структурно проинвентаризирован. Это ещё не hosted runtime: DEX не запускался, native-библиотеки не загружались."
            }
        }

        return MinecraftPackagePreflight(
            packageName = packageName,
            applicationClass = applicationClass,
            declaredActivities = activities,
            dexEntries = dexEntries,
            nativeLibraryName = nativeLibraryName,
            nativeLibraryMetadata = nativeLibraryMetadata,
            nativeFunctionMetadata = nativeFunctionMetadata,
            nativeActivityName = selectedNativeActivity?.activityName,
            nativeActivitySelectionDiagnostic = nativeActivitySelection.diagnostic,
            nativeEntrypointFunctionName = nativeEntrypointResolution.functionName,
            nativeEntrypointFunctionSource = nativeEntrypointResolution.source,
            nativeEntrypointFunctionExported = packagedSymbolInspection.nativeEntrypointExported,
            nativeActivityLibraryExpectedFileName = packagedSymbolInspection.nativeLibraryResolution?.expectedFileName,
            nativeActivityLibraryPackaged = packagedSymbolInspection.nativeLibraryResolution?.isPackaged,
            nativeActivityLibraryMetadataDiagnostic = packagedSymbolInspection.nativeLibraryResolution?.diagnostic,
            parsedDexFiles = dexHierarchy.parsedDexFiles,
            activitySuperclasses = activitySuperclasses,
            dexAnalysisDiagnostics = dexHierarchy.diagnostics,
            nativeMethodsDeclared = dexHierarchy.nativeMethods.size,
            nativeMethodsMatchingRootExports = nativeMethodMatches,
            nativeMethodsWithoutRootExport = dexHierarchy.nativeMethods.size - nativeMethodMatches.size,
            jniOnLoadExported = jniOnLoadExported,
            nativeActivityEntryExported = nativeActivityEntryExported,
            nativeSymbolAnalysisDiagnostic = imported.gameLibraryDynamicSymbolParseDiagnostic,
            nativeImportedFunctionSymbols = imported.gameLibraryImportedFunctionSymbols,
            nativePackagedSymbolCandidates = packagedSymbolInspection.report?.candidates
                ?.flatMap { candidate ->
                    candidate.providerLibraries.map { provider -> "${candidate.symbol} ← $provider" }
                }.orEmpty(),
            nativeImportsWithoutPackagedProvider = packagedSymbolInspection.report
                ?.importsWithoutPackagedProvider.orEmpty(),
            nativePackagedSymbolAnalysisDiagnostic = packagedSymbolInspection.diagnostics
                .takeIf { it.isNotEmpty() }?.joinToString("; "),
            signerMatchesInstalledGame = signerVerified,
            status = status,
            explanation = explanation
        )
    }

    private data class PackagedSymbolInspection(
        val report: ElfPackagedSymbolReport?,
        val diagnostics: List<String>,
        val nativeLibraryResolution: AndroidNativeLibraryMetadataResolution?,
        val nativeEntrypointExported: Boolean?
    )

    private fun inspectPackagedSymbols(
        context: Context,
        imported: ImportedMinecraftApk,
        declaredLibraryName: String?,
        expectedEntrypointName: String?
    ): PackagedSymbolInspection {
        val diagnostics = mutableListOf<String>()
        return try {
            val runtimeRoot = File(context.filesDir, "minecraft-runtime").canonicalFile
            val nativeDirectory = File(imported.nativeLibraryDirectory).canonicalFile
            require(nativeDirectory.parentFile == runtimeRoot && nativeDirectory.isDirectory) {
                "Папка ARM64-библиотек находится вне приватного runtime-каталога YOLA."
            }

            val snapshot = MinecraftArm64LibraryExtractor.readSnapshot(
                nativeDirectory,
                imported.sha256
            ) ?: throw IllegalArgumentException("Не найден манифест извлечённых ARM64-библиотек.")
            require(MinecraftArm64LibraryExtractor.verifyIntegrity(snapshot)) {
                "SHA-256 извлечённых ARM64-библиотек не совпадает с манифестом."
            }

            val loadOrder = imported.nativeLoadOrder
            require(loadOrder.size in 1..MAX_PACKAGED_SYMBOL_LIBRARIES) {
                "Некорректное число библиотек в dependency-first load order."
            }
            val rootLibrary = loadOrder.last()
            require(rootLibrary == "libminecraftpe.so") {
                "Последней библиотекой load order должна быть libminecraftpe.so."
            }

            val nativeLibraryResolution = AndroidNativeLibraryMetadataResolver.resolve(
                declaredLibraryName = declaredLibraryName,
                packagedLibraryFileNames = snapshot.libraries.mapTo(mutableSetOf()) { it.fileName }
            )
            val extractedByName = snapshot.libraries.associateBy { it.fileName }
            val librariesToInspect = (loadOrder + listOfNotNull(
                nativeLibraryResolution.expectedFileName?.takeIf { nativeLibraryResolution.isPackaged == true }
            )).distinct()
            val descriptions = librariesToInspect.map { fileName ->
                require(fileName.matches(SAFE_NATIVE_LIBRARY_NAME)) {
                    "Недопустимое имя библиотеки в load order: $fileName"
                }
                val record = extractedByName[fileName]
                    ?: throw IllegalArgumentException("Библиотека $fileName отсутствует в проверенном манифесте.")
                val libraryFile = File(nativeDirectory, fileName).canonicalFile
                require(libraryFile.parentFile == nativeDirectory && libraryFile.isFile) {
                    "Файл библиотеки $fileName находится вне каталога извлечения."
                }
                val dynamic = runCatching {
                    ElfDynamicDependencyParser.parse(libraryFile)
                }.getOrElse { failure ->
                    diagnostics += "$fileName: ${failure.message ?: "не удалось прочитать ELF metadata"}"
                    null
                }

                if (dynamic == null) {
                    ElfLibraryDescription(
                        fileName = fileName,
                        soname = record.fileName,
                        neededLibraries = emptyList()
                    )
                } else {
                    if (dynamic.dynamicSymbolParseDiagnostic != null) {
                        diagnostics += "$fileName: ${dynamic.dynamicSymbolParseDiagnostic}"
                    } else if (dynamic.dynamicSymbolCount == null) {
                        diagnostics += "$fileName: .dynsym hash metadata отсутствует; инвентаризация неполная"
                    }
                    ElfLibraryDescription(
                        fileName = fileName,
                        soname = dynamic.soname,
                        neededLibraries = dynamic.neededLibraries,
                        dynamicSymbolCount = dynamic.dynamicSymbolCount,
                        exportedFunctionSymbols = dynamic.exportedFunctionSymbols,
                        importedFunctionSymbols = dynamic.importedFunctionSymbols,
                        dynamicSymbolParseDiagnostic = dynamic.dynamicSymbolParseDiagnostic
                    )
                }
            }

            PackagedSymbolInspection(
                report = ElfPackagedSymbolResolver.resolve(
                    rootLibrary = rootLibrary,
                    dependencyFirstLoadOrder = loadOrder,
                    libraries = descriptions
                ),
                diagnostics = diagnostics,
                nativeLibraryResolution = nativeLibraryResolution,
                nativeEntrypointExported = expectedEntrypointName?.let { entrypoint ->
                    val provider = descriptions.firstOrNull {
                        it.fileName == nativeLibraryResolution.expectedFileName
                    }
                    when {
                        provider == null -> null
                        provider.dynamicSymbolCount == null || provider.dynamicSymbolParseDiagnostic != null -> null
                        else -> entrypoint in provider.exportedFunctionSymbols
                    }
                }
            )
        } catch (failure: Exception) {
            PackagedSymbolInspection(
                report = null,
                diagnostics = listOf(
                    failure.message ?: "Не удалось сравнить ELF-символы packaged libraries."
                ),
                nativeLibraryResolution = null,
                nativeEntrypointExported = null
            )
        }
    }

    private const val MAX_PACKAGED_SYMBOL_LIBRARIES = 256
    private val SAFE_NATIVE_LIBRARY_NAME = Regex("^[A-Za-z0-9_+.-]+\\.so$")

    internal fun selectNativeLibraryName(
        metadata: List<String>,
        selectedActivityName: String?
    ): String? {
        val activityValue = selectedActivityName?.let { selectedName ->
            metadata.firstOrNull { entry ->
                !entry.startsWith("application=") &&
                    entry.substringBefore('=') == selectedName
            }?.substringAfter('=', missingDelimiterValue = "")
                ?.takeIf { it.isNotBlank() }
        }
        if (activityValue != null) return activityValue

        return metadata.firstOrNull { it.startsWith("application=") }
            ?.substringAfter('=', missingDelimiterValue = "")
            ?.takeIf { it.isNotBlank() }
    }

    internal fun isDexEntryName(name: String): Boolean =
        name.matches(Regex("^classes(?:[2-9]|[1-9][0-9]+)?\\.dex$"))

    internal fun normalizeComponentName(packageName: String, componentName: String): String? {
        val name = componentName.trim()
        if (name.isEmpty()) return null
        return when {
            name.startsWith(".") -> packageName + name
            '.' !in name -> "$packageName.$name"
            else -> name
        }
    }

    private fun invalid(message: String) = MinecraftPackagePreflight(
        packageName = null,
        applicationClass = null,
        declaredActivities = emptyList(),
        dexEntries = emptyList(),
        nativeLibraryName = null,
        nativeLibraryMetadata = emptyList(),
        nativeFunctionMetadata = emptyList(),
        nativeActivityName = null,
        nativeActivitySelectionDiagnostic = null,
        nativeEntrypointFunctionName = null,
        nativeEntrypointFunctionSource = null,
        nativeEntrypointFunctionExported = null,
        nativeActivityLibraryExpectedFileName = null,
        nativeActivityLibraryPackaged = null,
        nativeActivityLibraryMetadataDiagnostic = null,
        parsedDexFiles = 0,
        activitySuperclasses = emptyList(),
        dexAnalysisDiagnostics = emptyList(),
        nativeMethodsDeclared = 0,
        nativeMethodsMatchingRootExports = emptyList(),
        nativeMethodsWithoutRootExport = 0,
        jniOnLoadExported = false,
        nativeActivityEntryExported = false,
        nativeSymbolAnalysisDiagnostic = null,
        nativeImportedFunctionSymbols = emptyList(),
        nativePackagedSymbolCandidates = emptyList(),
        nativeImportsWithoutPackagedProvider = emptyList(),
        nativePackagedSymbolAnalysisDiagnostic = null,
        signerMatchesInstalledGame = false,
        status = MinecraftPackagePreflight.Status.INVALID_ARCHIVE,
        explanation = message
    )

    @Suppress("DEPRECATION")
    private fun readPackageInfo(packageManager: PackageManager, apk: File): PackageInfo? {
        val flags = (
            PackageManager.GET_ACTIVITIES or
                PackageManager.GET_META_DATA or
                PackageManager.GET_SIGNING_CERTIFICATES
            ).toLong()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.PackageInfoFlags.of(flags)
            )
        } else {
            packageManager.getPackageArchiveInfo(apk.absolutePath, flags.toInt())
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}

package com.yola.client

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/**
 * Imports a user-provided Bedrock APK into YOLA's private storage.
 *
 * This validates and stores the APK. When an installed Minecraft package is available,
 * its Android signing identity is used as a local trust anchor. This does not prove
 * licensing or compare against an externally pinned Microsoft signing certificate.
 * The importer does not install, launch, patch, or load the game into YOLA.
 */
data class ImportedMinecraftApk(
    val versionName: String,
    val versionCode: Long,
    val buildVersion: String?,
    val sha256: String,
    val sizeBytes: Long,
    val gameLibrarySha256: String,
    val gameLibrarySizeBytes: Long,
    val gameLibrarySoname: String?,
    val gameLibraryNeededLibraries: List<String>,
    val gameLibraryDynamicSymbolCount: Int?,
    val gameLibraryExportedFunctionSymbols: List<String>,
    val gameLibraryImportedFunctionSymbols: List<String>,
    val gameLibraryDynamicSymbolParseDiagnostic: String?,
    val nativeLoadOrder: List<String>,
    val nonPackagedDependencies: List<String>,
    val nativeLibraryDirectory: String,
    val nativeLibraryCount: Int,
    val nativeLibraryBytes: Long,
    val signerSha256: String?,
    val signatureVerifiedAgainstInstalledGame: Boolean,
    val filePath: String
)

object MinecraftApkImporter {
    private const val PREFS_NAME = "yola_game_import"
    private const val MAX_APK_SIZE_BYTES = 2L * 1024L * 1024L * 1024L
    fun restore(context: Context): ImportedMinecraftApk? {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = preferences.getString("path", null) ?: return null
        val file = File(path)
        val importDirectory = File(context.filesDir, "game-apks").canonicalFile
        val canonicalFile = runCatching { file.canonicalFile }.getOrNull() ?: return null

        if (!canonicalFile.path.startsWith(importDirectory.path + File.separator) ||
            !canonicalFile.isFile || canonicalFile.length() <= 0L
        ) {
            return null
        }

        val versionName = preferences.getString("version_name", null) ?: return null
        val sha256 = preferences.getString("sha256", null) ?: return null
        if (!sha256.matches(Regex("^[a-fA-F0-9]{64}$")) || sha256File(canonicalFile) != sha256) {
            return null
        }
        val versionCode = preferences.getLong("version_code", 0L)
        val nativeRoot = File(context.filesDir, "minecraft-runtime").canonicalFile
        val storedNativePath = preferences.getString("native_library_directory", null) ?: return null
        val nativeDirectory = runCatching { File(storedNativePath).canonicalFile }.getOrNull()
            ?: return null
        if (nativeDirectory.parentFile != nativeRoot) return null
        val nativeSnapshot = MinecraftArm64LibraryExtractor.readSnapshot(nativeDirectory, sha256)
            ?: return null
        if (!MinecraftArm64LibraryExtractor.verifyIntegrity(nativeSnapshot)) return null

        val libraryDescriptions = nativeSnapshot.libraries.map { library ->
            val dynamic = ElfDynamicDependencyParser.parse(
                File(nativeSnapshot.directory, library.fileName)
            )
            ElfLibraryDescription(
                fileName = library.fileName,
                soname = dynamic.soname,
                neededLibraries = dynamic.neededLibraries,
                dynamicSymbolCount = dynamic.dynamicSymbolCount,
                exportedFunctionSymbols = dynamic.exportedFunctionSymbols,
                importedFunctionSymbols = dynamic.importedFunctionSymbols,
                dynamicSymbolParseDiagnostic = dynamic.dynamicSymbolParseDiagnostic
            )
        }
        val gameLibraryDescription = libraryDescriptions.first {
            it.fileName == nativeSnapshot.gameLibrary.fileName
        }
        val loadPlan = ElfLibraryLoadPlanner.createPlan(
            nativeSnapshot.gameLibrary.fileName,
            libraryDescriptions
        )
        val apkSigningIdentity = readPackageInfo(context.packageManager, canonicalFile)
            ?.signingInfo
            ?.toYolaSigningIdentity()
        val installedSigningIdentity = readInstalledSigningIdentity(context.packageManager)
        val signatureVerified = installedSigningIdentity != null &&
            apkSigningIdentity != null &&
            MinecraftSigningIdentityMatcher.matches(installedSigningIdentity, apkSigningIdentity)

        return ImportedMinecraftApk(
            versionName = versionName,
            versionCode = versionCode,
            buildVersion = preferences.getString("build_version", null)
                ?: MinecraftBuildVersionResolver.resolve(versionName, versionCode),
            sha256 = sha256,
            sizeBytes = preferences.getLong("size_bytes", canonicalFile.length()),
            gameLibrarySha256 = nativeSnapshot.gameLibrary.sha256,
            gameLibrarySizeBytes = nativeSnapshot.gameLibrary.sizeBytes,
            gameLibrarySoname = gameLibraryDescription.soname,
            gameLibraryNeededLibraries = gameLibraryDescription.neededLibraries,
            gameLibraryDynamicSymbolCount = gameLibraryDescription.dynamicSymbolCount,
            gameLibraryExportedFunctionSymbols = gameLibraryDescription.exportedFunctionSymbols,
            gameLibraryImportedFunctionSymbols = gameLibraryDescription.importedFunctionSymbols,
            gameLibraryDynamicSymbolParseDiagnostic = gameLibraryDescription.dynamicSymbolParseDiagnostic,
            nativeLoadOrder = loadPlan.orderedPackagedLibraries,
            nonPackagedDependencies = loadPlan.nonPackagedDependencies,
            nativeLibraryDirectory = nativeSnapshot.directory.absolutePath,
            nativeLibraryCount = nativeSnapshot.libraries.size,
            nativeLibraryBytes = nativeSnapshot.totalBytes,
            signerSha256 = apkSigningIdentity?.currentSigners
                ?.sorted()
                ?.joinToString(","),
            signatureVerifiedAgainstInstalledGame = signatureVerified,
            filePath = canonicalFile.absolutePath
        )
    }

    @Suppress("DEPRECATION")
    @Throws(IOException::class, IllegalArgumentException::class)
    fun import(context: Context, source: Uri): ImportedMinecraftApk {
        val importDirectory = File(context.filesDir, "game-apks")
        if (!importDirectory.exists() && !importDirectory.mkdirs()) {
            throw IOException("Не удалось создать приватную папку для APK.")
        }

        val temporaryFile = File.createTempFile("minecraft-import-", ".apk", importDirectory)
        var newlyCreatedNativeDirectory: File? = null
        try {
            val apkDigest = MessageDigest.getInstance("SHA-256")
            var copiedBytes = 0L

            val input = context.contentResolver.openInputStream(source)
                ?: throw IOException("Файловый менеджер не открыл выбранный APK.")

            input.use { stream ->
                temporaryFile.outputStream().buffered().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        copiedBytes += read.toLong()
                        if (copiedBytes > MAX_APK_SIZE_BYTES) {
                            throw IOException("APK превышает допустимый размер 2 ГБ.")
                        }
                        val availableBytes = temporaryFile.parentFile?.usableSpace ?: 0L
                        if (!MinecraftArm64LibraryExtractor.hasEnoughStorage(
                                availableBytes,
                                read.toLong()
                            )
                        ) {
                            throw IOException(
                                "Недостаточно свободного места для продолжения импорта APK. " +
                                    "YOLA сохраняет резерв 64 МиБ."
                            )
                        }
                        apkDigest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }

            if (copiedBytes == 0L) {
                throw IOException("Выбранный файл пуст.")
            }

            val packageInfo = readPackageInfo(context.packageManager, temporaryFile)
                ?: throw IllegalArgumentException("Файл не распознан как Android APK.")

            if (packageInfo.packageName != "com.mojang.minecraftpe") {
                throw IllegalArgumentException(
                    "Это не Minecraft Bedrock: пакет ${packageInfo.packageName ?: "не определён"}."
                )
            }

            val apkSigningIdentity = packageInfo.signingInfo?.toYolaSigningIdentity()
            val installedSigningIdentity = readInstalledSigningIdentity(context.packageManager)
            if (installedSigningIdentity != null) {
                if (apkSigningIdentity == null ||
                    !MinecraftSigningIdentityMatcher.matches(
                        installedSigningIdentity,
                        apkSigningIdentity
                    )
                ) {
                    throw IllegalArgumentException(
                        "Подпись импортируемого APK не совпадает с установленным Minecraft. Файл отклонён."
                    )
                }
            }

            val versionName = packageInfo.versionName?.takeIf { it.isNotBlank() } ?: "unknown"
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                packageInfo.versionCode.toLong()
            }
            val buildVersion = MinecraftBuildVersionResolver.resolve(versionName, versionCode)
            val apkSha256 = toHex(apkDigest.digest())
            val nativeRoot = File(context.filesDir, "minecraft-runtime")
            val nativeDirectory = File(nativeRoot, apkSha256.take(16))
            if (!nativeDirectory.exists()) {
                newlyCreatedNativeDirectory = nativeDirectory
            }
            val nativeSnapshot = MinecraftArm64LibraryExtractor.extract(
                temporaryFile,
                nativeDirectory,
                apkSha256,
                buildVersion
            )
            val gameLibrary = nativeSnapshot.gameLibrary
            val libraryDescriptions = nativeSnapshot.libraries.map { library ->
                val dynamic = ElfDynamicDependencyParser.parse(
                    File(nativeSnapshot.directory, library.fileName)
                )
                ElfLibraryDescription(
                    fileName = library.fileName,
                    soname = dynamic.soname,
                    neededLibraries = dynamic.neededLibraries,
                    dynamicSymbolCount = dynamic.dynamicSymbolCount,
                    exportedFunctionSymbols = dynamic.exportedFunctionSymbols,
                    dynamicSymbolParseDiagnostic = dynamic.dynamicSymbolParseDiagnostic
                )
            }
            val gameLibraryDescription = libraryDescriptions.first {
                it.fileName == gameLibrary.fileName
            }
            val loadPlan = ElfLibraryLoadPlanner.createPlan(
                gameLibrary.fileName,
                libraryDescriptions
            )
            val safeVersion = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destination = File(importDirectory, "minecraft-$safeVersion-${apkSha256.take(12)}.apk")

            if (destination.exists()) {
                if (destination.length() != copiedBytes || sha256File(destination) != apkSha256) {
                    throw IOException("Файл с таким идентификатором уже существует, но его содержимое не совпадает.")
                }
                temporaryFile.delete()
            } else if (!temporaryFile.renameTo(destination)) {
                throw IOException("Не удалось сохранить APK в приватное хранилище YOLA.")
            }

            val imported = ImportedMinecraftApk(
                versionName = versionName,
                versionCode = versionCode,
                buildVersion = buildVersion,
                sha256 = apkSha256,
                sizeBytes = copiedBytes,
                gameLibrarySha256 = gameLibrary.sha256,
                gameLibrarySizeBytes = gameLibrary.sizeBytes,
                gameLibrarySoname = gameLibraryDescription.soname,
                gameLibraryNeededLibraries = gameLibraryDescription.neededLibraries,
                gameLibraryDynamicSymbolCount = gameLibraryDescription.dynamicSymbolCount,
                gameLibraryExportedFunctionSymbols = gameLibraryDescription.exportedFunctionSymbols,
                gameLibraryImportedFunctionSymbols = gameLibraryDescription.importedFunctionSymbols,
                gameLibraryDynamicSymbolParseDiagnostic = gameLibraryDescription.dynamicSymbolParseDiagnostic,
                nativeLoadOrder = loadPlan.orderedPackagedLibraries,
                nonPackagedDependencies = loadPlan.nonPackagedDependencies,
                nativeLibraryDirectory = nativeSnapshot.directory.absolutePath,
                nativeLibraryCount = nativeSnapshot.libraries.size,
                nativeLibraryBytes = nativeSnapshot.totalBytes,
                signerSha256 = apkSigningIdentity?.currentSigners
                    ?.sorted()
                    ?.joinToString(","),
                signatureVerifiedAgainstInstalledGame =
                    installedSigningIdentity != null && apkSigningIdentity != null,
                filePath = destination.canonicalPath
            )

            // A commit failure is ambiguous; keep the new native directory rather than
            // risk deleting data referenced by partially persisted preferences.
            newlyCreatedNativeDirectory = null
            val preferencesSaved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("path", imported.filePath)
                .putString("version_name", imported.versionName)
                .putLong("version_code", imported.versionCode)
                .putString("build_version", imported.buildVersion)
                .putString("sha256", imported.sha256)
                .putLong("size_bytes", imported.sizeBytes)
                .putString("game_library_sha256", imported.gameLibrarySha256)
                .putLong("game_library_size_bytes", imported.gameLibrarySizeBytes)
                .putString("game_library_soname", imported.gameLibrarySoname)
                .putString("game_library_needed", imported.gameLibraryNeededLibraries.joinToString("\n"))
                .putString("native_load_order", imported.nativeLoadOrder.joinToString("\n"))
                .putString("external_dependencies", imported.nonPackagedDependencies.joinToString("\n"))
                .putString("native_library_directory", imported.nativeLibraryDirectory)
                .putInt("native_library_count", imported.nativeLibraryCount)
                .putLong("native_library_bytes", imported.nativeLibraryBytes)
                .putString("signer_sha256", imported.signerSha256)
                .putBoolean(
                    "signature_verified",
                    imported.signatureVerifiedAgainstInstalledGame
                )
                .commit()

            if (!preferencesSaved) {
                throw IOException("Не удалось сохранить метаданные импортированного Minecraft APK.")
            }

            // Delete superseded imports only after the new reference has been persisted.
            MinecraftImportStorageCleaner.cleanup(
                importDirectory = importDirectory,
                runtimeRoot = nativeRoot,
                keepApk = destination,
                keepNativeDirectory = nativeSnapshot.directory
            )
            return imported
        } catch (error: Exception) {
            temporaryFile.delete()
            newlyCreatedNativeDirectory?.deleteRecursively()
            throw error
        }
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return toHex(digest.digest())
    }

    @Suppress("DEPRECATION")
    private fun readPackageInfo(packageManager: PackageManager, apk: File): PackageInfo? {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES.toLong()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.PackageInfoFlags.of(flags)
            )
        } else {
            packageManager.getPackageArchiveInfo(apk.absolutePath, flags.toInt())
        }
    }

    @Suppress("DEPRECATION")
    private fun readInstalledSigningIdentity(packageManager: PackageManager): YolaSigningIdentity? {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES.toLong()
        val installedInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    "com.mojang.minecraftpe",
                    PackageManager.PackageInfoFlags.of(flags)
                )
            } else {
                packageManager.getPackageInfo("com.mojang.minecraftpe", flags.toInt())
            }
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        return installedInfo.signingInfo?.toYolaSigningIdentity()
    }

    private fun SigningInfo.toYolaSigningIdentity(): YolaSigningIdentity {
        val current = apkContentsSigners
            .orEmpty()
            .map { signer -> toHex(MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())) }
            .toSet()
        val history = (if (hasMultipleSigners()) apkContentsSigners else signingCertificateHistory)
            .orEmpty()
            .map { signer -> toHex(MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())) }
            .toSet()
        return YolaSigningIdentity(
            currentSigners = current,
            certificateHistory = history,
            hasMultipleSigners = hasMultipleSigners()
        )
    }
}

internal data class YolaSigningIdentity(
    val currentSigners: Set<String>,
    val certificateHistory: Set<String>,
    val hasMultipleSigners: Boolean
)

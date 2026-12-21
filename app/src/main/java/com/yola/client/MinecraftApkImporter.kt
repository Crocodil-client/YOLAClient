package com.yola.client

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Imports a user-provided Bedrock APK into YOLA's private storage.
 *
 * This only validates and stores the APK. It does not install, launch, patch,
 * or load the game into YOLA. The publisher signature is not verified here.
 */
data class ImportedMinecraftApk(
    val versionName: String,
    val versionCode: Long,
    val buildVersion: String?,
    val sha256: String,
    val sizeBytes: Long,
    val gameLibrarySha256: String,
    val gameLibrarySizeBytes: Long,
    val filePath: String
)

object MinecraftApkImporter {
    private const val PREFS_NAME = "yola_game_import"
    private const val MAX_APK_SIZE_BYTES = 2L * 1024L * 1024L * 1024L
    private const val MAX_GAME_LIBRARY_BYTES = 1024L * 1024L * 1024L
    private const val REQUIRED_ARM64_LIBRARY = "lib/arm64-v8a/libminecraftpe.so"

    private data class NativeLibraryInfo(
        val sha256: String,
        val sizeBytes: Long
    )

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
        val librarySha256 = preferences.getString("game_library_sha256", null) ?: return null
        val versionCode = preferences.getLong("version_code", 0L)
        return ImportedMinecraftApk(
            versionName = versionName,
            versionCode = versionCode,
            buildVersion = preferences.getString("build_version", null)
                ?: MinecraftBuildVersionResolver.resolve(versionName, versionCode),
            sha256 = sha256,
            sizeBytes = preferences.getLong("size_bytes", canonicalFile.length()),
            gameLibrarySha256 = librarySha256,
            gameLibrarySizeBytes = preferences.getLong("game_library_size_bytes", 0L),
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

            val gameLibrary = inspectArm64GameLibrary(temporaryFile)
            val versionName = packageInfo.versionName?.takeIf { it.isNotBlank() } ?: "unknown"
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                packageInfo.versionCode.toLong()
            }
            val buildVersion = MinecraftBuildVersionResolver.resolve(versionName, versionCode)
            val apkSha256 = toHex(apkDigest.digest())
            val safeVersion = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destination = File(importDirectory, "minecraft-$safeVersion-${apkSha256.take(12)}.apk")

            if (destination.exists()) {
                if (destination.length() != copiedBytes) {
                    throw IOException("Файл с таким идентификатором уже существует и имеет другой размер.")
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
                filePath = destination.canonicalPath
            )

            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("path", imported.filePath)
                .putString("version_name", imported.versionName)
                .putLong("version_code", imported.versionCode)
                .putString("build_version", imported.buildVersion)
                .putString("sha256", imported.sha256)
                .putLong("size_bytes", imported.sizeBytes)
                .putString("game_library_sha256", imported.gameLibrarySha256)
                .putLong("game_library_size_bytes", imported.gameLibrarySizeBytes)
                .apply()

            return imported
        } catch (error: Exception) {
            temporaryFile.delete()
            throw error
        }
    }

    private fun inspectArm64GameLibrary(apkFile: File): NativeLibraryInfo {
        ZipFile(apkFile).use { apk ->
            val entry = apk.getEntry(REQUIRED_ARM64_LIBRARY)
                ?: throw IllegalArgumentException(
                    "В APK отсутствует lib/arm64-v8a/libminecraftpe.so."
                )

            if (entry.size in 1..19 || entry.size > MAX_GAME_LIBRARY_BYTES) {
                throw IllegalArgumentException("Размер ARM64 libminecraftpe.so выглядит некорректно.")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            apk.getInputStream(entry).buffered().use { input ->
                val header = ByteArray(20)
                var headerBytes = 0
                while (headerBytes < header.size) {
                    val read = input.read(header, headerBytes, header.size - headerBytes)
                    if (read < 0) {
                        throw IllegalArgumentException("libminecraftpe.so обрезан: ELF-заголовок неполный.")
                    }
                    headerBytes += read
                }

                val isElf = header[0] == 0x7f.toByte() &&
                    header[1] == 'E'.code.toByte() &&
                    header[2] == 'L'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
                val isElf64 = header[4].toInt() == 2
                val isLittleEndian = header[5].toInt() == 1
                val machine = (header[18].toInt() and 0xff) or
                    ((header[19].toInt() and 0xff) shl 8)

                if (!isElf || !isElf64 || !isLittleEndian || machine != 183) {
                    throw IllegalArgumentException(
                        "libminecraftpe.so не является ELF64 AArch64 (ARM64)."
                    )
                }

                digest.update(header)
                totalBytes = header.size.toLong()
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    totalBytes += read.toLong()
                    if (totalBytes > MAX_GAME_LIBRARY_BYTES) {
                        throw IllegalArgumentException("libminecraftpe.so превышает ограничение 1 ГБ.")
                    }
                    digest.update(buffer, 0, read)
                }
            }

            if (entry.size >= 0L && totalBytes != entry.size) {
                throw IllegalArgumentException("Размер libminecraftpe.so не совпадает с ZIP-записью.")
            }

            return NativeLibraryInfo(
                sha256 = toHex(digest.digest()),
                sizeBytes = totalBytes
            )
        }
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }

    @Suppress("DEPRECATION")
    private fun readPackageInfo(packageManager: PackageManager, apk: File): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
        }
    }
}

/**
 * Resolves Bedrock build labels without guessing from UUIDs or file names.
 *
 * Bedrock Android versionCode convention observed by CaramelClient:
 * 97 + YY + 0 + MM + BB -> 1.YY.MM.BB.
 */
internal object MinecraftBuildVersionResolver {
    private val dottedVersion = Regex("^(?:1\\.)?\\d{2}\\.\\d{1,3}(?:\\.\\d{1,3})?$")
    private val versionCodePattern = Regex("^97(\\d{2})0(\\d{2})(\\d{2})$")

    fun resolve(manifestVersion: String?, versionCode: Long): String? {
        val manifest = manifestVersion
            ?.trim()
            ?.substringBefore('-')
            ?.substringBefore('_')
        val normalizedManifest = manifest
            ?.takeIf { dottedVersion.matches(it) }
            ?.let { if (it.startsWith("1.")) it else "1.$it" }

        // Prefer a complete manifest version. If it only says "1.26.40",
        // the numeric versionCode can still identify the exact .00/.20/etc build.
        if (normalizedManifest != null && normalizedManifest.split('.').size >= 4) {
            return normalizedManifest
        }

        val match = versionCodePattern.matchEntire(versionCode.toString())
        if (match != null) {
            val year = match.groupValues[1]
            val month = match.groupValues[2]
            val build = match.groupValues[3]
            return "1.$year.$month.$build"
        }

        return normalizedManifest
    }
}

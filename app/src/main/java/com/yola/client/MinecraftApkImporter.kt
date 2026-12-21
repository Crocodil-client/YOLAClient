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
    val sha256: String,
    val sizeBytes: Long,
    val filePath: String
)

object MinecraftApkImporter {
    private const val PREFS_NAME = "yola_game_import"
    private const val MAX_APK_SIZE_BYTES = 2L * 1024L * 1024L * 1024L
    private const val REQUIRED_ARM64_LIBRARY = "lib/arm64-v8a/libminecraftpe.so"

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
        return ImportedMinecraftApk(
            versionName = versionName,
            versionCode = preferences.getLong("version_code", 0L),
            sha256 = sha256,
            sizeBytes = preferences.getLong("size_bytes", canonicalFile.length()),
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
            val digest = MessageDigest.getInstance("SHA-256")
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
                        digest.update(buffer, 0, read)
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

            ZipFile(temporaryFile).use { apk ->
                if (apk.getEntry(REQUIRED_ARM64_LIBRARY) == null) {
                    throw IllegalArgumentException(
                        "В APK отсутствует библиотека ARM64 libminecraftpe.so."
                    )
                }
            }

            val versionName = packageInfo.versionName?.takeIf { it.isNotBlank() } ?: "unknown"
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                packageInfo.versionCode.toLong()
            }
            val sha256 = digest.digest().joinToString("") { byte ->
                "%02x".format(Locale.ROOT, byte)
            }
            val safeVersion = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destination = File(importDirectory, "minecraft-$safeVersion-${sha256.take(12)}.apk")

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
                sha256 = sha256,
                sizeBytes = copiedBytes,
                filePath = destination.canonicalPath
            )

            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("path", imported.filePath)
                .putString("version_name", imported.versionName)
                .putLong("version_code", imported.versionCode)
                .putString("sha256", imported.sha256)
                .putLong("size_bytes", imported.sizeBytes)
                .apply()

            return imported
        } catch (error: Exception) {
            temporaryFile.delete()
            throw error
        }
    }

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

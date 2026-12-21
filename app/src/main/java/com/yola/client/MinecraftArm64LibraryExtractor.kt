package com.yola.client

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile

internal data class ExtractedArm64Library(
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String
)

internal data class Arm64NativeLibrarySnapshot(
    val directory: File,
    val apkSha256: String,
    val buildVersion: String?,
    val libraries: List<ExtractedArm64Library>,
    val totalBytes: Long
) {
    val gameLibrary: ExtractedArm64Library
        get() = libraries.first { it.fileName == "libminecraftpe.so" }
}

/**
 * Copies ARM64 .so entries out of a user-imported Bedrock APK into YOLA private storage.
 *
 * Files are written to a staging directory and published only after every ELF header, size and
 * digest has been checked. This does not load any library or start Minecraft.
 */
internal object MinecraftArm64LibraryExtractor {
    private const val APK_LIB_PREFIX = "lib/arm64-v8a/"
    private const val MANIFEST_FILE = "yola-native-libraries.properties"
    private const val MANIFEST_VERSION = "1"
    private const val MAX_MANIFEST_BYTES = 128L * 1024L
    private const val MAX_LIBRARY_COUNT = 256
    private const val MAX_SINGLE_LIBRARY_BYTES = 1024L * 1024L * 1024L
    private const val MAX_TOTAL_NATIVE_BYTES = 1792L * 1024L * 1024L
    private const val MIN_FREE_SPACE_AFTER_EXTRACTION = 64L * 1024L * 1024L
    private val safeLibraryName = Regex("^[A-Za-z0-9_+.-]+\\.so$")

    @Throws(IOException::class, IllegalArgumentException::class)
    fun extract(
        apkFile: File,
        destination: File,
        apkSha256: String,
        buildVersion: String?
    ): Arm64NativeLibrarySnapshot {
        require(apkFile.isFile) { "APK-файл для извлечения не найден." }
        require(apkSha256.matches(Regex("^[a-fA-F0-9]{64}$"))) {
            "Некорректный SHA-256 импортируемого APK."
        }

        if (destination.exists()) {
            val existing = readSnapshot(destination, apkSha256)
                ?: throw IOException("Папка нативных библиотек существует, но её манифест не совпадает с APK.")
            if (!verifyIntegrity(existing)) {
                throw IOException("Сохранённые ARM64-библиотеки изменены или повреждены.")
            }
            return existing
        }

        val parent = destination.parentFile
            ?: throw IOException("Не удалось определить папку нативных библиотек.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Не удалось создать папку нативных библиотек YOLA.")
        }

        val staging = File(parent, ".${destination.name}.staging")
        if (staging.exists() && !staging.deleteRecursively()) {
            throw IOException("Не удалось очистить временную папку извлечения.")
        }
        if (!staging.mkdirs()) {
            throw IOException("Не удалось создать временную папку извлечения.")
        }

        try {
            val expectedNativeBytes = estimateArm64NativeBytes(apkFile)
            if (!hasEnoughStorage(staging.usableSpace, expectedNativeBytes)) {
                throw IOException(
                    "Недостаточно свободного места для ARM64-библиотек: нужно примерно " +
                        "${expectedNativeBytes / (1024L * 1024L)} МиБ плюс резерв 64 МиБ."
                )
            }

            val records = mutableListOf<ExtractedArm64Library>()
            val seenNames = mutableSetOf<String>()
            var totalBytes = 0L

            ZipFile(apkFile).use { archive ->
                val entries = archive.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory || !entry.name.startsWith(APK_LIB_PREFIX)) continue

                    val name = entry.name.removePrefix(APK_LIB_PREFIX)
                    // Only direct children are loadable from the Android ABI library directory.
                    if (name.isBlank() || name.contains('/') || name.contains('\\')) continue
                    if (!name.endsWith(".so")) continue
                    if (!safeLibraryName.matches(name)) {
                        throw IllegalArgumentException("Недопустимое имя нативной библиотеки в APK: $name")
                    }
                    if (!seenNames.add(name)) {
                        throw IllegalArgumentException("В APK обнаружены повторяющиеся ARM64-библиотеки: $name")
                    }
                    if (records.size >= MAX_LIBRARY_COUNT) {
                        throw IllegalArgumentException("В APK слишком много ARM64-библиотек.")
                    }
                    if (entry.size > MAX_SINGLE_LIBRARY_BYTES) {
                        throw IllegalArgumentException("Нативная библиотека $name превышает 1 ГБ.")
                    }

                    val target = File(staging, name)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var written = 0L

                    archive.getInputStream(entry).buffered().use { input ->
                        val header = ByteArray(64)
                        var headerOffset = 0
                        while (headerOffset < header.size) {
                            val count = input.read(header, headerOffset, header.size - headerOffset)
                            if (count < 0) {
                                throw IllegalArgumentException("Нативная библиотека $name обрезана.")
                            }
                            headerOffset += count
                        }
                        if (!Arm64ElfHeaderValidator.isElf64Aarch64(header)) {
                            throw IllegalArgumentException("$name не является ELF64 AArch64.")
                        }

                        target.outputStream().buffered().use { output ->
                            if (!hasEnoughStorage(staging.usableSpace, header.size.toLong())) {
                                throw IOException(
                                    "Недостаточно свободного места во время распаковки ARM64-библиотек. " +
                                        "YOLA сохраняет резерв 64 МиБ."
                                )
                            }
                            output.write(header)
                            digest.update(header)
                            written = header.size.toLong()
                            totalBytes += written

                            val buffer = ByteArray(1024 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (!hasEnoughStorage(staging.usableSpace, count.toLong())) {
                                    throw IOException(
                                        "Недостаточно свободного места во время распаковки ARM64-библиотек. " +
                                            "YOLA сохраняет резерв 64 МиБ."
                                    )
                                }
                                written += count.toLong()
                                totalBytes += count.toLong()
                                if (written > MAX_SINGLE_LIBRARY_BYTES ||
                                    totalBytes > MAX_TOTAL_NATIVE_BYTES
                                ) {
                                    throw IllegalArgumentException("Извлечённые ARM64-библиотеки превышают лимит размера.")
                                }
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                        }
                    }

                    if (entry.size >= 0L && written != entry.size) {
                        throw IOException("Размер $name не совпадает с размером ZIP-записи.")
                    }
                    records += ExtractedArm64Library(
                        fileName = name,
                        sizeBytes = written,
                        sha256 = toHex(digest.digest())
                    )
                }
            }

            if (records.none { it.fileName == "libminecraftpe.so" }) {
                throw IllegalArgumentException("В APK не найдена ARM64-библиотека libminecraftpe.so.")
            }

            val manifest = Properties().apply {
                setProperty("manifest_version", MANIFEST_VERSION)
                setProperty("apk_sha256", apkSha256.lowercase())
                setProperty("build_version", buildVersion.orEmpty())
                setProperty("library_count", records.size.toString())
                setProperty("total_bytes", totalBytes.toString())
                setProperty("library_names", records.map { it.fileName }.sorted().joinToString(","))
                records.forEach { record ->
                    setProperty("library.${record.fileName}.size", record.sizeBytes.toString())
                    setProperty("library.${record.fileName}.sha256", record.sha256)
                }
            }

            val temporaryManifest = File(staging, "$MANIFEST_FILE.tmp")
            temporaryManifest.outputStream().buffered().use { manifest.store(it, "YOLA ARM64 library inventory") }
            if (!temporaryManifest.renameTo(File(staging, MANIFEST_FILE))) {
                throw IOException("Не удалось записать манифест ARM64-библиотек.")
            }

            if (!staging.renameTo(destination)) {
                throw IOException("Не удалось опубликовать проверенные ARM64-библиотеки.")
            }

            return Arm64NativeLibrarySnapshot(
                directory = destination.canonicalFile,
                apkSha256 = apkSha256.lowercase(),
                buildVersion = buildVersion,
                libraries = records.sortedBy { it.fileName },
                totalBytes = totalBytes
            )
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    /**
     * Checks capacity without adding values, avoiding overflow for untrusted sizes.
     * A reserve is kept free after extraction for normal app operation.
     */
    internal fun hasEnoughStorage(
        availableBytes: Long,
        requiredBytes: Long,
        reserveBytes: Long = MIN_FREE_SPACE_AFTER_EXTRACTION
    ): Boolean {
        return availableBytes >= 0L &&
            requiredBytes >= 0L &&
            reserveBytes >= 0L &&
            requiredBytes <= availableBytes &&
            reserveBytes <= availableBytes - requiredBytes
    }

    /** Reads ZIP central-directory sizes before writing any extracted library. */
    private fun estimateArm64NativeBytes(apkFile: File): Long {
        val seenNames = mutableSetOf<String>()
        var totalBytes = 0L
        var libraryCount = 0
        var foundGameLibrary = false

        ZipFile(apkFile).use { archive ->
            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || !entry.name.startsWith(APK_LIB_PREFIX)) continue

                val name = entry.name.removePrefix(APK_LIB_PREFIX)
                if (name.isBlank() || name.contains('/') || name.contains(92.toChar())) continue
                if (!name.endsWith(".so")) continue
                if (!safeLibraryName.matches(name)) {
                    throw IllegalArgumentException("Недопустимое имя нативной библиотеки в APK: $name")
                }
                if (!seenNames.add(name)) {
                    throw IllegalArgumentException("В APK обнаружены повторяющиеся ARM64-библиотеки: $name")
                }
                if (libraryCount >= MAX_LIBRARY_COUNT) {
                    throw IllegalArgumentException("В APK слишком много ARM64-библиотек.")
                }
                libraryCount++

                if (entry.size < 0L) {
                    throw IOException("Не удалось определить распакованный размер библиотеки $name.")
                }
                if (entry.size > MAX_SINGLE_LIBRARY_BYTES) {
                    throw IllegalArgumentException("Нативная библиотека $name превышает 1 ГБ.")
                }
                if (entry.size > MAX_TOTAL_NATIVE_BYTES - totalBytes) {
                    throw IllegalArgumentException("Суммарный размер ARM64-библиотек превышает допустимый лимит.")
                }
                totalBytes += entry.size
                if (name == "libminecraftpe.so") foundGameLibrary = true
            }
        }

        if (!foundGameLibrary) {
            throw IllegalArgumentException("В APK не найдена ARM64-библиотека libminecraftpe.so.")
        }
        return totalBytes
    }

    fun readSnapshot(directory: File, expectedApkSha256: String): Arm64NativeLibrarySnapshot? {
        return try {
            if (!expectedApkSha256.matches(Regex("^[a-fA-F0-9]{64}$"))) return null

            val root = directory.canonicalFile
            val manifestFile = File(root, MANIFEST_FILE)
            if (!root.isDirectory || !manifestFile.isFile ||
                manifestFile.length() !in 1L..MAX_MANIFEST_BYTES
            ) {
                return null
            }

            val properties = Properties()
            FileInputStream(manifestFile).use { input -> properties.load(input) }
            if (properties.getProperty("manifest_version") != MANIFEST_VERSION ||
                properties.getProperty("apk_sha256") != expectedApkSha256.lowercase()
            ) {
                return null
            }

            val namesValue = properties.getProperty("library_names") ?: return null
            val names = namesValue.split(',')
            if (names.size !in 1..MAX_LIBRARY_COUNT ||
                names.any { it.isBlank() || !safeLibraryName.matches(it) } ||
                names.toSet().size != names.size ||
                "libminecraftpe.so" !in names
            ) {
                return null
            }

            val declaredCount = properties.getProperty("library_count")?.toIntOrNull()
                ?: return null
            if (declaredCount != names.size) return null

            val totalBytes = properties.getProperty("total_bytes")?.toLongOrNull()
                ?: return null
            if (totalBytes !in 64L..MAX_TOTAL_NATIVE_BYTES) return null

            var verifiedTotalBytes = 0L
            val records = names.map { name ->
                val file = File(root, name).canonicalFile
                if (file.parentFile != root || !file.isFile) return null

                val size = properties.getProperty("library.$name.size")?.toLongOrNull()
                    ?: return null
                if (size !in 64L..MAX_SINGLE_LIBRARY_BYTES ||
                    size > MAX_TOTAL_NATIVE_BYTES - verifiedTotalBytes
                ) {
                    return null
                }
                verifiedTotalBytes += size

                val hash = properties.getProperty("library.$name.sha256")
                    ?.takeIf { it.matches(Regex("^[a-fA-F0-9]{64}$")) }
                    ?.lowercase()
                    ?: return null
                if (file.length() != size) return null
                ExtractedArm64Library(name, size, hash)
            }
            if (verifiedTotalBytes != totalBytes) return null

            Arm64NativeLibrarySnapshot(
                directory = root,
                apkSha256 = expectedApkSha256.lowercase(),
                buildVersion = properties.getProperty("build_version")?.ifBlank { null },
                libraries = records.sortedBy { it.fileName },
                totalBytes = verifiedTotalBytes
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Re-hashes every staged library before a future native host loads any of them. */
    fun verifyIntegrity(snapshot: Arm64NativeLibrarySnapshot): Boolean {
        return runCatching {
            snapshot.libraries.all { record ->
                val file = File(snapshot.directory, record.fileName).canonicalFile
                file.parentFile == snapshot.directory.canonicalFile &&
                    file.isFile && file.length() == record.sizeBytes &&
                    sha256(file) == record.sha256
            }
        }.getOrDefault(false)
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
        return toHex(digest.digest())
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { byte -> "%02x".format(java.util.Locale.ROOT, byte) }
}

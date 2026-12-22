package com.yola.client

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

internal data class DexClassDefinition(
    val descriptor: String,
    val superclassDescriptor: String?
)

internal data class DexClassHierarchySnapshot(
    val superclasses: Map<String, String?>,
    val parsedDexFiles: Int,
    val diagnostics: List<String>
) {
    fun inspectActivity(activityName: String): ActivitySuperclassReport {
        val currentActivity = toDescriptor(activityName)
        val chain = mutableListOf(activityName)
        val visited = mutableSetOf<String>()
        var current = currentActivity

        repeat(MAX_SUPERCLASS_DEPTH) {
            when (current) {
                GAME_ACTIVITY_DESCRIPTOR -> return ActivitySuperclassReport(
                    activityName,
                    chain,
                    ActivitySuperclassReport.Kind.GAME_ACTIVITY
                )
                NATIVE_ACTIVITY_DESCRIPTOR -> return ActivitySuperclassReport(
                    activityName,
                    chain,
                    ActivitySuperclassReport.Kind.NATIVE_ACTIVITY
                )
                PLATFORM_ACTIVITY_DESCRIPTOR -> return ActivitySuperclassReport(
                    activityName,
                    chain,
                    ActivitySuperclassReport.Kind.PLATFORM_ACTIVITY
                )
            }

            if (!visited.add(current)) {
                return ActivitySuperclassReport(
                    activityName, chain, ActivitySuperclassReport.Kind.CYCLE
                )
            }

            val superclass = superclasses[current]
                ?: return ActivitySuperclassReport(
                    activityName,
                    chain,
                    if (chain.size == 1) {
                        ActivitySuperclassReport.Kind.CLASS_NOT_FOUND_IN_DEX
                    } else {
                        ActivitySuperclassReport.Kind.UNRESOLVED_SUPERCLASS
                    }
                )

            chain += toClassName(superclass)
            current = superclass
        }

        return ActivitySuperclassReport(
            activityName, chain, ActivitySuperclassReport.Kind.DEPTH_LIMIT
        )
    }

    companion object {
        private const val MAX_SUPERCLASS_DEPTH = 32
        private const val GAME_ACTIVITY_NAME = "com.google.androidgamesdk.GameActivity"
        private const val NATIVE_ACTIVITY_NAME = "android.app.NativeActivity"
        private const val PLATFORM_ACTIVITY_NAME = "android.app.Activity"
        private const val GAME_ACTIVITY_DESCRIPTOR = "Lcom/google/androidgamesdk/GameActivity;"
        private const val NATIVE_ACTIVITY_DESCRIPTOR = "Landroid/app/NativeActivity;"
        private const val PLATFORM_ACTIVITY_DESCRIPTOR = "Landroid/app/Activity;"

        private fun toDescriptor(className: String): String =
            "L" + className.replace('.', '/') + ";"

        private fun toClassName(descriptor: String): String =
            descriptor.removePrefix("L").removeSuffix(";").replace('/', '.')
    }
}

internal data class ActivitySuperclassReport(
    val activityName: String,
    val chain: List<String>,
    val kind: Kind
) {
    enum class Kind {
        GAME_ACTIVITY,
        NATIVE_ACTIVITY,
        PLATFORM_ACTIVITY,
        CLASS_NOT_FOUND_IN_DEX,
        UNRESOLVED_SUPERCLASS,
        CYCLE,
        DEPTH_LIMIT
    }
}

/**
 * Reads only DEX string/type/class-definition tables. It never creates a ClassLoader
 * and never defines, verifies, initializes, or executes imported classes.
 *
 * Supports standard DEX versions 035-040. DEX 041 container files are intentionally
 * reported as unsupported until multi-header/container offsets are implemented.
 */
internal object DexClassHierarchyReader {
    private const val HEADER_SIZE = 0x70
    private const val STRING_ID_SIZE = 4
    private const val TYPE_ID_SIZE = 4
    private const val CLASS_DEF_SIZE = 32
    private const val MAX_DEX_FILES = 128
    private const val MAX_SINGLE_DEX_BYTES = 64L * 1024L * 1024L
    private const val MAX_TOTAL_DEX_BYTES = 128L * 1024L * 1024L
    private const val MAX_STRING_IDS = 2_000_000L
    private const val MAX_TYPE_IDS = 65_535L
    private const val MAX_CLASS_DEFS = 1_000_000L
    private const val MAX_STRING_UTF16_UNITS = 1_000_000L
    private const val NO_INDEX = 0xffff_ffffL
    private val dexEntryName = Regex("^classes(?:[2-9]|[1-9][0-9]+)?\\.dex$")

    fun readArchive(apk: File): DexClassHierarchySnapshot {
        val definitions = linkedMapOf<String, String?>()
        val diagnostics = mutableListOf<String>()
        var dexCount = 0
        var dexEntriesSeen = 0
        var totalBytes = 0L

        ZipFile(apk).use { archive ->
            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || !dexEntryName.matches(entry.name)) continue

                if (dexEntriesSeen >= MAX_DEX_FILES) {
                    diagnostics += "Превышено ограничение $MAX_DEX_FILES DEX-файлов; остаток не анализировался."
                    break
                }
                dexEntriesSeen++
                if (entry.size !in HEADER_SIZE.toLong()..MAX_SINGLE_DEX_BYTES) {
                    diagnostics += "${entry.name}: размер вне допустимого диапазона для статического анализа."
                    continue
                }
                if (entry.size > MAX_TOTAL_DEX_BYTES - totalBytes) {
                    diagnostics += "Превышен общий лимит DEX-данных $MAX_TOTAL_DEX_BYTES байт; остаток не анализировался."
                    break
                }

                try {
                    val bytes = archive.getInputStream(entry).use {
                        readBounded(it, MAX_SINGLE_DEX_BYTES)
                    }
                    if (bytes.size.toLong() != entry.size) {
                        throw IllegalArgumentException("распакованный размер не совпадает с ZIP-каталогом")
                    }
                    totalBytes += bytes.size.toLong()
                    val parsed = parse(bytes)
                    val duplicate = parsed.firstOrNull {
                        definitions.containsKey(it.descriptor)
                    }
                    require(duplicate == null) {
                        "повторное определение класса ${duplicate?.descriptor}"
                    }
                    parsed.forEach { definition ->
                        definitions[definition.descriptor] = definition.superclassDescriptor
                    }
                    dexCount++
                } catch (failure: Exception) {
                    diagnostics += "${entry.name}: ${failure.message ?: "не удалось разобрать DEX"}"
                }
            }
        }

        return DexClassHierarchySnapshot(
            superclasses = definitions,
            parsedDexFiles = dexCount,
            diagnostics = diagnostics
        )
    }

    internal fun parse(bytes: ByteArray): List<DexClassDefinition> {
        require(bytes.size >= HEADER_SIZE) { "DEX header is truncated" }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        val magic = ByteArray(8)
        buffer.position(0)
        buffer.get(magic)
        val magicText = magic.toString(Charsets.ISO_8859_1)
        val supportedVersion = magicText.matches(Regex("^dex\\n03[5-9]\\u0000$")) ||
            magicText == "dex\n040\u0000"
        require(supportedVersion) {
            "unsupported DEX magic/version: ${magicText.replace("\u0000", "")}"
        }

        val declaredFileSize = readU32(buffer, 32)
        require(declaredFileSize == bytes.size.toLong()) { "DEX file_size does not match archive entry size" }
        require(readU32(buffer, 36) == HEADER_SIZE.toLong()) { "unsupported DEX header_size" }
        require(readU32(buffer, 40) == 0x12345678L) { "DEX endianness is not standard little-endian" }

        val stringCount = readU32(buffer, 56)
        val stringOffset = readU32(buffer, 60)
        val typeCount = readU32(buffer, 64)
        val typeOffset = readU32(buffer, 68)
        val classCount = readU32(buffer, 96)
        val classOffset = readU32(buffer, 100)

        validateTable(bytes.size, stringCount, stringOffset, STRING_ID_SIZE, MAX_STRING_IDS, "string_ids")
        validateTable(bytes.size, typeCount, typeOffset, TYPE_ID_SIZE, MAX_TYPE_IDS, "type_ids")
        validateTable(bytes.size, classCount, classOffset, CLASS_DEF_SIZE, MAX_CLASS_DEFS, "class_defs")

        val strings = HashMap<Long, String>()
        val typeDescriptors = Array(typeCount.toInt()) { index ->
            val descriptorIndex = readU32(buffer, typeOffset.toInt() + index * TYPE_ID_SIZE)
            require(descriptorIndex < stringCount) { "type_id references invalid string index" }
            strings.getOrPut(descriptorIndex) {
                val stringDataOffset = readU32(
                    buffer,
                    stringOffset.toInt() + descriptorIndex.toInt() * STRING_ID_SIZE
                )
                readMutf8String(bytes, stringDataOffset)
            }
        }

        val result = ArrayList<DexClassDefinition>(classCount.toInt())
        val seenClasses = HashSet<String>(classCount.toInt())
        repeat(classCount.toInt()) { index ->
            val itemOffset = classOffset.toInt() + index * CLASS_DEF_SIZE
            val classIndex = readU32(buffer, itemOffset)
            val superclassIndex = readU32(buffer, itemOffset + 8)
            require(classIndex < typeCount) { "class_def references invalid class type index" }

            val descriptor = typeDescriptors[classIndex.toInt()]
            require(isClassDescriptor(descriptor)) { "class_def class_idx is not a class descriptor" }
            val superclass = if (superclassIndex == NO_INDEX) {
                null
            } else {
                require(superclassIndex < typeCount) { "class_def references invalid superclass type index" }
                typeDescriptors[superclassIndex.toInt()].also {
                    require(isClassDescriptor(it)) { "superclass_idx is not a class descriptor" }
                }
            }
            require(seenClasses.add(descriptor)) { "duplicate class definition $descriptor" }
            result += DexClassDefinition(descriptor, superclass)
        }
        return result
    }

    private fun readBounded(input: java.io.InputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count.toLong()
            require(total <= limit) { "DEX entry exceeds analysis limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun validateTable(
        fileSize: Int,
        count: Long,
        offset: Long,
        itemSize: Int,
        maxCount: Long,
        label: String
    ) {
        require(count <= maxCount) { "$label count exceeds analysis limit" }
        if (count == 0L) {
            require(offset == 0L || offset <= fileSize.toLong()) { "$label offset is out of bounds" }
            return
        }
        require(offset >= HEADER_SIZE.toLong()) { "$label offset overlaps the DEX header" }
        require(offset <= fileSize.toLong()) { "$label offset is out of bounds" }
        val bytesRequired = count * itemSize.toLong()
        require(bytesRequired <= fileSize.toLong() - offset) { "$label table exceeds DEX bounds" }
    }

    private fun readMutf8String(bytes: ByteArray, rawOffset: Long): String {
        require(rawOffset in HEADER_SIZE.toLong() until bytes.size.toLong()) { "string_data offset is out of bounds" }
        var offset = rawOffset.toInt()
        val (utf16Length, afterLength) = readUleb128(bytes, offset)
        require(utf16Length <= MAX_STRING_UTF16_UNITS) { "string_data length exceeds analysis limit" }
        offset = afterLength

        val result = StringBuilder(utf16Length.toInt())
        while (offset < bytes.size) {
            val first = bytes[offset].toInt() and 0xff
            offset++
            if (first == 0) {
                require(result.length.toLong() == utf16Length) { "MUTF-8 utf16_size mismatch" }
                return result.toString()
            }

            val codeUnit = when {
                first in 0x01..0x7f -> first
                (first and 0xe0) == 0xc0 -> {
                    require(offset < bytes.size) { "truncated two-byte MUTF-8 sequence" }
                    val second = bytes[offset++].toInt() and 0xff
                    require((second and 0xc0) == 0x80) { "invalid MUTF-8 continuation byte" }
                    val value = ((first and 0x1f) shl 6) or (second and 0x3f)
                    require(value == 0 || value >= 0x80) { "overlong MUTF-8 sequence" }
                    value
                }
                (first and 0xf0) == 0xe0 -> {
                    require(offset + 1 < bytes.size) { "truncated three-byte MUTF-8 sequence" }
                    val second = bytes[offset++].toInt() and 0xff
                    val third = bytes[offset++].toInt() and 0xff
                    require((second and 0xc0) == 0x80 && (third and 0xc0) == 0x80) {
                        "invalid MUTF-8 continuation byte"
                    }
                    val value = ((first and 0x0f) shl 12) or
                        ((second and 0x3f) shl 6) or
                        (third and 0x3f)
                    require(value >= 0x800) { "overlong MUTF-8 sequence" }
                    value
                }
                else -> throw IllegalArgumentException("invalid MUTF-8 leading byte")
            }
            result.append(codeUnit.toChar())
            require(result.length.toLong() <= utf16Length) { "MUTF-8 string exceeds declared length" }
        }
        throw IllegalArgumentException("unterminated MUTF-8 string")
    }

    private fun readUleb128(bytes: ByteArray, startOffset: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var offset = startOffset
        repeat(5) {
            require(offset < bytes.size) { "truncated uleb128" }
            val value = bytes[offset++].toInt() and 0xff
            result = result or ((value and 0x7f).toLong() shl shift)
            if ((value and 0x80) == 0) return result to offset
            shift += 7
        }
        throw IllegalArgumentException("uleb128 exceeds five bytes")
    }

    private fun readU32(buffer: ByteBuffer, offset: Int): Long =
        buffer.getInt(offset).toLong() and 0xffff_ffffL

    private fun isClassDescriptor(value: String): Boolean =
        value.length >= 3 &&
            value.startsWith("L") &&
            value.endsWith(";") &&
            value.substring(1, value.lastIndex).none { it == '.' || it == ';' || it == '[' }

    private const val GAME_ACTIVITY_DESCRIPTOR = "Lcom/google/androidgamesdk/GameActivity;"
    private const val NATIVE_ACTIVITY_DESCRIPTOR = "Landroid/app/NativeActivity;"
    private const val PLATFORM_ACTIVITY_DESCRIPTOR = "Landroid/app/Activity;"
    private const val GAME_ACTIVITY_NAME = "com.google.androidgamesdk.GameActivity"
    private const val NATIVE_ACTIVITY_NAME = "android.app.NativeActivity"
    private const val PLATFORM_ACTIVITY_NAME = "android.app.Activity"
}

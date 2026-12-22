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

internal data class DexNativeMethod(
    val ownerDescriptor: String,
    val name: String,
    val parameterDescriptors: List<String>,
    val returnDescriptor: String,
    val accessFlags: Long
) {
    val ownerClassName: String
        get() = ownerDescriptor.removePrefix("L").removeSuffix(";").replace('/', '.')

    val signature: String
        get() = parameterDescriptors.joinToString(prefix = "(", postfix = ")$returnDescriptor")

    val jniShortSymbol: String
        get() = JniSymbolNameEncoder.shortName(ownerDescriptor, name)

    val jniLongSymbol: String
        get() = JniSymbolNameEncoder.longName(ownerDescriptor, name, parameterDescriptors)
}

internal data class DexParsedFile(
    val classes: List<DexClassDefinition>,
    val nativeMethods: List<DexNativeMethod>,
    val overloadedMethodKeys: Set<Pair<String, String>> = emptySet()
)

internal data class DexJniExportMatch(
    val method: DexNativeMethod,
    val exportedSymbol: String
)

internal object DexNativeMethodExportMatcher {
    fun match(
        nativeMethods: List<DexNativeMethod>,
        exportedSymbols: Set<String>,
        overloadedMethodKeys: Set<Pair<String, String>> = emptySet()
    ): List<DexJniExportMatch> {
        return nativeMethods.mapNotNull { method ->
            val overloaded = (method.ownerDescriptor to method.name) in overloadedMethodKeys
            val candidates = if (overloaded) {
                listOf(method.jniLongSymbol)
            } else {
                listOf(method.jniLongSymbol, method.jniShortSymbol)
            }
            val match = candidates.firstOrNull { it in exportedSymbols }
                ?: return@mapNotNull null
            DexJniExportMatch(method, match)
        }
    }
}

internal object JniSymbolNameEncoder {
    fun shortName(ownerDescriptor: String, methodName: String): String {
        val className = ownerDescriptor.removePrefix("L").removeSuffix(";")
        return "Java_${mangle(className)}_${mangle(methodName)}"
    }

    fun longName(
        ownerDescriptor: String,
        methodName: String,
        parameterDescriptors: List<String>
    ): String = shortName(ownerDescriptor, methodName) +
        "__" + mangle(parameterDescriptors.joinToString(""))

    internal fun mangle(value: String): String = buildString {
        value.forEach { char ->
            when (char) {
                '_' -> append("_1")
                ';' -> append("_2")
                '[' -> append("_3")
                '/' -> append('_')
                in 'A'..'Z', in 'a'..'z', in '0'..'9' -> append(char)
                else -> append("_0").append(char.code.toString(16).padStart(4, '0'))
            }
        }
    }
}

internal data class DexClassHierarchySnapshot(
    val superclasses: Map<String, String?>,
    val parsedDexFiles: Int,
    val diagnostics: List<String>,
    val nativeMethods: List<DexNativeMethod> = emptyList(),
    val overloadedMethodKeys: Set<Pair<String, String>> = emptySet()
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
 * Reads DEX string/type/prototype/method/class-definition and encoded class-data tables.
 * It never creates a ClassLoader and never defines, verifies, initializes, or executes
 * imported classes. Native method declarations are metadata records, not calls.
 *
 * Supports standard DEX versions 035-040. DEX 041 container files are intentionally
 * reported as unsupported until multi-header/container offsets are implemented.
 */
internal object DexClassHierarchyReader {
    private const val HEADER_SIZE = 0x70
    private const val STRING_ID_SIZE = 4
    private const val TYPE_ID_SIZE = 4
    private const val PROTO_ID_SIZE = 12
    private const val FIELD_ID_SIZE = 8
    private const val METHOD_ID_SIZE = 8
    private const val CLASS_DEF_SIZE = 32
    private const val MAX_MEMBER_IDS = 65_535L
    private const val MAX_NATIVE_METHODS = 65_535
    private const val ACC_NATIVE = 0x100L
    private const val ACC_ABSTRACT = 0x400L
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
        val nativeMethods = mutableListOf<DexNativeMethod>()
        val overloadedMethodKeys = mutableSetOf<Pair<String, String>>()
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
                    val duplicate = parsed.classes.firstOrNull {
                        definitions.containsKey(it.descriptor)
                    }
                    require(duplicate == null) {
                        "повторное определение класса ${duplicate?.descriptor}"
                    }
                    require(nativeMethods.size + parsed.nativeMethods.size <= MAX_NATIVE_METHODS) {
                        "Общее число DEX native-методов превышает лимит $MAX_NATIVE_METHODS."
                    }
                    parsed.classes.forEach { definition ->
                        definitions[definition.descriptor] = definition.superclassDescriptor
                    }
                    nativeMethods += parsed.nativeMethods
                    overloadedMethodKeys += parsed.overloadedMethodKeys
                    dexCount++
                } catch (failure: Exception) {
                    diagnostics += "${entry.name}: ${failure.message ?: "не удалось разобрать DEX"}"
                }
            }
        }

        return DexClassHierarchySnapshot(
            superclasses = definitions,
            parsedDexFiles = dexCount,
            diagnostics = diagnostics,
            nativeMethods = nativeMethods,
            overloadedMethodKeys = overloadedMethodKeys
        )
    }

    internal fun parse(bytes: ByteArray): DexParsedFile {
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

        val protoCount = readU32(buffer, 72)
        val protoOffset = readU32(buffer, 76)
        val fieldCount = readU32(buffer, 80)
        val fieldOffset = readU32(buffer, 84)
        val methodCount = readU32(buffer, 88)
        val methodOffset = readU32(buffer, 92)
        val stringCount = readU32(buffer, 56)
        val stringOffset = readU32(buffer, 60)
        val typeCount = readU32(buffer, 64)
        val typeOffset = readU32(buffer, 68)
        val classCount = readU32(buffer, 96)
        val classOffset = readU32(buffer, 100)

        validateTable(bytes.size, stringCount, stringOffset, STRING_ID_SIZE, MAX_STRING_IDS, "string_ids")
        validateTable(bytes.size, typeCount, typeOffset, TYPE_ID_SIZE, MAX_TYPE_IDS, "type_ids")
        validateTable(bytes.size, protoCount, protoOffset, PROTO_ID_SIZE, MAX_MEMBER_IDS, "proto_ids")
        validateTable(bytes.size, fieldCount, fieldOffset, FIELD_ID_SIZE, MAX_MEMBER_IDS, "field_ids")
        validateTable(bytes.size, methodCount, methodOffset, METHOD_ID_SIZE, MAX_MEMBER_IDS, "method_ids")
        validateTable(bytes.size, classCount, classOffset, CLASS_DEF_SIZE, MAX_CLASS_DEFS, "class_defs")

        val strings = HashMap<Long, String>()
        fun stringAt(stringIndex: Long): String {
            require(stringIndex < stringCount) { "string index is out of bounds" }
            return strings.getOrPut(stringIndex) {
                val stringDataOffset = readU32(
                    buffer,
                    stringOffset.toInt() + stringIndex.toInt() * STRING_ID_SIZE
                )
                readMutf8String(bytes, stringDataOffset)
            }
        }

        val typeDescriptors = Array(typeCount.toInt()) { index ->
            val descriptorIndex = readU32(buffer, typeOffset.toInt() + index * TYPE_ID_SIZE)
            val descriptor = stringAt(descriptorIndex)
            require(isTypeDescriptor(descriptor)) { "type_id contains an invalid descriptor" }
            descriptor
        }

        val prototypes = Array(protoCount.toInt()) { index ->
            val itemOffset = protoOffset.toInt() + index * PROTO_ID_SIZE
            val shortyIndex = readU32(buffer, itemOffset)
            val returnTypeIndex = readU32(buffer, itemOffset + 4)
            val parametersOffset = readU32(buffer, itemOffset + 8)
            val shorty = stringAt(shortyIndex)
            require(returnTypeIndex < typeCount) { "proto_id return type index is out of bounds" }
            val returnType = typeDescriptors[returnTypeIndex.toInt()]
            val parameters = if (parametersOffset == 0L) {
                emptyList()
            } else {
                require(parametersOffset >= HEADER_SIZE.toLong() &&
                    parametersOffset <= bytes.size.toLong() - 4L &&
                    parametersOffset % 4L == 0L
                ) {
                    "proto_id parameters_off is out of bounds or misaligned"
                }
                val parameterCount = readU32(buffer, parametersOffset.toInt())
                require(parameterCount <= MAX_MEMBER_IDS) { "proto parameter count exceeds analysis limit" }
                val tableSize = parameterCount * 2L
                require(tableSize <= bytes.size.toLong() - parametersOffset - 4L) {
                    "proto type_list is out of bounds"
                }
                List(parameterCount.toInt()) { parameterIndex ->
                    val typeIndex = buffer.getShort(
                        parametersOffset.toInt() + 4 + parameterIndex * 2
                    ).toInt() and 0xffff
                    require(typeIndex.toLong() < typeCount) { "proto parameter type index is out of bounds" }
                    typeDescriptors[typeIndex].also {
                        require(it != "V") { "proto parameters cannot have the void type" }
                    }
                }
            }
            val expectedShorty = buildString {
                append(shortyTypeCode(returnType))
                parameters.forEach { append(shortyTypeCode(it)) }
            }
            require(shorty == expectedShorty) {
                "proto_id shorty descriptor does not match its types"
            }
            DexPrototype(parameters, returnType)
        }

        val methodIds = Array(methodCount.toInt()) { index ->
            val itemOffset = methodOffset.toInt() + index * METHOD_ID_SIZE
            val classIndex = buffer.getShort(itemOffset).toInt() and 0xffff
            val protoIndex = buffer.getShort(itemOffset + 2).toInt() and 0xffff
            val nameIndex = readU32(buffer, itemOffset + 4)
            require(classIndex.toLong() < typeCount) { "method_id class index is out of bounds" }
            require(protoIndex.toLong() < protoCount) { "method_id proto index is out of bounds" }
            DexMethodId(
                classIndex = classIndex,
                name = stringAt(nameIndex),
                prototype = prototypes[protoIndex]
            )
        }

        val result = ArrayList<DexClassDefinition>(classCount.toInt())
        val nativeMethods = mutableListOf<DexNativeMethod>()
        val overloadedMethodKeys = mutableSetOf<Pair<String, String>>()
        val seenClasses = HashSet<String>(classCount.toInt())
        repeat(classCount.toInt()) { index ->
            val itemOffset = classOffset.toInt() + index * CLASS_DEF_SIZE
            val classIndex = readU32(buffer, itemOffset)
            val superclassIndex = readU32(buffer, itemOffset + 8)
            val classDataOffset = readU32(buffer, itemOffset + 24)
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

            if (classDataOffset != 0L) {
                val classMethods = readClassNativeMethods(
                    bytes = bytes,
                    classDataOffset = classDataOffset,
                    classIndex = classIndex.toInt(),
                    ownerDescriptor = descriptor,
                    fieldCount = fieldCount,
                    methodIds = methodIds
                )
                nativeMethods += classMethods.nativeMethods
                overloadedMethodKeys += classMethods.overloadedMethodKeys
                require(nativeMethods.size <= MAX_NATIVE_METHODS) {
                    "DEX native-method count exceeds analysis limit $MAX_NATIVE_METHODS."
                }
            }
        }
        return DexParsedFile(result, nativeMethods, overloadedMethodKeys)
    }

    private data class DexClassDataMethods(
        val nativeMethods: List<DexNativeMethod>,
        val overloadedMethodKeys: Set<Pair<String, String>>
    )

    private data class DexPrototype(
        val parameters: List<String>,
        val returnType: String
    )

    private data class DexMethodId(
        val classIndex: Int,
        val name: String,
        val prototype: DexPrototype
    )

    private fun readClassNativeMethods(
        bytes: ByteArray,
        classDataOffset: Long,
        classIndex: Int,
        ownerDescriptor: String,
        fieldCount: Long,
        methodIds: Array<DexMethodId>
    ): DexClassDataMethods {
        require(classDataOffset in HEADER_SIZE.toLong() until bytes.size.toLong()) {
            "class_data_off is out of bounds"
        }
        var offset = classDataOffset.toInt()

        fun readVarint(): Long {
            val decoded = readUleb128(bytes, offset)
            offset = decoded.second
            return decoded.first
        }

        val staticFieldCount = readVarint()
        val instanceFieldCount = readVarint()
        val directMethodCount = readVarint()
        val virtualMethodCount = readVarint()
        require(staticFieldCount <= fieldCount && instanceFieldCount <= fieldCount) {
            "class_data field count exceeds field_ids"
        }
        require(directMethodCount <= methodIds.size.toLong() &&
            virtualMethodCount <= methodIds.size.toLong()
        ) {
            "class_data method count exceeds method_ids"
        }
        require(directMethodCount + virtualMethodCount <= methodIds.size.toLong()) {
            "class_data method total exceeds method_ids"
        }

        fun skipEncodedFields(count: Long) {
            var previousIndex = 0L
            repeat(count.toInt()) { itemIndex ->
                val diff = readVarint()
                val flags = readVarint()
                require(diff <= 0xffff_ffffL && flags <= 0xffff_ffffL) {
                    "encoded_field ULEB128 exceeds uint32"
                }
                require(itemIndex == 0 || diff > 0L) {
                    "encoded_field indices are not strictly increasing"
                }
                previousIndex += diff
                require(previousIndex < fieldCount) {
                    "encoded_field index is out of bounds"
                }
            }
        }
        skipEncodedFields(staticFieldCount)
        skipEncodedFields(instanceFieldCount)

        val result = mutableListOf<DexNativeMethod>()
        val declaredMethodNames = mutableListOf<String>()
        val seenMethodIndices = HashSet<Long>()
        fun readEncodedMethods(count: Long) {
            var previousIndex = 0L
            repeat(count.toInt()) { itemIndex ->
                val diff = readVarint()
                val accessFlags = readVarint()
                val codeOffset = readVarint()
                require(diff <= 0xffff_ffffL &&
                    accessFlags <= 0xffff_ffffL &&
                    codeOffset <= 0xffff_ffffL
                ) {
                    "encoded_method ULEB128 exceeds uint32"
                }
                require(itemIndex == 0 || diff > 0L) {
                    "encoded_method indices are not strictly increasing"
                }
                previousIndex += diff
                require(previousIndex < methodIds.size.toLong()) {
                    "encoded_method index is out of bounds"
                }
                require(seenMethodIndices.add(previousIndex)) {
                    "class_data direct/virtual method index is duplicated"
                }
                val method = methodIds[previousIndex.toInt()]
                require(method.classIndex == classIndex) {
                    "encoded_method refers to a method owned by a different class"
                }
                declaredMethodNames += method.name
                val isNative = (accessFlags and ACC_NATIVE) != 0L
                val isAbstract = (accessFlags and ACC_ABSTRACT) != 0L
                require(!(isNative || isAbstract) || codeOffset == 0L) {
                    "native/abstract encoded_method must not have a code_item"
                }
                require(!(isNative && isAbstract)) {
                    "encoded_method cannot be both native and abstract"
                }
                if (isNative) {
                    result += DexNativeMethod(
                        ownerDescriptor = ownerDescriptor,
                        name = method.name,
                        parameterDescriptors = method.prototype.parameters,
                        returnDescriptor = method.prototype.returnType,
                        accessFlags = accessFlags
                    )
                }
            }
        }
        readEncodedMethods(directMethodCount)
        readEncodedMethods(virtualMethodCount)
        require(offset <= bytes.size) { "class_data_item extends beyond DEX file" }
        val overloadedKeys = declaredMethodNames
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .mapTo(mutableSetOf()) { ownerDescriptor to it }
        return DexClassDataMethods(result, overloadedKeys)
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
        require(startOffset in bytes.indices) { "uleb128 offset is out of bounds" }
        var result = 0L
        var shift = 0
        var offset = startOffset
        repeat(5) { index ->
            require(offset < bytes.size) { "truncated uleb128" }
            val value = bytes[offset++].toInt() and 0xff
            if (index == 4) {
                require((value and 0xf0) == 0) { "uleb128 exceeds uint32" }
            }
            result = result or ((value and 0x7f).toLong() shl shift)
            if ((value and 0x80) == 0) {
                require(result <= 0xffff_ffffL) { "uleb128 exceeds uint32" }
                return result to offset
            }
            shift += 7
        }
        throw IllegalArgumentException("uleb128 exceeds five bytes")
    }

    private fun readU32(buffer: ByteBuffer, offset: Int): Long =
        buffer.getInt(offset).toLong() and 0xffff_ffffL

    private fun shortyTypeCode(descriptor: String): Char =
        if (descriptor.startsWith("L") || descriptor.startsWith("[")) 'L' else descriptor.single()

    private fun isClassDescriptor(value: String): Boolean {
        if (value.length < 3 || !value.startsWith("L") || !value.endsWith(";")) return false
        val body = value.substring(1, value.lastIndex)
        return body.isNotEmpty() &&
            !body.startsWith("/") &&
            !body.endsWith("/") &&
            "//" !in body &&
            body.none { it == '.' || it == ';' || it == '[' }
    }

    private fun isTypeDescriptor(value: String): Boolean {
        if (value.isEmpty()) return false
        var dimensions = 0
        while (dimensions < value.length && value[dimensions] == '[') {
            dimensions++
            if (dimensions > 255) return false
        }
        if (dimensions == value.length) return false
        val component = value.substring(dimensions)
        if (dimensions > 0 && component == "V") return false
        return isClassDescriptor(component) ||
            component in setOf("Z", "B", "S", "C", "I", "J", "F", "D", "V")
    }

    private const val GAME_ACTIVITY_DESCRIPTOR = "Lcom/google/androidgamesdk/GameActivity;"
    private const val NATIVE_ACTIVITY_DESCRIPTOR = "Landroid/app/NativeActivity;"
    private const val PLATFORM_ACTIVITY_DESCRIPTOR = "Landroid/app/Activity;"
    private const val GAME_ACTIVITY_NAME = "com.google.androidgamesdk.GameActivity"
    private const val NATIVE_ACTIVITY_NAME = "android.app.NativeActivity"
    private const val PLATFORM_ACTIVITY_NAME = "android.app.Activity"
}

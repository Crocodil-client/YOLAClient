package com.yola.client

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DexClassHierarchyReaderTest {
    @Test
    fun parsesClassAndSuperclassFromDexTables() {
        val bytes = syntheticDex(
            listOf(
                "Lcom/example/BaseActivity;" to "Lcom/google/androidgamesdk/GameActivity;",
                "Lcom/mojang/minecraftpe/MainActivity;" to "Lcom/example/BaseActivity;"
            )
        )

        val definitions = DexClassHierarchyReader.parse(bytes).classes
        assertEquals(2, definitions.size)
        assertEquals(
            "Lcom/example/BaseActivity;",
            definitions.single { it.descriptor == "Lcom/mojang/minecraftpe/MainActivity;" }
                .superclassDescriptor
        )
    }

    @Test
    fun detectsGameActivityThroughIntermediateSuperclass() {
        val definitions = DexClassHierarchyReader.parse(
            syntheticDex(
                listOf(
                    "Lcom/example/BaseActivity;" to "Lcom/google/androidgamesdk/GameActivity;",
                    "Lcom/mojang/minecraftpe/MainActivity;" to "Lcom/example/BaseActivity;"
                )
            )
        ).classes.associate { it.descriptor to it.superclassDescriptor }

        val report = DexClassHierarchySnapshot(
            superclasses = definitions,
            parsedDexFiles = 1,
            diagnostics = emptyList()
        ).inspectActivity("com.mojang.minecraftpe.MainActivity")

        assertEquals(ActivitySuperclassReport.Kind.GAME_ACTIVITY, report.kind)
        assertEquals(
            listOf(
                "com.mojang.minecraftpe.MainActivity",
                "com.example.BaseActivity",
                "com.google.androidgamesdk.GameActivity"
            ),
            report.chain
        )
    }

    @Test
    fun detectsNativeActivityAndOrdinaryActivity() {
        val definitions = mapOf(
            "Lcom/example/NativeEntry;" to "Landroid/app/NativeActivity;",
            "Lcom/example/OrdinaryEntry;" to "Landroid/app/Activity;"
        )
        val snapshot = DexClassHierarchySnapshot(definitions, 1, emptyList())

        assertEquals(
            ActivitySuperclassReport.Kind.NATIVE_ACTIVITY,
            snapshot.inspectActivity("com.example.NativeEntry").kind
        )
        assertEquals(
            ActivitySuperclassReport.Kind.PLATFORM_ACTIVITY,
            snapshot.inspectActivity("com.example.OrdinaryEntry").kind
        )
    }

    @Test
    fun reportsMissingAndUnresolvedActivityClasses() {
        val snapshot = DexClassHierarchySnapshot(
            mapOf("Lcom/example/Entry;" to "Lcom/vendor/UnknownBase;"),
            1,
            emptyList()
        )

        assertEquals(
            ActivitySuperclassReport.Kind.CLASS_NOT_FOUND_IN_DEX,
            snapshot.inspectActivity("com.example.NotPackaged").kind
        )
        assertEquals(
            ActivitySuperclassReport.Kind.UNRESOLVED_SUPERCLASS,
            snapshot.inspectActivity("com.example.Entry").kind
        )
    }

    @Test
    fun readsNativeMethodsAndBuildsJniExportNames() {
        val bytes = syntheticDexWithNativeMethod(
            owner = "Lcom/mojang/minecraftpe/MainActivity;",
            methodName = "nativeStart",
            parameterDescriptors = listOf("Ljava/lang/String;", "[I"),
            returnDescriptor = "V"
        )

        val parsed = DexClassHierarchyReader.parse(bytes)
        val method = parsed.nativeMethods.single()

        assertEquals("com.mojang.minecraftpe.MainActivity", method.ownerClassName)
        assertEquals("nativeStart", method.name)
        assertEquals(listOf("Ljava/lang/String;", "[I"), method.parameterDescriptors)
        assertEquals("V", method.returnDescriptor)
        assertEquals(0x101L, method.accessFlags)
        assertEquals(
            "Java_com_mojang_minecraftpe_MainActivity_nativeStart",
            method.jniShortSymbol
        )
        assertEquals(
            "Java_com_mojang_minecraftpe_MainActivity_nativeStart__Ljava_lang_String_2_3I",
            method.jniLongSymbol
        )
    }

    @Test
    fun rejectsUleb128ValuesLargerThanUint32InClassData() {
        val bytes = syntheticDexWithNativeMethod(
            owner = "Lcom/mojang/minecraftpe/MainActivity;",
            methodName = "nativeStart",
            parameterDescriptors = emptyList(),
            returnDescriptor = "V"
        )
        val parser = runCatching {
            val corrupted = bytes.copyOf()
            // The encoded class_data direct_methods_size follows three one-byte zero counts.
            // Replace that count with an invalid five-byte uint32 ULEB128.
            val classDefOffset = ByteBuffer.wrap(corrupted).order(ByteOrder.LITTLE_ENDIAN).getInt(100)
            val dataOffset = ByteBuffer.wrap(corrupted).order(ByteOrder.LITTLE_ENDIAN)
                .getInt(classDefOffset + 24)
            val countOffset = dataOffset + 2
            corrupted[countOffset] = 0xff.toByte()
            corrupted[countOffset + 1] = 0xff.toByte()
            corrupted[countOffset + 2] = 0xff.toByte()
            corrupted[countOffset + 3] = 0xff.toByte()
            corrupted[countOffset + 4] = 0x1f
            DexClassHierarchyReader.parse(corrupted)
        }.exceptionOrNull()

        assertTrue(parser is IllegalArgumentException)
    }

    @Test
    fun rejectsProtoShortyThatDoesNotMatchParameterAndReturnTypes() {
        val corrupted = syntheticDexWithNativeMethod(
            owner = "Lcom/mojang/minecraftpe/MainActivity;",
            methodName = "nativeStart",
            parameterDescriptors = emptyList(),
            returnDescriptor = "V"
        )
        val buffer = ByteBuffer.wrap(corrupted).order(ByteOrder.LITTLE_ENDIAN)
        val protoIdsOffset = buffer.getInt(76)
        buffer.putInt(protoIdsOffset, 0)

        val failure = runCatching { DexClassHierarchyReader.parse(corrupted) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun ignoresNonNativeMethodsInClassData() {
        val bytes = syntheticDexWithNativeMethod(
            owner = "Lcom/mojang/minecraftpe/MainActivity;",
            methodName = "ordinaryMethod",
            parameterDescriptors = emptyList(),
            returnDescriptor = "V",
            accessFlags = 0x1
        )

        assertTrue(DexClassHierarchyReader.parse(bytes).nativeMethods.isEmpty())
    }

    @Test
    fun encodesSpecialAndUnicodeCharactersInJniNames() {
        assertEquals(
            "a_1b_2_3_",
            JniSymbolNameEncoder.mangle("a_b;[/")
        )
        assertEquals(
            "caf_000e9",
            JniSymbolNameEncoder.mangle("café")
        )
        assertEquals(
            "A_0002eB_0002dC",
            JniSymbolNameEncoder.mangle("A.B-C")
        )
        assertEquals(
            "_0003cinit_0003e",
            JniSymbolNameEncoder.mangle("<init>")
        )
    }

    @Test
    fun matchesSingleNativeMethodAgainstShortJniExportName() {
        val method = DexNativeMethod(
            ownerDescriptor = "Lcom/mojang/minecraftpe/MainActivity;",
            name = "nativeStart",
            parameterDescriptors = emptyList(),
            returnDescriptor = "V",
            accessFlags = 0x101L
        )

        val matches = DexNativeMethodExportMatcher.match(
            listOf(method),
            setOf(method.jniShortSymbol)
        )

        assertEquals(1, matches.size)
        assertEquals(method.jniShortSymbol, matches.single().exportedSymbol)
    }

    @Test
    fun requiresLongJniNameWhenNativeMethodsAreOverloaded() {
        val owner = "Lcom/mojang/minecraftpe/MainActivity;"
        val first = DexNativeMethod(owner, "nativeStart", listOf("I"), "V", 0x101L)
        val second = DexNativeMethod(owner, "nativeStart", listOf("Ljava/lang/String;"), "V", 0x101L)

        val overloadedKey = setOf(owner to "nativeStart")
        val shortOnly = DexNativeMethodExportMatcher.match(
            listOf(first, second),
            setOf(first.jniShortSymbol),
            overloadedKey
        )
        assertTrue(shortOnly.isEmpty())

        val exactOverload = DexNativeMethodExportMatcher.match(
            listOf(first, second),
            setOf(first.jniLongSymbol),
            overloadedKey
        )
        assertEquals(1, exactOverload.size)
        assertEquals(first.jniLongSymbol, exactOverload.single().exportedSymbol)
    }

    @Test
    fun requiresLongJniNameWhenNativeMethodIsOverloadedByNonNativeDeclaration() {
        val owner = "Lcom/mojang/minecraftpe/MainActivity;"
        val nativeMethod = DexNativeMethod(owner, "nativeStart", listOf("I"), "V", 0x101L)

        val matches = DexNativeMethodExportMatcher.match(
            listOf(nativeMethod),
            setOf(nativeMethod.jniShortSymbol),
            setOf(owner to "nativeStart")
        )

        assertTrue(matches.isEmpty())
    }

    @Test
    fun rejectsInvalidDexHeaderAndUnsupportedContainerVersion() {
        val valid = syntheticDex(
            listOf("Lcom/example/Entry;" to "Landroid/app/Activity;")
        )

        val badHeader = valid.copyOf().also { it[40] = 0 }
        try {
            DexClassHierarchyReader.parse(badHeader)
            fail("Expected invalid DEX endianness to be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val dex041 = valid.copyOf().also {
            it[5] = '4'.code.toByte()
            it[6] = '1'.code.toByte()
        }
        try {
            DexClassHierarchyReader.parse(dex041)
            fail("Expected DEX 041 container to be reported unsupported")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    private fun syntheticDexWithNativeMethod(
        owner: String,
        methodName: String,
        parameterDescriptors: List<String>,
        returnDescriptor: String,
        accessFlags: Long = 0x101L
    ): ByteArray {
        val parent = "Landroid/app/Activity;"
        val typeDescriptors = (listOf(owner, parent, returnDescriptor) + parameterDescriptors)
            .distinct()
            .sorted()
        val shorty = buildString {
            append(if (returnDescriptor.startsWith("L") || returnDescriptor.startsWith("[")) "L" else returnDescriptor.take(1))
            parameterDescriptors.forEach { descriptor ->
                append(if (descriptor.startsWith("L") || descriptor.startsWith("[")) "L" else descriptor.take(1))
            }
        }
        val strings = (typeDescriptors + shorty + methodName).distinct().sorted()
        val stringIndices = strings.withIndex().associate { it.value to it.index }
        val typeIndices = typeDescriptors.withIndex().associate { it.value to it.index }

        val stringIdsOffset = 0x70
        val typeIdsOffset = stringIdsOffset + strings.size * 4
        val protoIdsOffset = typeIdsOffset + typeDescriptors.size * 4
        val fieldIdsOffset = protoIdsOffset + 12
        val methodIdsOffset = fieldIdsOffset
        val classDefsOffset = methodIdsOffset + 8
        val dataOffset = classDefsOffset + 32

        val stringData = strings.map { value ->
            val encoded = value.toByteArray(Charsets.UTF_8)
            encodeUleb128(value.length) + encoded + byteArrayOf(0)
        }
        val stringDataOffsets = mutableListOf<Int>()
        var cursor = dataOffset
        stringData.forEach { encoded ->
            stringDataOffsets += cursor
            cursor += encoded.size
        }

        cursor = (cursor + 3) and -4
        val parametersOffset = if (parameterDescriptors.isEmpty()) {
            0
        } else {
            val at = cursor
            cursor += 4 + parameterDescriptors.size * 2
            at
        }
        val classDataOffset = cursor
        val classData = encodeUleb128(0) +
            encodeUleb128(0) +
            encodeUleb128(1) +
            encodeUleb128(0) +
            encodeUleb128(0) +
            encodeUleb128(accessFlags.toInt()) +
            encodeUleb128(0)
        cursor += classData.size

        val bytes = ByteArray(cursor)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = "dex\n039\u0000".toByteArray(Charsets.ISO_8859_1)
        System.arraycopy(magic, 0, bytes, 0, magic.size)

        buffer.putInt(32, bytes.size)
        buffer.putInt(36, 0x70)
        buffer.putInt(40, 0x12345678)
        buffer.putInt(56, strings.size)
        buffer.putInt(60, stringIdsOffset)
        buffer.putInt(64, typeDescriptors.size)
        buffer.putInt(68, typeIdsOffset)
        buffer.putInt(72, 1)
        buffer.putInt(76, protoIdsOffset)
        buffer.putInt(80, 0)
        buffer.putInt(84, 0)
        buffer.putInt(88, 1)
        buffer.putInt(92, methodIdsOffset)
        buffer.putInt(96, 1)
        buffer.putInt(100, classDefsOffset)

        strings.forEachIndexed { index, value ->
            buffer.putInt(stringIdsOffset + index * 4, stringDataOffsets[index])
        }
        typeDescriptors.forEachIndexed { index, descriptor ->
            buffer.putInt(typeIdsOffset + index * 4, stringIndices.getValue(descriptor))
        }

        buffer.putInt(protoIdsOffset, stringIndices.getValue(shorty))
        buffer.putInt(protoIdsOffset + 4, typeIndices.getValue(returnDescriptor))
        buffer.putInt(protoIdsOffset + 8, parametersOffset)
        if (parametersOffset != 0) {
            buffer.putInt(parametersOffset, parameterDescriptors.size)
            parameterDescriptors.forEachIndexed { index, descriptor ->
                buffer.putShort(
                    parametersOffset + 4 + index * 2,
                    typeIndices.getValue(descriptor).toShort()
                )
            }
        }

        buffer.putShort(methodIdsOffset, typeIndices.getValue(owner).toShort())
        buffer.putShort(methodIdsOffset + 2, 0)
        buffer.putInt(methodIdsOffset + 4, stringIndices.getValue(methodName))

        buffer.putInt(classDefsOffset, typeIndices.getValue(owner))
        buffer.putInt(classDefsOffset + 4, 0x1)
        buffer.putInt(classDefsOffset + 8, typeIndices.getValue(parent))
        buffer.putInt(classDefsOffset + 12, 0)
        buffer.putInt(classDefsOffset + 16, -1)
        buffer.putInt(classDefsOffset + 20, 0)
        buffer.putInt(classDefsOffset + 24, classDataOffset)
        buffer.putInt(classDefsOffset + 28, 0)

        stringData.forEachIndexed { index, encoded ->
            System.arraycopy(encoded, 0, bytes, stringDataOffsets[index], encoded.size)
        }
        System.arraycopy(classData, 0, bytes, classDataOffset, classData.size)
        return bytes
    }

    private fun encodeUleb128(value: Int): ByteArray {
        require(value >= 0)
        var remaining = value
        val output = mutableListOf<Byte>()
        do {
            var next = remaining and 0x7f
            remaining = remaining ushr 7
            if (remaining != 0) next = next or 0x80
            output += next.toByte()
        } while (remaining != 0)
        return output.toByteArray()
    }

    private fun syntheticDex(definitions: List<Pair<String, String?>>): ByteArray {
        val descriptors = definitions
            .flatMap { listOfNotNull(it.first, it.second) }
            .distinct()
            .sorted()
        val stringIndices = descriptors.withIndex().associate { it.value to it.index }
        val stringIdsOffset = 0x70
        val typeIdsOffset = stringIdsOffset + descriptors.size * 4
        val classDefsOffset = typeIdsOffset + descriptors.size * 4
        val dataOffset = classDefsOffset + definitions.size * 32

        val encodedStrings = descriptors.map { descriptor ->
            val value = descriptor.toByteArray(Charsets.UTF_8)
            byteArrayOf(value.size.toByte()) + value + byteArrayOf(0)
        }
        val stringDataOffsets = mutableListOf<Int>()
        var nextStringOffset = dataOffset
        encodedStrings.forEach { encoded ->
            stringDataOffsets += nextStringOffset
            nextStringOffset += encoded.size
        }

        val bytes = ByteArray(nextStringOffset)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = "dex\n039\u0000".toByteArray(Charsets.ISO_8859_1)
        System.arraycopy(magic, 0, bytes, 0, magic.size)

        buffer.putInt(32, bytes.size)
        buffer.putInt(36, 0x70)
        buffer.putInt(40, 0x12345678)
        buffer.putInt(56, descriptors.size)
        buffer.putInt(60, stringIdsOffset)
        buffer.putInt(64, descriptors.size)
        buffer.putInt(68, typeIdsOffset)
        buffer.putInt(96, definitions.size)
        buffer.putInt(100, classDefsOffset)

        descriptors.forEachIndexed { index, descriptor ->
            buffer.putInt(stringIdsOffset + index * 4, stringDataOffsets[index])
            buffer.putInt(typeIdsOffset + index * 4, index)
        }

        definitions.forEachIndexed { index, (descriptor, superclass) ->
            val offset = classDefsOffset + index * 32
            buffer.putInt(offset, stringIndices.getValue(descriptor))
            buffer.putInt(offset + 4, 0x1)
            buffer.putInt(offset + 8, superclass?.let(stringIndices::getValue) ?: -1)
            buffer.putInt(offset + 12, 0)
            buffer.putInt(offset + 16, -1)
            buffer.putInt(offset + 20, 0)
            buffer.putInt(offset + 24, 0)
            buffer.putInt(offset + 28, 0)
        }

        encodedStrings.forEachIndexed { index, encoded ->
            System.arraycopy(encoded, 0, bytes, stringDataOffsets[index], encoded.size)
        }
        return bytes
    }
}

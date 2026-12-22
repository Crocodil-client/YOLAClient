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

        val definitions = DexClassHierarchyReader.parse(bytes)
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
        ).associate { it.descriptor to it.superclassDescriptor }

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

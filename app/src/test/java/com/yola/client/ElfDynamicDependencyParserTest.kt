package com.yola.client

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElfDynamicDependencyParserTest {
    @Test
    fun malformedOptionalSymbolHashDoesNotBreakDependencyInventory() {
        withTempDirectory { root ->
            val elf = File(root, "malformed-symbol-hash.so")
            elf.writeBytes(
                createElf(
                    needed = listOf("libc.so"),
                    exportedSymbols = listOf(TestSymbol("JNI_OnLoad")),
                    invalidSymbolHash = true
                )
            )

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals(listOf("libc.so"), result.neededLibraries)
            assertEquals(null, result.dynamicSymbolCount)
            assertTrue(result.exportedFunctionSymbols.isEmpty())
            assertTrue(result.dynamicSymbolParseDiagnostic.orEmpty().contains("DT_HASH"))
        }
    }


    @Test
    fun malformedOptionalGnuHashDoesNotBreakDependencyInventory() {
        withTempDirectory { root ->
            val elf = File(root, "malformed-gnu-symbol-hash.so")
            elf.writeBytes(
                createElf(
                    needed = listOf("libc.so"),
                    exportedSymbols = listOf(TestSymbol("JNI_OnLoad")),
                    hashStyle = HashStyle.GNU,
                    invalidGnuHashBucket = true
                )
            )

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals(listOf("libc.so"), result.neededLibraries)
            assertEquals(null, result.dynamicSymbolCount)
            assertTrue(result.exportedFunctionSymbols.isEmpty())
            assertTrue(result.dynamicSymbolParseDiagnostic.orEmpty().contains("индекс символа вне лимита"))
        }
    }

    @Test
    fun readsOnlyDefinedVisibleGlobalFunctionSymbolsFromSysvHash() {
        withTempDirectory { root ->
            val elf = File(root, "symbols-sysv.so")
            elf.writeBytes(
                createElf(
                    needed = emptyList(),
                    exportedSymbols = listOf(
                        TestSymbol("JNI_OnLoad"),
                        TestSymbol("ANativeActivity_onCreate"),
                        TestSymbol("local_function", info = 0x02),
                        TestSymbol("undefined_function", sectionIndex = 0),
                        TestSymbol("hidden_function", visibility = 2)
                    )
                )
            )

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals(6, result.dynamicSymbolCount)
            assertEquals(
                listOf("JNI_OnLoad", "ANativeActivity_onCreate"),
                result.exportedFunctionSymbols
            )
            assertEquals(
                listOf("undefined_function"),
                result.importedFunctionSymbols
            )
        }
    }

    @Test
    fun readsExportedFunctionsFromGnuHashTable() {
        withTempDirectory { root ->
            val elf = File(root, "symbols-gnu.so")
            elf.writeBytes(
                createElf(
                    needed = emptyList(),
                    exportedSymbols = listOf(
                        TestSymbol("JNI_OnLoad"),
                        TestSymbol("Java_com_mojang_minecraftpe_MainActivity_nativeStart")
                    ),
                    hashStyle = HashStyle.GNU
                )
            )

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals(3, result.dynamicSymbolCount)
            assertEquals(
                listOf(
                    "JNI_OnLoad",
                    "Java_com_mojang_minecraftpe_MainActivity_nativeStart"
                ),
                result.exportedFunctionSymbols
            )
        }
    }


    @Test
    fun readsImportedAndExportedFunctionsFromGnuHashTable() {
        withTempDirectory { root ->
            val elf = File(root, "gnu-imported-and-exported.so")
            elf.writeBytes(
                createElf(
                    needed = listOf("libandroid.so"),
                    exportedSymbols = listOf(
                        TestSymbol("visible_export"),
                        TestSymbol("undefined_import", sectionIndex = 0),
                        TestSymbol("hidden_import", sectionIndex = 0, visibility = 2),
                        TestSymbol("local_import", sectionIndex = 0, info = 0x02)
                    ),
                    hashStyle = HashStyle.GNU
                )
            )

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals(5, result.dynamicSymbolCount)
            assertEquals(listOf("visible_export"), result.exportedFunctionSymbols)
            assertEquals(listOf("undefined_import"), result.importedFunctionSymbols)
        }
    }

    @Test
    fun separatesImportedAndExportedFunctionsFromDynamicSymbols() {
        withTempDirectory { root ->
            val elf = File(root, "imported-and-exported.so")
            elf.writeBytes(
                createElf(
                    needed = listOf("libandroid.so"),
                    exportedSymbols = listOf(
                        TestSymbol("exported_entry"),
                        TestSymbol("imported_android_api", sectionIndex = 0),
                        TestSymbol("hidden_import", sectionIndex = 0, visibility = 2),
                        TestSymbol("local_import", sectionIndex = 0, info = 0x02)
                    )
                )
            )

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals(listOf("exported_entry"), result.exportedFunctionSymbols)
            assertEquals(listOf("imported_android_api"), result.importedFunctionSymbols)
        }
    }

    @Test
    fun readsNeededLibrariesAndSonameFromElfDynamicTable() {
        withTempDirectory { root ->
            val elf = File(root, "libminecraftpe.so")
            elf.writeBytes(createElf(listOf("libfmod.so", "libc++_shared.so")))

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals("libminecraftpe.so", result.soname)
            assertEquals(
                listOf("libfmod.so", "libc++_shared.so"),
                result.neededLibraries
            )
        }
    }

    @Test
    fun deduplicatesNeededEntriesWithoutChangingTheirOrder() {
        withTempDirectory { root ->
            val elf = File(root, "libminecraftpe.so")
            elf.writeBytes(createElf(listOf("libfmod.so", "libfmod.so", "libc.so")))

            val result = ElfDynamicDependencyParser.parse(elf)

            assertEquals(listOf("libfmod.so", "libc.so"), result.neededLibraries)
        }
    }

    @Test
    fun rejectsMissingDynamicTerminator() {
        withTempDirectory { root ->
            val elf = File(root, "unterminated.so")
            elf.writeBytes(createElf(listOf("libfmod.so"), includeNull = false))

            val failure = runCatching { ElfDynamicDependencyParser.parse(elf) }.exceptionOrNull()

            assertNotNull(failure)
            assertTrue(failure!!.message.orEmpty().contains("DT_NULL"))
        }
    }

    @Test
    fun rejectsStringOffsetOutsideStringTable() {
        withTempDirectory { root ->
            val elf = File(root, "bad-string-offset.so")
            elf.writeBytes(createElf(listOf("libfmod.so"), invalidNeededOffset = true))

            val failure = runCatching { ElfDynamicDependencyParser.parse(elf) }.exceptionOrNull()

            assertNotNull(failure)
            assertTrue(failure!!.message.orEmpty().contains("string offset"))
        }
    }

    @Test
    fun rejectsNonElfInput() {
        withTempDirectory { root ->
            val elf = File(root, "not-elf.so")
            elf.writeBytes(ByteArray(128))

            assertNotNull(runCatching { ElfDynamicDependencyParser.parse(elf) }.exceptionOrNull())
        }
    }

    private data class TestSymbol(
        val name: String,
        val info: Int = 0x12, // STB_GLOBAL | STT_FUNC
        val visibility: Int = 0, // STV_DEFAULT
        val sectionIndex: Int = 1
    )

    private enum class HashStyle {
        SYSV,
        GNU
    }

    private fun createElf(
        needed: List<String>,
        includeNull: Boolean = true,
        invalidNeededOffset: Boolean = false,
        exportedSymbols: List<TestSymbol> = emptyList(),
        hashStyle: HashStyle = HashStyle.SYSV,
        invalidSymbolHash: Boolean = false,
        invalidGnuHashBucket: Boolean = false
    ): ByteArray {
        val stringTable = ArrayList<Byte>()
        stringTable.add(0.toByte())
        val offsets = linkedMapOf<String, Int>()
        fun addString(value: String): Int {
            offsets[value]?.let { return it }
            val offset = stringTable.size
            value.toByteArray(Charsets.US_ASCII).forEach { stringTable.add(it) }
            stringTable.add(0.toByte())
            offsets[value] = offset
            return offset
        }

        val sonameOffset = addString("libminecraftpe.so")
        val neededOffsets = needed.map(::addString)
        val symbolNameOffsets = exportedSymbols.map { addString(it.name) }
        val strBytes = ByteArray(stringTable.size) { stringTable[it] }

        val hasSymbols = exportedSymbols.isNotEmpty()
        val symbolCount = exportedSymbols.size + 1 // include the mandatory null symbol
        val entryCount = 3 + needed.size + (if (hasSymbols) 3 else 0) + (if (includeNull) 1 else 0)
        val programHeaderOffset = 64
        val programHeaderSize = 56
        val dynamicOffset = programHeaderOffset + programHeaderSize * 2
        val dynamicSize = entryCount * 16
        val stringOffset = dynamicOffset + dynamicSize
        val symbolTableOffset = stringOffset + strBytes.size
        val symbolTableSize = if (hasSymbols) symbolCount * 24 else 0
        val hashOffset = symbolTableOffset + symbolTableSize
        val hashSize = if (!hasSymbols) {
            0
        } else when (hashStyle) {
            HashStyle.SYSV -> 8 + 4 + symbolCount * 4
            HashStyle.GNU -> 16 + 8 + 4 + exportedSymbols.size * 4
        }
        val totalSize = hashOffset + hashSize

        val data = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        data.put(0, 0x7f)
        data.put(1, 'E'.code.toByte())
        data.put(2, 'L'.code.toByte())
        data.put(3, 'F'.code.toByte())
        data.put(4, 2)
        data.put(5, 1)
        data.put(6, 1)
        data.putShort(16, 3.toShort()) // ET_DYN
        data.putShort(18, 183.toShort())
        data.putInt(20, 1)
        data.putShort(52, 64.toShort())
        data.putShort(54, programHeaderSize.toShort())
        data.putShort(56, 2.toShort())
        data.putLong(32, programHeaderOffset.toLong())

        // PT_LOAD maps the complete fixture at virtual address 0x400000.
        data.putInt(programHeaderOffset, 1)
        data.putLong(programHeaderOffset + 8, 0L)
        data.putLong(programHeaderOffset + 16, 0x400000L)
        data.putLong(programHeaderOffset + 32, totalSize.toLong())
        data.putLong(programHeaderOffset + 40, totalSize.toLong())

        // PT_DYNAMIC contains string tags, NEEDED/SONAME, optional symbol tags and NULL.
        val dynamicHeader = programHeaderOffset + programHeaderSize
        data.putInt(dynamicHeader, 2)
        data.putLong(dynamicHeader + 8, dynamicOffset.toLong())
        data.putLong(dynamicHeader + 16, 0x400000L + dynamicOffset)
        data.putLong(dynamicHeader + 32, dynamicSize.toLong())
        data.putLong(dynamicHeader + 40, dynamicSize.toLong())

        var cursor = dynamicOffset
        fun dynamic(tag: Long, value: Long) {
            data.putLong(cursor, tag)
            data.putLong(cursor + 8, value)
            cursor += 16
        }
        dynamic(5L, 0x400000L + stringOffset)
        dynamic(10L, strBytes.size.toLong())
        neededOffsets.forEachIndexed { index, offset ->
            dynamic(1L, if (invalidNeededOffset && index == 0) strBytes.size.toLong() + 8L else offset.toLong())
        }
        dynamic(14L, sonameOffset.toLong())

        if (hasSymbols) {
            dynamic(6L, 0x400000L + symbolTableOffset) // DT_SYMTAB
            dynamic(11L, 24L) // DT_SYMENT
            val hashTag = when (hashStyle) {
                HashStyle.SYSV -> 4L
                HashStyle.GNU -> 0x6ffffef5L
            }
            dynamic(hashTag, 0x400000L + hashOffset)

            exportedSymbols.forEachIndexed { index, symbol ->
                val symbolOffset = symbolTableOffset + (index + 1) * 24
                data.putInt(symbolOffset, symbolNameOffsets[index])
                data.put(symbolOffset + 4, symbol.info.toByte())
                data.put(symbolOffset + 5, symbol.visibility.toByte())
                data.putShort(symbolOffset + 6, symbol.sectionIndex.toShort())
            }

            when (hashStyle) {
                HashStyle.SYSV -> {
                    data.putInt(hashOffset, 1) // nbucket
                    data.putInt(hashOffset + 4, if (invalidSymbolHash) 0 else symbolCount) // nchain == .dynsym count
                    data.putInt(hashOffset + 8, if (exportedSymbols.isEmpty()) 0 else 1)
                }
                HashStyle.GNU -> {
                    data.putInt(hashOffset, 1) // nbuckets
                    data.putInt(hashOffset + 4, 1) // symoffset: first non-null symbol
                    data.putInt(hashOffset + 8, 1) // bloom_size
                    data.putInt(hashOffset + 12, 5) // bloom_shift
                    data.putLong(hashOffset + 16, 0L) // bloom filter, unused by the reader
                    data.putInt(hashOffset + 24, when {
                        invalidGnuHashBucket -> 2_000_000
                        exportedSymbols.isEmpty() -> 0
                        else -> 1
                    })
                    exportedSymbols.indices.forEach { index ->
                        val hashValue = (index + 2) * 2
                        val terminated = if (index == exportedSymbols.lastIndex) hashValue or 1 else hashValue
                        data.putInt(hashOffset + 28 + index * 4, terminated)
                    }
                }
            }
        }

        if (includeNull) dynamic(0L, 0L)
        strBytes.copyInto(data.array(), stringOffset)
        return data.array()
    }

    private fun withTempDirectory(block: (File) -> Unit) {
        val directory = Files.createTempDirectory("yola-elf-deps-test").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }
}

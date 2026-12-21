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

    private fun createElf(
        needed: List<String>,
        includeNull: Boolean = true,
        invalidNeededOffset: Boolean = false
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
        val strBytes = ByteArray(stringTable.size) { stringTable[it] }

        val entryCount = 3 + needed.size + (if (includeNull) 1 else 0)
        val programHeaderOffset = 64
        val programHeaderSize = 56
        val dynamicOffset = programHeaderOffset + programHeaderSize * 2
        val dynamicSize = entryCount * 16
        val stringOffset = dynamicOffset + dynamicSize
        val totalSize = stringOffset + strBytes.size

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

        // PT_LOAD maps the entire file at virtual address 0x400000.
        data.putInt(programHeaderOffset, 1)
        data.putLong(programHeaderOffset + 8, 0L)
        data.putLong(programHeaderOffset + 16, 0x400000L)
        data.putLong(programHeaderOffset + 32, totalSize.toLong())
        data.putLong(programHeaderOffset + 40, totalSize.toLong())

        // PT_DYNAMIC contains STRTAB, STRSZ, NEEDED, SONAME, and optionally NULL.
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

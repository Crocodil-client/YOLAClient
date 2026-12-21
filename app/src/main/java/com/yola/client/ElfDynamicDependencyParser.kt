package com.yola.client

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class ElfDynamicDependencies(
    val soname: String?,
    val neededLibraries: List<String>
)

/**
 * Reads DT_NEEDED/DT_SONAME from an ELF64 little-endian AArch64 shared object.
 *
 * It only inspects metadata. It does not resolve symbols, load code, bypass linker checks,
 * or establish that a library is compatible with the Minecraft build.
 */
internal object ElfDynamicDependencyParser {
    private const val ELF_HEADER_SIZE = 64L
    private const val PROGRAM_HEADER_MIN_SIZE = 56
    private const val PROGRAM_HEADER_MAX_COUNT = 128
    private const val MAX_DYNAMIC_ENTRIES = 4096
    private const val MAX_DYNAMIC_SEGMENT_BYTES = 1024L * 1024L
    private const val MAX_STRING_TABLE_BYTES = 16L * 1024L * 1024L
    private const val MAX_DEPENDENCY_NAME_BYTES = 256
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val EM_AARCH64 = 183

    private const val PT_LOAD = 1L
    private const val PT_DYNAMIC = 2L
    private const val DT_NULL = 0L
    private const val DT_NEEDED = 1L
    private const val DT_STRTAB = 5L
    private const val DT_STRSZ = 10L
    private const val DT_SONAME = 14L

    private data class LoadSegment(
        val fileOffset: Long,
        val virtualAddress: Long,
        val fileSize: Long
    )

    private data class DynamicSegment(
        val fileOffset: Long,
        val fileSize: Long
    )

    @Throws(IOException::class, IllegalArgumentException::class)
    fun parse(file: File): ElfDynamicDependencies {
        if (!file.isFile) throw IOException("ELF-файл не найден.")
        RandomAccessFile(file, "r").use { input ->
            val fileLength = input.length()
            if (fileLength < ELF_HEADER_SIZE) {
                throw IllegalArgumentException("ELF-файл короче заголовка ELF64.")
            }

            val header = readBytes(input, 0L, ELF_HEADER_SIZE.toInt(), fileLength)
            if (!Arm64ElfHeaderValidator.isElf64Aarch64(header.copyOfRange(0, 20))) {
                throw IllegalArgumentException("Игровая библиотека не является ELF64 AArch64.")
            }
            if (u32(header, 20) != 1L) {
                throw IllegalArgumentException("Неподдерживаемая версия ELF header.")
            }

            val programOffset = positiveLong(header, 32, "e_phoff")
            val programEntrySize = u16(header, 54)
            val programCount = u16(header, 56)
            if (programEntrySize < PROGRAM_HEADER_MIN_SIZE ||
                programCount !in 1..PROGRAM_HEADER_MAX_COUNT
            ) {
                throw IllegalArgumentException("Некорректная таблица ELF program headers.")
            }
            ensureRange(programOffset, programEntrySize.toLong() * programCount, fileLength)

            val loads = mutableListOf<LoadSegment>()
            var dynamic: DynamicSegment? = null
            repeat(programCount) { index ->
                val at = programOffset + index.toLong() * programEntrySize
                val ph = readBytes(input, at, PROGRAM_HEADER_MIN_SIZE, fileLength)
                val type = u32(ph, 0)
                val offset = positiveLong(ph, 8, "p_offset")
                val virtualAddress = positiveLong(ph, 16, "p_vaddr")
                val fileSize = positiveLong(ph, 32, "p_filesz")
                ensureRange(offset, fileSize, fileLength)

                when (type) {
                    PT_LOAD -> loads += LoadSegment(offset, virtualAddress, fileSize)
                    PT_DYNAMIC -> {
                        if (dynamic != null) {
                            throw IllegalArgumentException("В ELF найдено несколько PT_DYNAMIC сегментов.")
                        }
                        if (fileSize > MAX_DYNAMIC_SEGMENT_BYTES || fileSize % 16L != 0L) {
                            throw IllegalArgumentException("Некорректный размер ELF PT_DYNAMIC.")
                        }
                        dynamic = DynamicSegment(offset, fileSize)
                    }
                }
            }

            val dyn = dynamic ?: throw IllegalArgumentException("В ELF отсутствует PT_DYNAMIC.")
            if (loads.isEmpty()) throw IllegalArgumentException("В ELF отсутствует PT_LOAD.")

            var stringTableAddress: Long? = null
            var stringTableSize: Long? = null
            val neededOffsets = mutableListOf<Long>()
            var sonameOffset: Long? = null
            var sawNull = false
            val entryCount = (dyn.fileSize / 16L).toInt()
            if (entryCount !in 1..MAX_DYNAMIC_ENTRIES) {
                throw IllegalArgumentException("В ELF PT_DYNAMIC слишком много записей.")
            }

            var index = 0
            while (index < entryCount) {
                val at = dyn.fileOffset + index.toLong() * 16L
                val entry = readBytes(input, at, 16, fileLength)
                val tag = signedLong(entry, 0)
                val rawValue = signedLong(entry, 8)
                when (tag) {
                    DT_NULL -> {
                        sawNull = true
                        break
                    }
                    DT_NEEDED -> neededOffsets += requireNonNegative(rawValue, "DT_NEEDED")
                    DT_STRTAB -> stringTableAddress = requireNonNegative(rawValue, "DT_STRTAB")
                    DT_STRSZ -> stringTableSize = requireNonNegative(rawValue, "DT_STRSZ")
                    DT_SONAME -> sonameOffset = requireNonNegative(rawValue, "DT_SONAME")
                }
                index++
            }

            if (!sawNull) throw IllegalArgumentException("ELF PT_DYNAMIC не завершён DT_NULL.")
            val strAddress = stringTableAddress
                ?: throw IllegalArgumentException("В ELF отсутствует DT_STRTAB.")
            val strSize = stringTableSize
                ?: throw IllegalArgumentException("В ELF отсутствует DT_STRSZ.")
            if (strSize <= 0L || strSize > MAX_STRING_TABLE_BYTES) {
                throw IllegalArgumentException("Некорректный размер ELF string table.")
            }

            val stringFileOffset = mapVirtualAddressToFile(
                strAddress,
                strSize,
                loads,
                fileLength
            )
            val needed = neededOffsets.map { offset ->
                readDynamicString(input, stringFileOffset, strSize, offset, fileLength)
            }.distinct()
            val soname = sonameOffset?.let {
                readDynamicString(input, stringFileOffset, strSize, it, fileLength)
            }

            return ElfDynamicDependencies(
                soname = soname,
                neededLibraries = needed
            )
        }
    }

    private fun mapVirtualAddressToFile(
        address: Long,
        requestedSize: Long,
        segments: List<LoadSegment>,
        fileLength: Long
    ): Long {
        for (segment in segments) {
            val segmentEnd = safeAdd(segment.virtualAddress, segment.fileSize)
            val requestedEnd = safeAdd(address, requestedSize)
            if (address >= segment.virtualAddress && requestedEnd <= segmentEnd) {
                val offset = safeAdd(segment.fileOffset, address - segment.virtualAddress)
                ensureRange(offset, requestedSize, fileLength)
                return offset
            }
        }
        throw IllegalArgumentException("DT_STRTAB не отображается в файл через PT_LOAD.")
    }

    private fun readDynamicString(
        input: RandomAccessFile,
        stringFileOffset: Long,
        stringTableSize: Long,
        stringOffset: Long,
        fileLength: Long
    ): String {
        if (stringOffset < 0L || stringOffset >= stringTableSize) {
            throw IllegalArgumentException("ELF dynamic string offset находится вне DT_STRSZ.")
        }
        val remaining = stringTableSize - stringOffset
        val maxBytes = minOf(remaining, MAX_DEPENDENCY_NAME_BYTES.toLong()).toInt()
        val bytes = readBytes(
            input,
            safeAdd(stringFileOffset, stringOffset),
            maxBytes,
            fileLength
        )
        val terminator = bytes.indexOf(0)
        if (terminator <= 0) {
            throw IllegalArgumentException("Некорректная или слишком длинная ELF dynamic string.")
        }
        val encodedName = bytes.copyOfRange(0, terminator)
        if (encodedName.any { (it.toInt() and 0xff) !in 0x21..0x7e }) {
            throw IllegalArgumentException("ELF dynamic string содержит не-ASCII байты.")
        }
        val name = encodedName.toString(Charsets.US_ASCII)
        if ('/' in name || '\\' in name) {
            throw IllegalArgumentException("Недопустимое имя ELF shared library: $name")
        }
        return name
    }

    private fun readBytes(
        input: RandomAccessFile,
        offset: Long,
        count: Int,
        fileLength: Long
    ): ByteArray {
        if (count < 0) throw IllegalArgumentException("Отрицательный размер ELF read.")
        ensureRange(offset, count.toLong(), fileLength)
        val result = ByteArray(count)
        input.seek(offset)
        input.readFully(result)
        return result
    }

    private fun ensureRange(offset: Long, size: Long, fileLength: Long) {
        if (offset < 0L || size < 0L || offset > fileLength || size > fileLength - offset) {
            throw IllegalArgumentException("ELF offset/size выходит за границы файла.")
        }
    }

    private fun safeAdd(left: Long, right: Long): Long {
        if (right > Long.MAX_VALUE - left) {
            throw IllegalArgumentException("Переполнение ELF offset.")
        }
        return left + right
    }

    private fun positiveLong(bytes: ByteArray, offset: Int, field: String): Long {
        val value = signedLong(bytes, offset)
        if (value < 0L) throw IllegalArgumentException("Отрицательное значение ELF $field.")
        return value
    }

    private fun requireNonNegative(value: Long, field: String): Long {
        if (value < 0L) throw IllegalArgumentException("Отрицательное значение ELF $field.")
        return value
    }

    private fun signedLong(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 8).order(ByteOrder.LITTLE_ENDIAN).long

    private fun u16(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff

    private fun u32(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
}

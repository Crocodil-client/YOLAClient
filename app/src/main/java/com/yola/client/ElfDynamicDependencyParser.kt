package com.yola.client

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class ElfDynamicDependencies(
    val soname: String?,
    val neededLibraries: List<String>,
    val dynamicSymbolCount: Int?,
    val exportedFunctionSymbols: List<String>,
    val importedFunctionSymbols: List<String>,
    val dynamicSymbolParseDiagnostic: String?
)

/**
 * Reads DT_NEEDED/DT_SONAME and selected defined/undefined dynamic function symbols from an ELF64 little-endian AArch64 shared object.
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
    private const val MAX_SYMBOL_NAME_BYTES = 1024
    private const val MAX_DYNAMIC_SYMBOLS = 2_000_000
    private const val ELF64_SYMBOL_SIZE = 24


    private const val PT_LOAD = 1L
    private const val PT_DYNAMIC = 2L
    private const val DT_NULL = 0L
    private const val DT_NEEDED = 1L
    private const val DT_HASH = 4L
    private const val DT_STRTAB = 5L
    private const val DT_SYMTAB = 6L
    private const val DT_SYMENT = 11L
    private const val DT_STRSZ = 10L
    private const val DT_SONAME = 14L
    private const val DT_GNU_HASH = 0x6ffffef5L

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
            if (!Arm64ElfHeaderValidator.isElf64Aarch64(header)) {
                throw IllegalArgumentException("Игровая библиотека не является корректной ELF64 AArch64 shared library.")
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
            var symbolTableAddress: Long? = null
            var symbolEntrySize: Long? = null
            var sysvHashAddress: Long? = null
            var gnuHashAddress: Long? = null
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
                    DT_HASH -> sysvHashAddress = requireNonNegative(rawValue, "DT_HASH")
                    DT_STRTAB -> stringTableAddress = requireNonNegative(rawValue, "DT_STRTAB")
                    DT_SYMTAB -> symbolTableAddress = requireNonNegative(rawValue, "DT_SYMTAB")
                    DT_SYMENT -> symbolEntrySize = requireNonNegative(rawValue, "DT_SYMENT")
                    DT_STRSZ -> stringTableSize = requireNonNegative(rawValue, "DT_STRSZ")
                    DT_SONAME -> sonameOffset = requireNonNegative(rawValue, "DT_SONAME")
                    DT_GNU_HASH -> gnuHashAddress = requireNonNegative(rawValue, "DT_GNU_HASH")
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
            var symbolParseDiagnostic: String? = null
            val symbols = try {
                readExportedFunctionSymbols(
                    input = input,
                    symbolTableAddress = symbolTableAddress,
                    symbolEntrySize = symbolEntrySize,
                    sysvHashAddress = sysvHashAddress,
                    gnuHashAddress = gnuHashAddress,
                    stringFileOffset = stringFileOffset,
                    stringTableSize = strSize,
                    loadSegments = loads,
                    fileLength = fileLength
                )
            } catch (failure: Exception) {
                // Symbol-table metadata is supplemental. A malformed/unknown hash table must
                // not block an otherwise valid APK import based on DT_NEEDED/DT_SONAME.
                symbolParseDiagnostic = failure.message ?: "Не удалось прочитать ELF .dynsym."
                Triple(null, emptyList(), emptyList())
            }

            return ElfDynamicDependencies(
                soname = soname,
                neededLibraries = needed,
                dynamicSymbolCount = symbols.first,
                exportedFunctionSymbols = symbols.second,
                importedFunctionSymbols = symbols.third,
                dynamicSymbolParseDiagnostic = symbolParseDiagnostic
            )
        }
    }

    /**
     * Counts .dynsym entries through the ELF hash table and separates defined exports from
     * undefined function/IFUNC imports. Symbol names are evidence for static inspection only;
     * they are not called and do not prove a compatible game startup contract.
     */
    private fun readExportedFunctionSymbols(
        input: RandomAccessFile,
        symbolTableAddress: Long?,
        symbolEntrySize: Long?,
        sysvHashAddress: Long?,
        gnuHashAddress: Long?,
        stringFileOffset: Long,
        stringTableSize: Long,
        loadSegments: List<LoadSegment>,
        fileLength: Long
    ): Triple<Int?, List<String>, List<String>> {
        if (symbolTableAddress == null) {
            return Triple(null, emptyList(), emptyList())
        }
        if (symbolEntrySize != ELF64_SYMBOL_SIZE.toLong()) {
            throw IllegalArgumentException("ELF DT_SYMENT должен быть равен 24 для ELF64.")
        }

        val sysvCount = sysvHashAddress?.let {
            readSysvHashSymbolCount(input, it, loadSegments, fileLength)
        }
        val gnuCount = gnuHashAddress?.let {
            readGnuHashSymbolCount(input, it, loadSegments, fileLength)
        }
        val symbolCount = when {
            sysvCount != null && gnuCount != null -> {
                if (sysvCount != gnuCount) {
                    throw IllegalArgumentException("DT_HASH и DT_GNU_HASH сообщают разные размеры .dynsym.")
                }
                sysvCount
            }
            sysvCount != null -> sysvCount
            gnuCount != null -> gnuCount
            else -> return Triple(null, emptyList(), emptyList())
        }

        if (symbolCount !in 1..MAX_DYNAMIC_SYMBOLS) {
            throw IllegalArgumentException("ELF .dynsym превышает безопасный лимит $MAX_DYNAMIC_SYMBOLS символов.")
        }
        val tableSize = symbolCount.toLong() * ELF64_SYMBOL_SIZE
        val symbolFileOffset = mapVirtualAddressToFile(
            symbolTableAddress,
            tableSize,
            loadSegments,
            fileLength
        )

        val symbolBytes = readBytes(
            input,
            symbolFileOffset,
            tableSize.toInt(),
            fileLength
        )
        val exported = linkedSetOf<String>()
        val imported = linkedSetOf<String>()
        repeat(symbolCount) { index ->
            val symbolOffset = index * ELF64_SYMBOL_SIZE
            val nameOffset = u32(symbolBytes, symbolOffset)
            if (nameOffset == 0L) return@repeat

            val info = symbolBytes[symbolOffset + 4].toInt() and 0xff
            val other = symbolBytes[symbolOffset + 5].toInt() and 0xff
            val sectionIndex = u16(symbolBytes, symbolOffset + 6)
            val binding = info ushr 4
            val type = info and 0x0f
            val visibility = other and 0x03
            val externallyVisible = binding == 1 || binding == 2
            val functionSymbol = type == 2 || type == 10
            val defined = sectionIndex != 0
            val visible = visibility == 0 || visibility == 3
            if (!externallyVisible || !functionSymbol) return@repeat

            val name = readSymbolName(
                input,
                stringFileOffset,
                stringTableSize,
                nameOffset,
                fileLength
            ) ?: return@repeat

            when {
                defined && visible -> exported += name
                !defined && visibility == 0 -> imported += name
            }
        }
        return Triple(symbolCount, exported.toList(), imported.toList())
    }

    private fun readSysvHashSymbolCount(
        input: RandomAccessFile,
        address: Long,
        segments: List<LoadSegment>,
        fileLength: Long
    ): Int {
        val headerOffset = mapVirtualAddressToFile(address, 8L, segments, fileLength)
        val header = readBytes(input, headerOffset, 8, fileLength)
        val bucketCount = u32(header, 0)
        val chainCount = u32(header, 4)
        if (bucketCount !in 1..MAX_DYNAMIC_SYMBOLS.toLong() ||
            chainCount !in 1..MAX_DYNAMIC_SYMBOLS.toLong()
        ) {
            throw IllegalArgumentException("Некорректные размеры ELF DT_HASH.")
        }
        val tableSize = 8L + 4L * (bucketCount + chainCount)
        mapVirtualAddressToFile(address, tableSize, segments, fileLength)
        return chainCount.toInt()
    }

    private fun readGnuHashSymbolCount(
        input: RandomAccessFile,
        address: Long,
        segments: List<LoadSegment>,
        fileLength: Long
    ): Int {
        val headerOffset = mapVirtualAddressToFile(address, 16L, segments, fileLength)
        val header = readBytes(input, headerOffset, 16, fileLength)
        val bucketCount = u32(header, 0)
        val symbolOffset = u32(header, 4)
        val bloomCount = u32(header, 8)
        if (bucketCount !in 1..MAX_DYNAMIC_SYMBOLS.toLong() ||
            symbolOffset > MAX_DYNAMIC_SYMBOLS.toLong() ||
            bloomCount !in 1..65_536L
        ) {
            throw IllegalArgumentException("Некорректный заголовок ELF DT_GNU_HASH.")
        }

        val bloomBytes = bloomCount * 8L
        val bucketAddress = safeAdd(address, safeAdd(16L, bloomBytes))
        val bucketBytes = bucketCount * 4L
        val bucketFileOffset = mapVirtualAddressToFile(
            bucketAddress,
            bucketBytes,
            segments,
            fileLength
        )
        val buckets = readBytes(input, bucketFileOffset, bucketBytes.toInt(), fileLength)

        val chainAddress = safeAdd(bucketAddress, bucketBytes)
        val chainSegment = segments.firstOrNull { segment ->
            val end = safeAdd(segment.virtualAddress, segment.fileSize)
            chainAddress >= segment.virtualAddress && chainAddress < end
        } ?: throw IllegalArgumentException("ELF DT_GNU_HASH chain не отображается через PT_LOAD.")
        val chainRelativeOffset = chainAddress - chainSegment.virtualAddress
        val chainAvailableBytes = chainSegment.fileSize - chainRelativeOffset
        val maxChainEntries = minOf(
            chainAvailableBytes / 4L,
            (MAX_DYNAMIC_SYMBOLS.toLong() - symbolOffset).coerceAtLeast(0L)
        )
        if (maxChainEntries == 0L && symbolOffset < MAX_DYNAMIC_SYMBOLS.toLong()) {
            throw IllegalArgumentException("ELF DT_GNU_HASH chain отсутствует.")
        }
        val chainFileOffset = safeAdd(chainSegment.fileOffset, chainRelativeOffset)
        val chainBytes = readBytes(
            input,
            chainFileOffset,
            (maxChainEntries * 4L).toInt(),
            fileLength
        )
        val visited = BooleanArray(maxChainEntries.toInt())
        var maxSymbolIndex = -1L

        repeat(bucketCount.toInt()) { bucketIndex ->
            val bucket = u32(buckets, bucketIndex * 4)
            if (bucket == 0L) return@repeat
            if (bucket < symbolOffset || bucket >= MAX_DYNAMIC_SYMBOLS.toLong()) {
                throw IllegalArgumentException("ELF DT_GNU_HASH содержит индекс символа вне лимита.")
            }

            var symbolIndex = bucket
            while (symbolIndex < MAX_DYNAMIC_SYMBOLS.toLong()) {
                val chainIndex = symbolIndex - symbolOffset
                if (chainIndex >= maxChainEntries) {
                    throw IllegalArgumentException("ELF DT_GNU_HASH chain выходит за границы PT_LOAD.")
                }
                val arrayIndex = chainIndex.toInt()
                if (visited[arrayIndex]) break
                visited[arrayIndex] = true

                val chainHash = u32(chainBytes, arrayIndex * 4)
                maxSymbolIndex = maxOf(maxSymbolIndex, symbolIndex)
                if ((chainHash and 1L) != 0L) break
                symbolIndex++
            }
        }

        val count = if (maxSymbolIndex < 0L) symbolOffset else maxSymbolIndex + 1L
        if (count !in 1..MAX_DYNAMIC_SYMBOLS.toLong()) {
            throw IllegalArgumentException("ELF DT_GNU_HASH вычислил недопустимое число символов.")
        }
        return count.toInt()
    }

    private fun readSymbolName(
        input: RandomAccessFile,
        stringFileOffset: Long,
        stringTableSize: Long,
        stringOffset: Long,
        fileLength: Long
    ): String? {
        if (stringOffset <= 0L || stringOffset >= stringTableSize) return null
        val maxBytes = minOf(
            stringTableSize - stringOffset,
            MAX_SYMBOL_NAME_BYTES.toLong()
        ).toInt()
        val bytes = readBytes(
            input,
            safeAdd(stringFileOffset, stringOffset),
            maxBytes,
            fileLength
        )
        val terminator = bytes.indexOf(0)
        if (terminator <= 0) return null
        val nameBytes = bytes.copyOfRange(0, terminator)
        if (nameBytes.any { (it.toInt() and 0xff) !in 0x21..0x7e }) return null
        return nameBytes.toString(Charsets.US_ASCII)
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

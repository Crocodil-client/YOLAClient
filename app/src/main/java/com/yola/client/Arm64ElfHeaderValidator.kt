package com.yola.client

/**
 * Validates the fixed ELF64 header fields expected for an Android AArch64 shared library.
 *
 * This is an input-format gate only. It does not prove that the program-header table,
 * dynamic symbols, linker dependencies, or Minecraft build-specific interfaces are valid.
 */
internal object Arm64ElfHeaderValidator {
    private const val ELF_HEADER_SIZE = 64
    private const val ELF_PROGRAM_HEADER_MIN_SIZE = 56
    private const val MAX_PROGRAM_HEADER_COUNT = 128

    private const val ET_DYN = 3
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val ELF_VERSION_CURRENT = 1
    private const val EM_AARCH64 = 183

    fun isElf64Aarch64(header: ByteArray): Boolean {
        if (header.size < ELF_HEADER_SIZE) return false

        val hasElfMagic = header[0] == 0x7f.toByte() &&
            header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() &&
            header[3] == 'F'.code.toByte()
        if (!hasElfMagic) return false

        val elfClass = u8(header, 4)
        val dataEncoding = u8(header, 5)
        val identVersion = u8(header, 6)
        val fileType = u16(header, 16)
        val machine = u16(header, 18)
        val headerVersion = u32(header, 20)
        val headerSize = u16(header, 52)
        val programHeaderEntrySize = u16(header, 54)
        val programHeaderCount = u16(header, 56)

        return elfClass == ELF_CLASS_64 &&
            dataEncoding == ELF_DATA_LITTLE_ENDIAN &&
            identVersion == ELF_VERSION_CURRENT &&
            fileType == ET_DYN &&
            machine == EM_AARCH64 &&
            headerVersion == ELF_VERSION_CURRENT.toLong() &&
            headerSize == ELF_HEADER_SIZE &&
            programHeaderEntrySize >= ELF_PROGRAM_HEADER_MIN_SIZE &&
            programHeaderCount in 1..MAX_PROGRAM_HEADER_COUNT
    }

    private fun u8(bytes: ByteArray, offset: Int): Int =
        bytes[offset].toInt() and 0xff

    private fun u16(bytes: ByteArray, offset: Int): Int =
        u8(bytes, offset) or (u8(bytes, offset + 1) shl 8)

    private fun u32(bytes: ByteArray, offset: Int): Long =
        u16(bytes, offset).toLong() or (u16(bytes, offset + 2).toLong() shl 16)
}

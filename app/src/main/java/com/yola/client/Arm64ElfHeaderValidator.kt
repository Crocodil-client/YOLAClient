package com.yola.client

/**
 * Minimal ELF header gate for the Bedrock ARM64 shared library.
 *
 * This verifies the file class, byte order and e_machine field only. It does not prove
 * that the full ELF is loadable or that its symbols/hooks match a particular game build.
 */
internal object Arm64ElfHeaderValidator {
    private const val ELF_HEADER_MIN_SIZE = 20
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LITTLE_ENDIAN = 1
    private const val EM_AARCH64 = 183

    fun isElf64Aarch64(header: ByteArray): Boolean {
        if (header.size < ELF_HEADER_MIN_SIZE) return false

        val hasElfMagic = header[0] == 0x7f.toByte() &&
            header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() &&
            header[3] == 'F'.code.toByte()
        if (!hasElfMagic) return false

        val elfClass = header[4].toInt() and 0xff
        val dataEncoding = header[5].toInt() and 0xff
        val machine = (header[18].toInt() and 0xff) or
            ((header[19].toInt() and 0xff) shl 8)

        return elfClass == ELF_CLASS_64 &&
            dataEncoding == ELF_DATA_LITTLE_ENDIAN &&
            machine == EM_AARCH64
    }
}

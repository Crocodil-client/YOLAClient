package com.yola.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Arm64ElfHeaderValidatorTest {
    @Test
    fun acceptsElf64LittleEndianAarch64SharedLibraryHeader() {
        assertTrue(Arm64ElfHeaderValidator.isElf64Aarch64(validHeader()))
    }

    @Test
    fun rejectsWrongMagic() {
        val header = validHeader()
        header[0] = 0
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsElf32() {
        val header = validHeader()
        header[4] = 1
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsBigEndian() {
        val header = validHeader()
        header[5] = 2
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsNonArm64Machine() {
        val header = validHeader()
        putU16(header, 18, 62)
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsExecutableInsteadOfSharedLibrary() {
        val header = validHeader()
        putU16(header, 16, 2) // ET_EXEC
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsUnsupportedElfIdentVersion() {
        val header = validHeader()
        header[6] = 0
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsUnsupportedElfHeaderVersion() {
        val header = validHeader()
        putU32(header, 20, 0)
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsTooSmallProgramHeaderEntrySize() {
        val header = validHeader()
        putU16(header, 54, 20)
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsIncorrectElfHeaderSize() {
        val header = validHeader()
        putU16(header, 52, 20)
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsMissingOrExcessiveProgramHeaderCount() {
        val missing = validHeader()
        putU16(missing, 56, 0)
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(missing))

        val excessive = validHeader()
        putU16(excessive, 56, 129)
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(excessive))
    }

    @Test
    fun rejectsTruncatedHeader() {
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(ByteArray(63)))
    }

    private fun validHeader() = ByteArray(64).apply {
        this[0] = 0x7f
        this[1] = 'E'.code.toByte()
        this[2] = 'L'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[4] = 2
        this[5] = 1
        this[6] = 1
        putU16(this, 16, 3) // ET_DYN
        putU16(this, 18, 183)
        putU32(this, 20, 1)
        putU16(this, 52, 64)
        putU16(this, 54, 56)
        putU16(this, 56, 1)
    }

    private fun putU16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xff).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun putU32(bytes: ByteArray, offset: Int, value: Int) {
        putU16(bytes, offset, value and 0xffff)
        putU16(bytes, offset + 2, value ushr 16)
    }
}

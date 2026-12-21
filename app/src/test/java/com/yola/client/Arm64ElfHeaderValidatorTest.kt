package com.yola.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Arm64ElfHeaderValidatorTest {
    @Test
    fun acceptsElf64LittleEndianAarch64Header() {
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
        header[18] = 0x3e
        header[19] = 0
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(header))
    }

    @Test
    fun rejectsTruncatedHeader() {
        assertFalse(Arm64ElfHeaderValidator.isElf64Aarch64(ByteArray(19)))
    }

    private fun validHeader() = ByteArray(20).apply {
        this[0] = 0x7f
        this[1] = 'E'.code.toByte()
        this[2] = 'L'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[4] = 2
        this[5] = 1
        this[18] = 183.toByte()
        this[19] = 0
    }
}

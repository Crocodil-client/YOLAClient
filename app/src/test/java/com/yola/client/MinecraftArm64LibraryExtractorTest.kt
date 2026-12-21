package com.yola.client

import java.io.File
import java.nio.file.Files
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftArm64LibraryExtractorTest {
    @Test
    fun storagePreflightRequiresTheRequestedBytesAndReservedHeadroom() {
        assertTrue(MinecraftArm64LibraryExtractor.hasEnoughStorage(200L, 100L, 100L))
        assertFalse(MinecraftArm64LibraryExtractor.hasEnoughStorage(199L, 100L, 100L))
        assertFalse(MinecraftArm64LibraryExtractor.hasEnoughStorage(-1L, 0L, 0L))
        assertFalse(MinecraftArm64LibraryExtractor.hasEnoughStorage(1L, -1L, 0L))
        assertFalse(MinecraftArm64LibraryExtractor.hasEnoughStorage(1L, 0L, -1L))
    }

    @Test
    fun storageGuardRejectsAChunkAfterExternalWritesConsumeTheReserve() {
        val reserve = 64L * 1024L * 1024L
        val chunk = 1024L * 1024L

        assertTrue(
            MinecraftArm64LibraryExtractor.hasEnoughStorage(
                reserve + chunk + 1L, chunk, reserve
            )
        )
        assertFalse(
            MinecraftArm64LibraryExtractor.hasEnoughStorage(
                reserve + chunk - 1L, chunk, reserve
            )
        )
    }

    @Test
    fun storagePreflightAvoidsOverflowForLargeValues() {
        assertFalse(
            MinecraftArm64LibraryExtractor.hasEnoughStorage(
                Long.MAX_VALUE, Long.MAX_VALUE, 1L
            )
        )
        assertTrue(
            MinecraftArm64LibraryExtractor.hasEnoughStorage(
                Long.MAX_VALUE, Long.MAX_VALUE - 1L, 1L
            )
        )
    }
    @Test
    fun extractsArm64LibrariesAndWritesVerifiableManifest() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf(
                    "lib/arm64-v8a/libminecraftpe.so" to fakeElf(),
                    "lib/arm64-v8a/libfmod.so" to fakeElf(extra = 1),
                    "lib/armeabi-v7a/libminecraftpe.so" to fakeElf(),
                    "assets/ignored.bin" to byteArrayOf(1, 2, 3)
                )
            )
            val destination = File(root, "runtime/abc123")

            val snapshot = MinecraftArm64LibraryExtractor.extract(
                apkFile = apk,
                destination = destination,
                apkSha256 = "a".repeat(64),
                buildVersion = "1.26.40.26"
            )

            assertEquals(2, snapshot.libraries.size)
            assertEquals("1.26.40.26", snapshot.buildVersion)
            assertEquals(fakeElf().size.toLong() + fakeElf(extra = 1).size, snapshot.totalBytes)
            assertTrue(File(destination, "libminecraftpe.so").isFile)
            assertFalse(File(destination, "ignored.bin").exists())
            assertTrue(MinecraftArm64LibraryExtractor.verifyIntegrity(snapshot))

            val restored = MinecraftArm64LibraryExtractor.readSnapshot(
                destination,
                "a".repeat(64)
            )
            assertNotNull(restored)
            assertEquals(snapshot.totalBytes, restored!!.totalBytes)
        }
    }

    @Test
    fun rejectsNonAarch64LibraryAndRemovesStagingDirectory() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf(machine = 62))
            )
            val destination = File(root, "runtime/bad-build")

            val error = runCatching {
                MinecraftArm64LibraryExtractor.extract(
                    apkFile = apk,
                    destination = destination,
                    apkSha256 = "b".repeat(64),
                    buildVersion = null
                )
            }.exceptionOrNull()

            assertNotNull(error)
            assertFalse(destination.exists())
            assertTrue(File(root, "runtime/.bad-build.staging").let { !it.exists() })
        }
    }

    @Test
    fun refusesManifestForAnotherApkDigest() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf())
            )
            val destination = File(root, "runtime/one")
            MinecraftArm64LibraryExtractor.extract(
                apk, destination, "c".repeat(64), "1.26.40.20"
            )

            assertTrue(
                MinecraftArm64LibraryExtractor.readSnapshot(
                    destination,
                    "d".repeat(64)
                ) == null
            )
        }
    }

    @Test
    fun integrityCheckDetectsModifiedExtractedLibrary() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf())
            )
            val snapshot = MinecraftArm64LibraryExtractor.extract(
                apk,
                File(root, "runtime/modified"),
                "e".repeat(64),
                null
            )
            File(snapshot.directory, "libminecraftpe.so").writeBytes(byteArrayOf(1, 2, 3))

            assertFalse(MinecraftArm64LibraryExtractor.verifyIntegrity(snapshot))
        }
    }

    @Test
    fun rejectsManifestWhenDeclaredLibraryCountDoesNotMatchInventory() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf())
            )
            val destination = File(root, "runtime/count")
            val apkSha = "1".repeat(64)
            MinecraftArm64LibraryExtractor.extract(apk, destination, apkSha, null)

            editManifest(destination) { properties ->
                properties.setProperty("library_count", "2")
            }

            assertTrue(MinecraftArm64LibraryExtractor.readSnapshot(destination, apkSha) == null)
        }
    }

    @Test
    fun rejectsManifestWithImpossibleLibrarySizesAndTotals() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf())
            )
            val destination = File(root, "runtime/size")
            val apkSha = "2".repeat(64)
            MinecraftArm64LibraryExtractor.extract(apk, destination, apkSha, null)

            editManifest(destination) { properties ->
                properties.setProperty("library.libminecraftpe.so.size", Long.MAX_VALUE.toString())
                properties.setProperty("total_bytes", Long.MAX_VALUE.toString())
            }

            assertTrue(MinecraftArm64LibraryExtractor.readSnapshot(destination, apkSha) == null)
        }
    }

    @Test
    fun rejectsManifestTotalsOutsideTheExtractorLimit() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf())
            )
            val destination = File(root, "runtime/total")
            val apkSha = "3".repeat(64)
            MinecraftArm64LibraryExtractor.extract(apk, destination, apkSha, null)

            listOf("-1", "0", Long.MAX_VALUE.toString()).forEach { invalidTotal ->
                editManifest(destination) { properties ->
                    properties.setProperty("total_bytes", invalidTotal)
                }
                assertTrue(MinecraftArm64LibraryExtractor.readSnapshot(destination, apkSha) == null)
            }
        }
    }

    @Test
    fun rejectsOversizedManifestBeforeParsingProperties() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf())
            )
            val destination = File(root, "runtime/manifest")
            val apkSha = "4".repeat(64)
            MinecraftArm64LibraryExtractor.extract(apk, destination, apkSha, null)
            File(destination, "yola-native-libraries.properties")
                .writeBytes(ByteArray(128 * 1024 + 1) { 'x'.code.toByte() })

            assertTrue(MinecraftArm64LibraryExtractor.readSnapshot(destination, apkSha) == null)
        }
    }

    private fun editManifest(directory: File, edit: (Properties) -> Unit) {
        val manifest = File(directory, "yola-native-libraries.properties")
        val properties = Properties()
        manifest.inputStream().use { properties.load(it) }
        edit(properties)
        manifest.outputStream().buffered().use { properties.store(it, "test manifest") }
    }

    private fun createApk(root: File, entries: Map<String, ByteArray>): File {
        val apk = File(root, "game.apk")
        ZipOutputStream(apk.outputStream().buffered()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return apk
    }

    private fun fakeElf(machine: Int = 183, extra: Int = 0): ByteArray {
        val bytes = ByteArray(64 + extra)
        bytes[0] = 0x7f
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = 2
        bytes[5] = 1
        bytes[6] = 1
        putU16(bytes, 16, 3) // ET_DYN
        putU16(bytes, 18, machine)
        putU32(bytes, 20, 1)
        putU16(bytes, 52, 64)
        putU16(bytes, 54, 56)
        putU16(bytes, 56, 1)
        return bytes
    }

    private fun putU16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value and 0xff).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun putU32(bytes: ByteArray, offset: Int, value: Int) {
        putU16(bytes, offset, value and 0xffff)
        putU16(bytes, offset + 2, value ushr 16)
    }

    private fun withTempDirectory(block: (File) -> Unit) {
        val directory = Files.createTempDirectory("yola-native-libs-test").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }
    @Test
    fun refusesToReuseTamperedNativeLibraryCache() {
        withTempDirectory { root ->
            val apk = createApk(
                root,
                mapOf("lib/arm64-v8a/libminecraftpe.so" to fakeElf())
            )
            val destination = File(root, "runtime/cache")
            val apkSha = "f".repeat(64)
            val first = MinecraftArm64LibraryExtractor.extract(apk, destination, apkSha, null)
            File(first.directory, "libminecraftpe.so").writeBytes(ByteArray(64) { 7 })

            val error = runCatching {
                MinecraftArm64LibraryExtractor.extract(apk, destination, apkSha, null)
            }.exceptionOrNull()

            assertNotNull(error)
        }
    }

}

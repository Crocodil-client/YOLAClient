package com.yola.client

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftImportStorageCleanerTest {
    @Test
    fun removesOnlySupersededImporterFilesAndRuntimeDirectories() {
        withTempDirectory { root ->
            val imports = File(root, "game-apks").apply { mkdirs() }
            val runtime = File(root, "minecraft-runtime").apply { mkdirs() }

            val activeApk = File(imports, "minecraft-1.26.40.26-0123456789ab.apk")
                .apply { writeText("active") }
            val oldApk = File(imports, "minecraft-1.26.30.02-fedcba987654.apk")
                .apply { writeText("old") }
            val temporaryApk = File(imports, "minecraft-import-123456789012345.apk")
                .apply { writeText("temporary") }
            val unrelatedFile = File(imports, "notes.txt").apply { writeText("keep") }

            val activeNative = File(runtime, "0123456789abcdef").apply { mkdirs() }
            File(activeNative, "libminecraftpe.so").writeText("active native")
            val oldNative = File(runtime, "fedcba9876543210").apply { mkdirs() }
            File(oldNative, "libminecraftpe.so").writeText("old native")
            val staleStaging = File(runtime, ".abcdef0123456789.staging").apply { mkdirs() }
            File(staleStaging, "partial.so").writeText("partial")
            val unrelatedDirectory = File(runtime, "notes").apply { mkdirs() }
            File(unrelatedDirectory, "keep.txt").writeText("keep")

            val removed = MinecraftImportStorageCleaner.cleanup(
                importDirectory = imports,
                runtimeRoot = runtime,
                keepApk = activeApk,
                keepNativeDirectory = activeNative
            )

            assertEquals(4, removed)
            assertTrue(activeApk.isFile)
            assertFalse(oldApk.exists())
            assertFalse(temporaryApk.exists())
            assertTrue(unrelatedFile.isFile)
            assertTrue(activeNative.isDirectory)
            assertFalse(oldNative.exists())
            assertFalse(staleStaging.exists())
            assertTrue(unrelatedDirectory.isDirectory)
        }
    }

    @Test
    fun refusesCleanupWhenActiveFilesAreOutsideOwnedDirectories() {
        withTempDirectory { root ->
            val imports = File(root, "game-apks").apply { mkdirs() }
            val runtime = File(root, "minecraft-runtime").apply { mkdirs() }
            val oldApk = File(imports, "minecraft-1.26.30.02-fedcba987654.apk")
                .apply { writeText("old") }
            val activeApk = File(root, "outside.apk").apply { writeText("outside") }
            val activeNative = File(runtime, "0123456789abcdef").apply { mkdirs() }
            val outsideNative = File(root, "outside-native").apply { mkdirs() }

            val removed = MinecraftImportStorageCleaner.cleanup(
                importDirectory = imports,
                runtimeRoot = runtime,
                keepApk = activeApk,
                keepNativeDirectory = outsideNative
            )

            assertEquals(0, removed)
            assertTrue(oldApk.isFile)
            assertTrue(activeNative.isDirectory)
        }
    }

    private fun withTempDirectory(block: (File) -> Unit) {
        val directory = Files.createTempDirectory("yola-import-cleanup-test").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }
}

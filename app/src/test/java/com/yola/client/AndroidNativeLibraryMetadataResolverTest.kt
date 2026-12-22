package com.yola.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidNativeLibraryMetadataResolverTest {
    @Test
    fun resolvesManifestLibraryBaseNameToAndroidSoFileName() {
        val result = AndroidNativeLibraryMetadataResolver.resolve(
            declaredLibraryName = "minecraftpe",
            packagedLibraryFileNames = setOf("libminecraftpe.so", "libc++_shared.so")
        )

        assertEquals("libminecraftpe.so", result.expectedFileName)
        assertEquals(true, result.isPackaged)
        assertNull(result.diagnostic)
    }

    @Test
    fun usesDocumentedMainLibraryDefaultWhenMetadataIsAbsent() {
        val result = AndroidNativeLibraryMetadataResolver.resolve(
            declaredLibraryName = null,
            packagedLibraryFileNames = setOf("libmain.so")
        )

        assertEquals("libmain.so", result.expectedFileName)
        assertEquals(true, result.isPackaged)
        assertNull(result.diagnostic)
    }

    @Test
    fun reportsWhenMetadataLibraryIsNotPresentInImportedApk() {
        val result = AndroidNativeLibraryMetadataResolver.resolve(
            declaredLibraryName = "game",
            packagedLibraryFileNames = setOf("libminecraftpe.so")
        )

        assertEquals("libgame.so", result.expectedFileName)
        assertEquals(false, result.isPackaged)
        assertTrue(result.diagnostic.orEmpty().contains("libgame.so"))
    }

    @Test
    fun rejectsFilenameRatherThanBaseNameInManifestMetadata() {
        val result = AndroidNativeLibraryMetadataResolver.resolve(
            declaredLibraryName = "libminecraftpe.so",
            packagedLibraryFileNames = setOf("libminecraftpe.so")
        )

        assertNull(result.expectedFileName)
        assertNull(result.isPackaged)
        assertTrue(result.diagnostic.orEmpty().contains("базовое имя"))
    }

    @Test
    fun rejectsPathLikeManifestLibraryNames() {
        val result = AndroidNativeLibraryMetadataResolver.resolve(
            declaredLibraryName = "../libminecraftpe",
            packagedLibraryFileNames = setOf("libminecraftpe.so")
        )

        assertNull(result.expectedFileName)
        assertNull(result.isPackaged)
        assertTrue(result.diagnostic.orEmpty().contains("недопустимое"))
    }
}

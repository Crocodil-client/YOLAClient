package com.yola.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftRuntimePreflightTest {

    @Test
    fun prefersActivityNativeLibraryMetadataOverApplicationFallback() {
        assertEquals(
            "minecraftpe",
            MinecraftRuntimePreflight.selectNativeLibraryName(
                listOf(
                    "application=default",
                    "com.mojang.minecraftpe.MainActivity=minecraftpe"
                )
            )
        )
        assertEquals(
            "fallback",
            MinecraftRuntimePreflight.selectNativeLibraryName(
                listOf("application=fallback")
            )
        )
        assertEquals(
            null,
            MinecraftRuntimePreflight.selectNativeLibraryName(emptyList())
        )
        assertEquals(
            null,
            MinecraftRuntimePreflight.selectNativeLibraryName(listOf("application="))
        )
    }

    @Test
    fun recognizesOnlyTopLevelDexFiles() {
        assertTrue(MinecraftRuntimePreflight.isDexEntryName("classes.dex"))
        assertTrue(MinecraftRuntimePreflight.isDexEntryName("classes2.dex"))
        assertTrue(MinecraftRuntimePreflight.isDexEntryName("classes12.dex"))
        assertFalse(MinecraftRuntimePreflight.isDexEntryName("assets/classes.dex"))
        assertFalse(MinecraftRuntimePreflight.isDexEntryName("../classes.dex"))
        assertFalse(MinecraftRuntimePreflight.isDexEntryName("classes1.dex"))
        assertFalse(MinecraftRuntimePreflight.isDexEntryName("classes.dex/"))
    }

    @Test
    fun normalizesManifestComponentNames() {
        assertEquals(
            "com.mojang.minecraftpe.MainActivity",
            MinecraftRuntimePreflight.normalizeComponentName(
                "com.mojang.minecraftpe",
                ".MainActivity"
            )
        )
        assertEquals(
            "com.mojang.minecraftpe.MainActivity",
            MinecraftRuntimePreflight.normalizeComponentName(
                "com.mojang.minecraftpe",
                "MainActivity"
            )
        )
        assertEquals(
            "com.vendor.GameActivity",
            MinecraftRuntimePreflight.normalizeComponentName(
                "com.mojang.minecraftpe",
                "com.vendor.GameActivity"
            )
        )
        assertEquals(
            null,
            MinecraftRuntimePreflight.normalizeComponentName(
                "com.mojang.minecraftpe",
                " "
            )
        )
    }
}

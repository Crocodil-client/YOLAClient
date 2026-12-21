package com.yola.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MinecraftBuildVersionResolverTest {
    @Test
    fun resolvesExactBuildFromVersionCodeWhenManifestIsShort() {
        assertEquals(
            "1.26.40.26",
            MinecraftBuildVersionResolver.resolve("1.26.40", 972604026L)
        )
    }

    @Test
    fun keepsCompleteManifestBuild() {
        assertEquals(
            "1.26.40.20",
            MinecraftBuildVersionResolver.resolve("1.26.40.20", 972604026L)
        )
    }

    @Test
    fun decodesBedrockVersionCodeWithoutManifestVersion() {
        assertEquals(
            "1.26.40.00",
            MinecraftBuildVersionResolver.resolve(null, 972604000L)
        )
    }

    @Test
    fun returnsShortManifestOnlyWhenVersionCodeIsUnrecognized() {
        assertEquals(
            "1.26.40",
            MinecraftBuildVersionResolver.resolve("1.26.40", 0L)
        )
    }

    @Test
    fun rejectsUuidAndUnrecognizedVersionCode() {
        assertNull(MinecraftBuildVersionResolver.resolve("instance-2f31-uuid", 123456L))
    }
    @Test
    fun normalizesManifestVersionWithoutLeadingOne() {
        assertEquals("1.26.40.27", MinecraftBuildVersionResolver.resolve("26.40.27", 0L))
    }

    @Test
    fun stripsManifestChannelSuffixBeforeResolving() {
        assertEquals("1.26.40.30", MinecraftBuildVersionResolver.resolve("1.26.40-beta", 972604030L))
    }

    @Test
    fun rejectsUnrecognizedNumericVersionCode() {
        assertNull(MinecraftBuildVersionResolver.resolve(null, 123456789L))
    }

}

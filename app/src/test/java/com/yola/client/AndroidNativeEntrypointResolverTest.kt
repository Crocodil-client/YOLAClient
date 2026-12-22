package com.yola.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidNativeEntrypointResolverTest {
    @Test
    fun usesGameActivityDefaultEntrypoint() {
        val result = AndroidNativeEntrypointResolver.resolve(
            declaredFunctionName = null,
            activitySuperclassKind = ActivitySuperclassReport.Kind.GAME_ACTIVITY
        )

        assertEquals("GameActivity_onCreate", result.functionName)
        assertEquals("GameActivity default", result.source)
    }

    @Test
    fun usesNativeActivityDefaultEntrypoint() {
        val result = AndroidNativeEntrypointResolver.resolve(
            declaredFunctionName = null,
            activitySuperclassKind = ActivitySuperclassReport.Kind.NATIVE_ACTIVITY
        )

        assertEquals("ANativeActivity_onCreate", result.functionName)
        assertEquals("NativeActivity default", result.source)
    }

    @Test
    fun explicitManifestFunctionOverridesActivityDefault() {
        val result = AndroidNativeEntrypointResolver.resolve(
            declaredFunctionName = "BedrockNativeCreate",
            activitySuperclassKind = ActivitySuperclassReport.Kind.GAME_ACTIVITY
        )

        assertEquals("BedrockNativeCreate", result.functionName)
        assertEquals("android.app.func_name", result.source)
    }

    @Test
    fun doesNotInventDefaultForOrdinaryActivity() {
        val result = AndroidNativeEntrypointResolver.resolve(
            declaredFunctionName = null,
            activitySuperclassKind = ActivitySuperclassReport.Kind.PLATFORM_ACTIVITY
        )

        assertNull(result.functionName)
        assertNull(result.source)
    }

    @Test
    fun ignoresBlankExplicitFunctionNameAndFallsBackToSuperclassDefault() {
        val result = AndroidNativeEntrypointResolver.resolve(
            declaredFunctionName = "   ",
            activitySuperclassKind = ActivitySuperclassReport.Kind.NATIVE_ACTIVITY
        )

        assertEquals("ANativeActivity_onCreate", result.functionName)
        assertEquals("NativeActivity default", result.source)
    }
}

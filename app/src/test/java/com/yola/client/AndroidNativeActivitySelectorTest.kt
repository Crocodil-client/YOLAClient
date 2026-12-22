package com.yola.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidNativeActivitySelectorTest {
    private fun candidate(
        name: String,
        kind: ActivitySuperclassReport.Kind? = null,
        function: String? = null,
        library: String? = null
    ) = NativeActivityCandidate(name, kind, function, library)

    @Test
    fun selectsTheOnlyDetectedGameActivity() {
        val selected = AndroidNativeActivitySelector.select(
            listOf(
                candidate("com.game.SettingsActivity", ActivitySuperclassReport.Kind.PLATFORM_ACTIVITY, library = "settings"),
                candidate("com.game.MainActivity", ActivitySuperclassReport.Kind.GAME_ACTIVITY)
            )
        )

        assertEquals("com.game.MainActivity", selected.activity?.activityName)
        assertNull(selected.diagnostic)
    }

    @Test
    fun selectsTheOnlyDetectedNativeActivity() {
        val selected = AndroidNativeActivitySelector.select(
            listOf(candidate("com.game.MainActivity", ActivitySuperclassReport.Kind.NATIVE_ACTIVITY))
        )

        assertEquals("com.game.MainActivity", selected.activity?.activityName)
        assertNull(selected.diagnostic)
    }

    @Test
    fun explicitFunctionMetadataDisambiguatesMultipleNativeActivities() {
        val selected = AndroidNativeActivitySelector.select(
            listOf(
                candidate("com.game.FirstActivity", ActivitySuperclassReport.Kind.GAME_ACTIVITY),
                candidate("com.game.SecondActivity", ActivitySuperclassReport.Kind.NATIVE_ACTIVITY, function = "BedrockCreate")
            )
        )

        assertEquals("com.game.SecondActivity", selected.activity?.activityName)
        assertNull(selected.diagnostic)
    }

    @Test
    fun reportsAmbiguityInsteadOfChoosingFirstNativeActivity() {
        val selected = AndroidNativeActivitySelector.select(
            listOf(
                candidate("com.game.FirstActivity", ActivitySuperclassReport.Kind.GAME_ACTIVITY),
                candidate("com.game.SecondActivity", ActivitySuperclassReport.Kind.NATIVE_ACTIVITY)
            )
        )

        assertNull(selected.activity)
        assertEquals(
            "найдено несколько native Activity; метаданных недостаточно для однозначного выбора",
            selected.diagnostic
        )
    }

    @Test
    fun usesUniqueExplicitEntrypointWhenSuperclassCannotBeResolved() {
        val selected = AndroidNativeActivitySelector.select(
            listOf(
                candidate("com.game.OtherActivity"),
                candidate("com.game.NativeHost", function = "CustomCreate")
            )
        )

        assertEquals("com.game.NativeHost", selected.activity?.activityName)
        assertNull(selected.diagnostic)
    }

    @Test
    fun usesUniqueLibraryMetadataAsLastResortWithoutInventingEntrypointKind() {
        val selected = AndroidNativeActivitySelector.select(
            listOf(
                candidate("com.game.NativeHost", library = "minecraftpe"),
                candidate("com.game.OtherActivity")
            )
        )

        assertEquals("com.game.NativeHost", selected.activity?.activityName)
        assertNull(selected.activity?.superclassKind)
    }

    @Test
    fun reportsAmbiguousActivityLibraryMetadata() {
        val selected = AndroidNativeActivitySelector.select(
            listOf(
                candidate("com.game.FirstActivity", library = "first"),
                candidate("com.game.SecondActivity", library = "second")
            )
        )

        assertNull(selected.activity)
        assertEquals(
            "несколько Activity задают android.app.lib_name, но native Activity не удалось однозначно определить",
            selected.diagnostic
        )
    }
}

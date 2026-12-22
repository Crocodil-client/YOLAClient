package com.yola.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftSigningIdentityMatcherTest {
    @Test
    fun acceptsSameSingleSigner() {
        val installed = identity("current-a", setOf("current-a"))
        val imported = identity("current-a", setOf("current-a"))
        assertTrue(MinecraftSigningIdentityMatcher.matches(installed, imported))
    }

    @Test
    fun acceptsVerifiedSingleSignerRotationWithSharedHistory() {
        val installed = identity("new-key", setOf("old-key", "new-key"))
        val imported = identity("old-key", setOf("old-key"))
        assertTrue(MinecraftSigningIdentityMatcher.matches(installed, imported))
    }

    @Test
    fun rejectsUnrelatedSingleSigner() {
        val installed = identity("official", setOf("official"))
        val imported = identity("other", setOf("other"))
        assertFalse(MinecraftSigningIdentityMatcher.matches(installed, imported))
    }

    @Test
    fun requiresExactSignerSetForMultiSignerPackages() {
        val installed = YolaSigningIdentity(
            currentSigners = setOf("one", "two"),
            certificateHistory = setOf("one", "two"),
            hasMultipleSigners = true
        )
        val same = YolaSigningIdentity(
            currentSigners = setOf("two", "one"),
            certificateHistory = setOf("two", "one"),
            hasMultipleSigners = true
        )
        val incomplete = YolaSigningIdentity(
            currentSigners = setOf("one"),
            certificateHistory = setOf("one"),
            hasMultipleSigners = true
        )
        assertTrue(MinecraftSigningIdentityMatcher.matches(installed, same))
        assertFalse(MinecraftSigningIdentityMatcher.matches(installed, incomplete))
    }

    @Test
    fun rejectsEmptySigningIdentity() {
        val installed = identity("official", setOf("official"))
        val missing = identity("", emptySet())
        assertFalse(MinecraftSigningIdentityMatcher.matches(installed, missing))
    }

    @Test
    fun rejectsMissingInstalledOrImportedIdentity() {
        val available = identity("official", setOf("official"))
        assertFalse(MinecraftSigningIdentityMatcher.matches(null, available))
        assertFalse(MinecraftSigningIdentityMatcher.matches(available, null))
    }

    private fun identity(current: String, history: Set<String>) = YolaSigningIdentity(
        currentSigners = if (current.isEmpty()) emptySet() else setOf(current),
        certificateHistory = history,
        hasMultipleSigners = false
    )
}

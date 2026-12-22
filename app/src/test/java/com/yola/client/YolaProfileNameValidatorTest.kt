package com.yola.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YolaProfileNameValidatorTest {
    @Test
    fun acceptsReadableProfileNames() {
        assertTrue(YolaProfileNameValidator.isValid("Default"))
        assertTrue(YolaProfileNameValidator.isValid("PvP 1"))
        assertTrue(YolaProfileNameValidator.isValid("Builder-Mode"))
        assertTrue(YolaProfileNameValidator.isValid("Мой профиль"))
    }

    @Test
    fun rejectsBlankOrOverlongNames() {
        assertFalse(YolaProfileNameValidator.isValid(""))
        assertFalse(YolaProfileNameValidator.isValid("   "))
        assertFalse(YolaProfileNameValidator.isValid("A".repeat(25)))
    }

    @Test
    fun rejectsPathSeparatorsAndControlCharacters() {
        assertFalse(YolaProfileNameValidator.isValid("../profile"))
        assertFalse(YolaProfileNameValidator.isValid("profile/name"))
        assertFalse(YolaProfileNameValidator.isValid("line\nbreak"))
    }
}

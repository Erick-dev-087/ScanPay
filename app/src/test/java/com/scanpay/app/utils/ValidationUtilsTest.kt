package com.scanpay.app.utils

import org.junit.Assert.*
import org.junit.Test

class ValidationUtilsTest {
    @Test fun kenyanNumbersNormalizeWithoutAcceptingAlphabeticInput() {
        listOf("0712345678", "712345678", "+254 712 345 678", "(0712) 345-678").forEach {
            assertTrue(ValidationUtils.isValidPhone(it))
            assertEquals("254712345678", ValidationUtils.normalizePhone(it))
        }
        assertTrue(ValidationUtils.isValidPhone("0112345678"))
        listOf("abc0712345678", "254212345678", "07123", "").forEach {
            assertFalse(ValidationUtils.isValidPhone(it))
        }
    }

    @Test fun passwordLimitsMatchBackendAndBcryptBytes() {
        assertFalse(ValidationUtils.isValidPassword("short"))
        assertTrue(ValidationUtils.isValidPassword("password"))
        assertTrue(ValidationUtils.isValidPassword("a".repeat(72)))
        assertFalse(ValidationUtils.isValidPassword("a".repeat(73)))
        assertFalse(ValidationUtils.isValidPassword("\u20ac".repeat(25)))
    }
}

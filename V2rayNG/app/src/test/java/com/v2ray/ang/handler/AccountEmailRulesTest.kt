package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AccountEmailRulesTest {
    @Test fun emailAddressValidation() {
        assertTrue(AccountEmailRules.valid("owner@example.com"))
        assertTrue(AccountEmailRules.valid(" owner+barani@example.co.uk "))
        assertFalse(AccountEmailRules.valid(""))
        assertFalse(AccountEmailRules.valid("owner.example.com"))
        assertFalse(AccountEmailRules.valid("owner @example.com"))
        assertFalse(AccountEmailRules.valid("a".repeat(191) + "@example.com"))
    }

    @Test fun emailRecoveryFormRequiresSixDigitsAndMatchingValidPassword() {
        assertTrue(AccountEmailRules.resetReady("owner@example.com", "123456", "12345678", "12345678"))
        assertFalse(AccountEmailRules.resetReady("owner@example.com", "12345", "12345678", "12345678"))
        assertFalse(AccountEmailRules.resetReady("owner@example.com", "12345x", "12345678", "12345678"))
        assertFalse(AccountEmailRules.resetReady("bad", "123456", "12345678", "12345678"))
        assertFalse(AccountEmailRules.resetReady("owner@example.com", "123456", "12345678", "87654321"))
        assertFalse(AccountEmailRules.resetReady("owner@example.com", "123456", "a".repeat(73), "a".repeat(73)))
        assertTrue(AccountEmailRules.resetReady("owner@example.com", "۱۲۳۴۵۶", "12345678", "12345678"))
        assertTrue(AccountEmailRules.asciiDigits("۱۲۳۴۵۶") == "123456")
        assertTrue(AccountEmailRules.asciiDigits("12x345") == "12345")
    }
}

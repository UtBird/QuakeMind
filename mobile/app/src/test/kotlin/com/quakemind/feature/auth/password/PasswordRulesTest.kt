package com.quakemind.feature.auth.password

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PasswordRulesTest {
    @Test fun kurallar_sunucuyla_ayni() {
        assertEquals("Şu anki (geçici) şifreni yaz.", passwordProblem("", "yenisifre1", "yenisifre1"))
        assertEquals("Yeni şifre en az 8 karakter olmalı.", passwordProblem("gecici12", "kisa", "kisa"))
        assertEquals("Yeni şifre eskisiyle aynı olamaz.", passwordProblem("ayniSifre1", "ayniSifre1", "ayniSifre1"))
        assertEquals("Yeni şifre ile tekrarı aynı değil.", passwordProblem("gecici12", "yenisifre1", "yenisifre2"))
        assertNull(passwordProblem("gecici12", "yenisifre1", "yenisifre1"))
    }
}

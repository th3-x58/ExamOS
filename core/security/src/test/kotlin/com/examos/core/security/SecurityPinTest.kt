package com.examos.core.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityPinTest {

    @Test
    fun `PBKDF2 PIN hashing salts uniquely and verifies accurately`() {
        val h1 = PinHasher.hashPin("2468")
        val h2 = PinHasher.hashPin("2468")

        assertNotEquals(h1.saltBase64, h2.saltBase64)
        assertNotEquals(h1.hashBase64, h2.hashBase64)
        assertTrue(PinHasher.verifyPin("2468", h1.hashBase64, h1.saltBase64))
        assertTrue(PinHasher.verifyPin("2468", h2.hashBase64, h2.saltBase64))
        assertFalse(PinHasher.verifyPin("1357", h1.hashBase64, h1.saltBase64))
    }
}

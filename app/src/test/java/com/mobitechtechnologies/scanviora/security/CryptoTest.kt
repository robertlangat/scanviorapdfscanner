package com.mobitechtechnologies.scanviora.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoTest {
    @Test fun roundTripAndVerifier() {
        val salt = Crypto.newSalt()
        val key = Crypto.deriveKey("correct horse".toCharArray(), salt)
        val data = "Invoice 2026 – confidential".toByteArray()
        val enc = Crypto.encrypt(key, data)
        assertFalse(enc.copyOfRange(12, enc.size).contentEquals(data))
        assertEquals(String(data), String(Crypto.decrypt(key, enc)))
        val verifier = Crypto.makeVerifier(key)
        assertTrue(Crypto.checkVerifier(Crypto.deriveKey("correct horse".toCharArray(), salt), verifier))
        assertFalse(Crypto.checkVerifier(Crypto.deriveKey("wrong".toCharArray(), salt), verifier))
    }

    @Test fun tamperingIsDetected() {
        val key = Crypto.deriveKey("pw".toCharArray(), Crypto.newSalt())
        val enc = Crypto.encrypt(key, ByteArray(64) { it.toByte() })
        enc[enc.size - 1] = (enc[enc.size - 1].toInt() xor 1).toByte()
        assertTrue(runCatching { Crypto.decrypt(key, enc) }.isFailure)
    }
}

package com.booxsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

class CredentialCipherTest {

    private fun testCipher(): CredentialCipher {
        val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
        val key = keyGen.generateKey()
        return CredentialCipher { key }
    }

    @Test
    fun encryptsAndDecryptsRoundTripWithUniqueIvs() {
        val cipher = testCipher()
        val secret = "my-calibre-p@ssword-123!"

        val enc1 = cipher.encrypt(secret)
        val enc2 = cipher.encrypt(secret)

        assertTrue(cipher.isEncrypted(enc1))
        assertFalse(enc1.contains(secret))
        assertNotEquals("Each encryption must use a unique random IV", enc1, enc2)
        assertEquals(secret, cipher.decrypt(enc1))
        assertEquals(secret, cipher.decrypt(enc2))
    }

    @Test
    fun handlesEmptyStringAndLegacyPlaintext() {
        val cipher = testCipher()
        assertEquals("", cipher.encrypt(""))
        assertEquals("", cipher.decrypt(""))
        assertEquals("legacy-plain-pw", cipher.decrypt("legacy-plain-pw"))
    }

    @Test
    fun rejectsTamperedCiphertextSafely() {
        val cipher = testCipher()
        val encrypted = cipher.encrypt("super-secret")
        val tampered = encrypted.dropLast(2) + if (encrypted.endsWith("AA")) "BB" else "AA"

        assertEquals("", cipher.decrypt(tampered))
    }
}

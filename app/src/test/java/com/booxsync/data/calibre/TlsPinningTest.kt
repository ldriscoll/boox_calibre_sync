package com.booxsync.data.calibre

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.Principal
import java.security.PublicKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.X509TrustManager

class TlsPinningTest {

    @Test
    fun normalizesValidSha256FingerprintsAndRejectsInvalid() {
        val rawHex = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val expected = "A1:B2:C3:D4:E5:F6:07:18:29:3A:4B:5C:6D:7E:8F:90:A1:B2:C3:D4:E5:F6:07:18:29:3A:4B:5C:6D:7E:8F:90"
        assertEquals(expected, TlsPinning.normalizeFingerprint(rawHex))
        assertEquals(expected, TlsPinning.normalizeFingerprint(expected.lowercase()))
        assertEquals("", TlsPinning.normalizeFingerprint("not-a-valid-fingerprint"))
        assertEquals("", TlsPinning.normalizeFingerprint(""))
    }

    @Test
    fun pinnedTrustManagerAcceptsExactPinAndRejectsOtherUntrustedCerts() {
        val certA = fakeCert("cert-a-bytes".toByteArray())
        val certB = fakeCert("cert-b-bytes".toByteArray())
        val pinA = TlsPinning.sha256Fingerprint(certA)

        val rejectingDelegate = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Untrusted self-signed cert")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val manager = PinnedX509TrustManager(delegate = rejectingDelegate, pinnedSha256 = pinA)

        // Exact pinned certificate is accepted
        manager.checkServerTrusted(arrayOf(certA), "RSA")

        // Any other untrusted certificate is strictly rejected
        var rejected = false
        try {
            manager.checkServerTrusted(arrayOf(certB), "RSA")
        } catch (_: CertificateException) {
            rejected = true
        }
        assertTrue("Non-matching untrusted cert must be rejected", rejected)
    }

    @Test
    fun constantTimeEqualsDistinguishesFingerprints() {
        val a = TlsPinning.sha256Fingerprint(fakeCert("one".toByteArray()))
        val b = TlsPinning.sha256Fingerprint(fakeCert("two".toByteArray()))
        assertTrue(TlsPinning.constantTimeEquals(a, a))
        assertFalse(TlsPinning.constantTimeEquals(a, b))
    }

    private fun fakeCert(encodedBytes: ByteArray): X509Certificate = object : X509Certificate() {
        override fun getEncoded(): ByteArray = encodedBytes
        override fun verify(key: PublicKey?) = Unit
        override fun verify(key: PublicKey?, sigProvider: String?) = Unit
        override fun toString(): String = "FakeCert"
        override fun getPublicKey(): PublicKey = throw UnsupportedOperationException()
        override fun hasUnsupportedCriticalExtension(): Boolean = false
        override fun getCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getNonCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getExtensionValue(oid: String?): ByteArray? = null
        override fun checkValidity() = Unit
        override fun checkValidity(date: Date?) = Unit
        override fun getVersion(): Int = 3
        override fun getSerialNumber(): BigInteger = BigInteger.ONE
        @Deprecated("Deprecated in Java")
        override fun getIssuerDN(): Principal = throw UnsupportedOperationException()
        @Deprecated("Deprecated in Java")
        override fun getSubjectDN(): Principal = throw UnsupportedOperationException()
        override fun getNotBefore(): Date = Date(0)
        override fun getNotAfter(): Date = Date(Long.MAX_VALUE)
        override fun getTBSCertificate(): ByteArray = encodedBytes
        override fun getSignature(): ByteArray = ByteArray(0)
        override fun getSigAlgName(): String = "SHA256withRSA"
        override fun getSigAlgOID(): String = "1.2.840.113549.1.1.11"
        override fun getSigAlgParams(): ByteArray? = null
        override fun getIssuerUniqueID(): BooleanArray? = null
        override fun getSubjectUniqueID(): BooleanArray? = null
        override fun getKeyUsage(): BooleanArray? = null
        override fun getBasicConstraints(): Int = -1
    }
}

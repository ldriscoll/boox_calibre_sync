package com.booxsync.data.calibre

import okhttp3.OkHttpClient
import okhttp3.internal.tls.OkHostnameVerifier
import java.net.InetSocketAddress
import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class ServerCertificateInfo(
    val host: String,
    val port: Int,
    val sha256Fingerprint: String,
    val subject: String,
    val issuer: String,
    val validFrom: String,
    val validUntil: String,
    val subjectAltNames: List<String>
)

/**
 * Trust-On-First-Use (TOFU) SHA-256 certificate pinning for self-signed HTTPS Calibre servers.
 *
 * Rather than disabling TLS verification globally, only a specific server leaf certificate
 * explicitly approved by the user (matched by constant-time SHA-256 fingerprint) is accepted.
 */
object TlsPinning {

    fun normalizeFingerprint(raw: String): String {
        val hexOnly = raw.trim().replace(":", "").replace(" ", "").uppercase(Locale.US)
        if (hexOnly.length != 64 || !hexOnly.all { it in '0'..'9' || it in 'A'..'F' }) {
            return ""
        }
        return hexOnly.chunked(2).joinToString(":")
    }

    fun sha256Fingerprint(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    internal fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    fun systemDefaultTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    fun applyPinnedCertificate(builder: OkHttpClient.Builder, rawPinnedSha256: String): OkHttpClient.Builder {
        val normalizedPin = normalizeFingerprint(rawPinnedSha256)
        if (normalizedPin.isEmpty()) return builder

        val trustManager = PinnedX509TrustManager(
            delegate = systemDefaultTrustManager(),
            pinnedSha256 = normalizedPin
        )
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
        val hostnameVerifier = PinnedHostnameVerifier(pinnedSha256 = normalizedPin)

        return builder
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(hostnameVerifier)
    }

    /**
     * Performs a raw TLS handshake solely to read and return the peer server's leaf certificate
     * metadata so the user can inspect and decide whether to pin its SHA-256 fingerprint.
     */
    fun inspectServerCertificate(serverUrl: String, timeoutMs: Int = 10_000): ServerCertificateInfo {
        val normalized = CalibreApiClient.normalizeServerUrl(serverUrl)
        val uri = URI(normalized)
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "Certificate inspection only applies to https:// URLs."
        }
        val host = uri.host ?: throw IllegalArgumentException("Invalid server URL: $serverUrl")
        val port = if (uri.port > 0) uri.port else 443

        var capturedCert: X509Certificate? = null
        val capturingTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                capturedCert = chain?.firstOrNull()
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(capturingTrustManager), SecureRandom())
        }

        val socket = sslContext.socketFactory.createSocket() as SSLSocket
        socket.use { s ->
            s.soTimeout = timeoutMs
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.startHandshake()
            if (capturedCert == null) {
                capturedCert = s.session.peerCertificates.firstOrNull() as? X509Certificate
            }
        }

        val cert = capturedCert
            ?: throw CertificateException("Server did not present an X.509 TLS certificate.")

        return describeCertificate(host, port, cert)
    }

    fun describeCertificate(host: String, port: Int, cert: X509Certificate): ServerCertificateInfo {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sans = runCatching {
            cert.subjectAlternativeNames?.mapNotNull { entry ->
                if (entry.size >= 2) entry[1]?.toString() else null
            }.orEmpty()
        }.getOrDefault(emptyList())

        return ServerCertificateInfo(
            host = host,
            port = port,
            sha256Fingerprint = sha256Fingerprint(cert),
            subject = cert.subjectX500Principal?.name ?: "Unknown",
            issuer = cert.issuerX500Principal?.name ?: "Unknown",
            validFrom = dateFormat.format(cert.notBefore),
            validUntil = dateFormat.format(cert.notAfter),
            subjectAltNames = sans
        )
    }
}

class PinnedX509TrustManager(
    private val delegate: X509TrustManager,
    private val pinnedSha256: String
) : X509TrustManager {

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        delegate.checkClientTrusted(chain, authType)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) {
            throw CertificateException("Empty server certificate chain")
        }
        try {
            delegate.checkServerTrusted(chain, authType)
        } catch (systemFailure: CertificateException) {
            val leafFingerprint = TlsPinning.sha256Fingerprint(chain[0])
            if (!TlsPinning.constantTimeEquals(leafFingerprint, pinnedSha256)) {
                throw CertificateException(
                    "Untrusted server certificate (SHA-256: $leafFingerprint does not match pinned certificate).",
                    systemFailure
                )
            }
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
}

class PinnedHostnameVerifier(
    private val pinnedSha256: String,
    private val defaultVerifier: HostnameVerifier = OkHostnameVerifier
) : HostnameVerifier {

    override fun verify(hostname: String, session: SSLSession): Boolean {
        if (defaultVerifier.verify(hostname, session)) return true
        val leafCert = runCatching {
            session.peerCertificates.firstOrNull() as? X509Certificate
        }.getOrNull() ?: return false
        val leafFingerprint = TlsPinning.sha256Fingerprint(leafCert)
        return TlsPinning.constantTimeEquals(leafFingerprint, pinnedSha256)
    }
}

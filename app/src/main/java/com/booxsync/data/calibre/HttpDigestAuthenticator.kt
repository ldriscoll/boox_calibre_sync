package com.booxsync.data.calibre

import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

/**
 * OkHttp Authenticator supporting both HTTP Digest (Calibre Content Server default)
 * and HTTP Basic authentication.
 */
class HttpDigestAuthenticator(
    private val username: String,
    private val password: String,
    private val cnonceGenerator: () -> String = defaultCnonceGenerator
) : Authenticator {

    private val nonceCounter = AtomicInteger(0)

    override fun authenticate(route: Route?, response: Response): Request? {
        if (username.isBlank()) return null
        if (responseCount(response) >= 2) return null

        val challenges = response.headers("WWW-Authenticate")
        val digestHeader = challenges.firstOrNull { it.trimStart().startsWith("Digest ", ignoreCase = true) }
        if (digestHeader != null) {
            val authHeader = buildDigestHeader(
                challengeHeader = digestHeader,
                method = response.request.method,
                uri = requestUriPath(response.request),
                username = username,
                password = password,
                nc = nonceCounter.incrementAndGet(),
                cnonce = cnonceGenerator()
            ) ?: return null

            return response.request.newBuilder()
                .header("Authorization", authHeader)
                .build()
        }

        val basicHeader = challenges.firstOrNull { it.trimStart().startsWith("Basic", ignoreCase = true) }
        if (basicHeader != null) {
            val credential = Credentials.basic(username, password, Charsets.UTF_8)
            if (credential == response.request.header("Authorization")) return null
            return response.request.newBuilder()
                .header("Authorization", credential)
                .build()
        }

        return null
    }

    private fun requestUriPath(request: Request): String {
        val url = request.url
        val path = url.encodedPath
        val query = url.encodedQuery
        return if (query.isNullOrEmpty()) path else "$path?$query"
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }

    companion object {
        private val secureRandom = SecureRandom()

        val defaultCnonceGenerator: () -> String = {
            val bytes = ByteArray(16)
            secureRandom.nextBytes(bytes)
            bytes.joinToString("") { "%02x".format(it) }
        }

        private val paramRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|([^,\s]+))""")

        fun parseChallengeParams(challengeHeader: String): Map<String, String> {
            val body = challengeHeader.trimStart().removePrefix("Digest").removePrefix("digest").trim()
            val params = LinkedHashMap<String, String>()
            for (match in paramRegex.findAll(body)) {
                val key = match.groupValues[1].lowercase()
                val value = if (match.groups[2] != null) match.groupValues[2] else match.groupValues[3]
                params[key] = value
            }
            return params
        }

        fun buildDigestHeader(
            challengeHeader: String,
            method: String,
            uri: String,
            username: String,
            password: String,
            nc: Int,
            cnonce: String
        ): String? {
            val params = parseChallengeParams(challengeHeader)
            val realm = params["realm"] ?: return null
            val nonce = params["nonce"] ?: return null
            val opaque = params["opaque"]
            val algorithmRaw = params["algorithm"] ?: "MD5"
            val qopRaw = params["qop"]

            val isSess = algorithmRaw.endsWith("-sess", ignoreCase = true)
            val digestAlgo = when {
                algorithmRaw.startsWith("SHA-256", ignoreCase = true) -> "SHA-256"
                algorithmRaw.startsWith("SHA-512-256", ignoreCase = true) -> "SHA-512/256"
                else -> "MD5"
            }

            val qopOptions = qopRaw?.split(",")?.map { it.trim().lowercase() }.orEmpty()
            val selectedQop = when {
                "auth" in qopOptions -> "auth"
                else -> null
            }

            var ha1 = hashHex(digestAlgo, "$username:$realm:$password")
            if (isSess) {
                ha1 = hashHex(digestAlgo, "$ha1:$nonce:$cnonce")
            }

            val ha2 = hashHex(digestAlgo, "$method:$uri")
            val ncHex = "%08x".format(nc)

            val responseHash = if (selectedQop != null) {
                hashHex(digestAlgo, "$ha1:$nonce:$ncHex:$cnonce:$selectedQop:$ha2")
            } else {
                hashHex(digestAlgo, "$ha1:$nonce:$ha2")
            }

            return buildString {
                append("Digest ")
                append("username=\"${escapeQuotes(username)}\", ")
                append("realm=\"${escapeQuotes(realm)}\", ")
                append("nonce=\"${escapeQuotes(nonce)}\", ")
                append("uri=\"${escapeQuotes(uri)}\", ")
                if (selectedQop != null) {
                    append("qop=$selectedQop, ")
                    append("nc=$ncHex, ")
                    append("cnonce=\"${escapeQuotes(cnonce)}\", ")
                }
                append("algorithm=$algorithmRaw, ")
                append("response=\"$responseHash\"")
                if (!opaque.isNullOrEmpty()) {
                    append(", opaque=\"${escapeQuotes(opaque)}\"")
                }
            }
        }

        internal fun hashHex(algorithm: String, input: String): String {
            val digest = MessageDigest.getInstance(algorithm)
                .digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun escapeQuotes(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}

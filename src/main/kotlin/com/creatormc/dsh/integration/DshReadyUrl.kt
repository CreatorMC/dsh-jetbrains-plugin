package com.creatormc.dsh.integration

import java.net.URI
import java.util.Locale

/** A DSH Web startup URL, including its per-process authentication token. */
class DshReadyUrl private constructor(val uri: URI) {
    companion object {
        private val authorityPattern = Regex("(?i)(localhost|127\\.0\\.0\\.1|\\[::1\\]):([0-9]+)")
        private val tokenPattern = Regex("[A-Za-z0-9._~-]+")

        fun parse(value: String): DshReadyUrl {
            val uri = URI(value.trim())
            require(uri.isAbsolute && !uri.isOpaque) { "Ready URL must be absolute" }
            require(uri.scheme?.lowercase(Locale.ROOT) in setOf("http", "https")) {
                "Ready URL must use HTTP or HTTPS"
            }
            require(uri.rawUserInfo == null) { "Ready URL must not contain credentials" }
            require(uri.rawFragment == null) { "Ready URL must not contain a fragment" }
            require(uri.rawPath.isNullOrEmpty() || uri.rawPath == "/") { "Unexpected path in DSH ready URL" }
            require(uri.rawQuery?.contains('%') != true) { "Encoded authentication tokens are not accepted" }
            val authority = uri.rawAuthority
            val match = authority?.let(authorityPattern::matchEntire)
                ?: throw IllegalArgumentException("Ready URL must use an explicit loopback host and port")
            val port = match.groupValues[2].toIntOrNull()
            require(port != null && port in 1..65535) { "Ready URL has an invalid port" }
            val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
            require(host in setOf("localhost", "127.0.0.1", "::1")) { "Ready URL must be loopback-only" }

            val query = uri.rawQuery ?: throw IllegalArgumentException("Ready URL is missing its authentication token")
            require(!query.contains('&') && query.startsWith("token=") && tokenPattern.matches(query.substringAfter("token="))) {
                "Ready URL must contain exactly one non-empty token parameter"
            }
            return DshReadyUrl(uri)
        }
    }
}

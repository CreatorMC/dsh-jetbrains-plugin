package com.creatormc.dsh.integration

import java.net.URI
import java.util.Locale

/**
 * 已校验的本地 Harness 界面端点。
 * 仅接受 HTTP(S) URI，主机须是明确允许的回环地址，端口可省略。
 * 此类型不查询 DNS，也不发起连接。
 * 未来的传输层仍须验证实际连接的对端，并控制代理和重定向。
 */
class DshEndpoint private constructor(val uri: URI) {
    companion object {
        private val authorityPattern = Regex("(?i)(localhost|127\\.0\\.0\\.1|\\[::1\\])(?::([0-9]+))?")
        private val dotSegment = Regex("(?i)(?:^|/)(?:%2e|\\.){1,2}(?:/|$)")
        private val encodedSeparator = Regex("(?i)%(?:2f|5c)")

        /** 校验配置中的端点，供后续的协调器使用。 */
        fun from(uri: URI): DshEndpoint {
            require(uri.isAbsolute && !uri.isOpaque) { "Endpoint must be an absolute hierarchical URI" }
            require(uri.scheme?.lowercase(Locale.ROOT) in setOf("http", "https")) {
                "Endpoint scheme must be http or https"
            }
            require(uri.rawUserInfo == null) { "Endpoint must not contain credentials" }
            require(uri.rawQuery == null) { "Endpoint must not contain a query" }
            require(uri.rawFragment == null) { "Endpoint must not contain a fragment" }

            val authority = uri.rawAuthority
            val authorityMatch = authority?.let(authorityPattern::matchEntire)
                ?: throw IllegalArgumentException("Endpoint authority must be a canonical loopback host with an optional port")
            val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
            require(host in setOf("localhost", "127.0.0.1", "::1")) {
                "Endpoint host must be localhost, 127.0.0.1, or [::1]"
            }

            val portText = authorityMatch.groups[2]?.value
            if (portText != null) {
                require(portText == "0" || !portText.startsWith('0')) { "Endpoint port must use canonical decimal notation" }
                val port = portText.toIntOrNull()
                require(port != null && port in 1..65535) { "Endpoint port must be between 1 and 65535" }
            }

            val rawPath = uri.rawPath.orEmpty()
            require(rawPath.none { it.code < 0x20 || it.code == 0x7f }) { "Endpoint path must not contain control characters" }
            require('\\' !in rawPath) { "Endpoint path must not contain backslashes" }
            require(uri.normalize().rawPath == rawPath) { "Endpoint path must not contain dot segments" }
            require(!dotSegment.containsMatchIn(rawPath)) { "Endpoint path must not contain encoded dot segments" }
            require(!encodedSeparator.containsMatchIn(rawPath)) { "Endpoint path must not contain encoded path separators" }
            require(!Regex("(?i)%25").containsMatchIn(rawPath)) { "Endpoint path must not contain encoded percent signs" }

            return DshEndpoint(uri)
        }
    }
}

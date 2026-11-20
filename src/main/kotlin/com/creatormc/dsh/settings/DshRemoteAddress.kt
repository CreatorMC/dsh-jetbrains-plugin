package com.creatormc.dsh.settings

import java.net.URI
import java.net.URISyntaxException

/** A remote browser entry URL, preserving the raw mount path and any private query/fragment. */
internal class DshRemoteAddress private constructor(
    val uri: URI,
    val publicAddress: String,
    val privateSuffix: String?,
) {
    companion object {
        fun parse(text: String): DshRemoteAddress? {
            val address = text.trim()
            val uri = try {
                URI(address).parseServerAuthority()
            } catch (_: URISyntaxException) {
                // The exception includes the original URL, which may contain a launch token.
                return null
            }

            val scheme = uri.scheme
            if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) return null
            if (uri.host.isNullOrEmpty() || uri.rawUserInfo != null) return null

            // URI already rejects malformed and overflowing ports, but treats an empty explicit port as omitted.
            if (uri.rawAuthority.endsWith(':') || (uri.port != -1 && uri.port !in 1..65535)) return null

            val suffixStart = address.indexOfAny(charArrayOf('?', '#'))
            if (suffixStart < 0) return DshRemoteAddress(uri, address, null)
            return DshRemoteAddress(uri, address.substring(0, suffixStart), address.substring(suffixStart))
        }
    }
}

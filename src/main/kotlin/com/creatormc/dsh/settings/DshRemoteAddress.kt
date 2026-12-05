package com.creatormc.dsh.settings

import java.net.URI
import java.net.URISyntaxException

/** 浏览器访问远程服务的入口 URL，原样保留挂载路径、查询串和片段；后两者视为私密信息。 */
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
                // 不传出此异常：其中包含原始 URL，可能泄露启动令牌。
                return null
            }

            val scheme = uri.scheme
            if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) return null
            if (uri.host.isNullOrEmpty() || uri.rawUserInfo != null) return null

            // URI 会拒绝格式错误或数值溢出的端口，但会把冒号后留空的端口视为未指定。
            if (uri.rawAuthority.endsWith(':') || (uri.port != -1 && uri.port !in 1..65535)) return null

            val suffixStart = address.indexOfAny(charArrayOf('?', '#'))
            if (suffixStart < 0) return DshRemoteAddress(uri, address, null)
            return DshRemoteAddress(uri, address.substring(0, suffixStart), address.substring(suffixStart))
        }
    }
}

package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import java.net.URI
import javax.swing.JComponent

internal sealed interface BrowserLoadResult {
    data object Loaded : BrowserLoadResult
    data object Unavailable : BrowserLoadResult
    data object NetworkError : BrowserLoadResult
    data class HttpError(val statusCode: Int) : BrowserLoadResult
}

/** 为内嵌浏览器提供最小接口，调用方不依赖 JCEF。 */
internal interface BrowserSurface : Disposable {
    val component: JComponent
    val supportsDraftInsertion: Boolean get() = false

    /** 每个视图只发起一次初始导航。结果回调在 EDT 上最多执行一次，视图释放后不再回调。 */
    fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)? = null)

    /** 尝试将纯文本插入草稿，不报告插入结果。 */
    fun tryInsertDraftText(text: String) = Unit
}

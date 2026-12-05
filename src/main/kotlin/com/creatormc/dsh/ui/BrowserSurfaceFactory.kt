package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable

/** 创建浏览器视图；浏览器不可用时，改用原生 Swing 组件显示提示。 */
internal fun interface BrowserSurfaceFactory {
    fun create(parentDisposable: Disposable): BrowserSurface
}

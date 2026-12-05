package com.creatormc.dsh.ui

/** 尝试插入后按设置复制到剪贴板，不依赖浏览器的插入结果。 */
internal class ReferenceClipboardCopy(
    private val isEnabled: () -> Boolean,
    private val writeText: (String) -> Unit,
) {
    fun copyIfEnabled(text: String) {
        if (!isEnabled()) return
        try {
            writeText(text)
        } catch (_: Exception) {
            // 系统剪贴板可能正被占用或不可用。
        } catch (_: LinkageError) {
            // IDE 运行时可能不支持剪贴板。
        }
    }
}

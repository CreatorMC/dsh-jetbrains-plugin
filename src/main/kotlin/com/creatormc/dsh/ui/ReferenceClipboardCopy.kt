package com.creatormc.dsh.ui

/** Optional post-action, independent of the browser's insertion result. */
internal class ReferenceClipboardCopy(
    private val isEnabled: () -> Boolean,
    private val writeText: (String) -> Unit,
) {
    fun copyIfEnabled(text: String) {
        if (!isEnabled()) return
        try {
            writeText(text)
        } catch (_: Exception) {
            // The system clipboard may be busy or unavailable.
        } catch (_: LinkageError) {
            // Clipboard support may be absent from the IDE runtime.
        }
    }
}

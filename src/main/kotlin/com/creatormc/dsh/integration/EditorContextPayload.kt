package com.creatormc.dsh.integration

/**
 * IDE-independent context that a future editor action can explicitly send to DSH.
 *
 * Offsets use the JVM/IntelliJ UTF-16 string-index convention; line numbers are one-based
 * and inclusive. This model deliberately contains no IntelliJ or browser types so transport
 * can evolve independently of the embedded UI implementation.
 */
data class EditorContextPayload(
    val content: String,
    val source: Source,
    val projectRelativePath: String? = null,
    val languageId: String? = null,
    val startOffset: Int? = null,
    val endOffset: Int? = null,
    val startLine: Int? = null,
    val endLine: Int? = null,
) {
    enum class Source {
        SELECTION,
        FILE,
    }

    init {
        require((startOffset == null) == (endOffset == null)) {
            "startOffset and endOffset must either both be set or both be null"
        }
        require(startOffset == null || startOffset >= 0) { "startOffset must not be negative" }
        require(endOffset == null || endOffset >= 0) { "endOffset must not be negative" }
        require(endOffset == null || endOffset <= content.length) { "endOffset must not exceed content length" }
        require(startOffset == null || endOffset!! >= startOffset) {
            "endOffset must not be before startOffset"
        }
        require((startLine == null) == (endLine == null)) {
            "startLine and endLine must either both be set or both be null"
        }
        require(startLine == null || startLine >= 1) { "line numbers must be one-based and positive" }
        require(endLine == null || endLine!! >= startLine!!) {
            "endLine must not be before startLine"
        }
        require(source != Source.FILE || !projectRelativePath.isNullOrBlank()) {
            "A file context must include its project-relative path"
        }
        projectRelativePath?.let { path ->
            require(!path.startsWith('/') && !path.startsWith('\\')) {
                "projectRelativePath must be relative"
            }
            require(!Regex("^[A-Za-z]:").containsMatchIn(path)) {
                "projectRelativePath must not contain a drive prefix"
            }
            require('\\' !in path) { "projectRelativePath must use forward slashes" }
            require(path.split('/').none { it.isEmpty() || it == "." || it == ".." }) {
                "projectRelativePath must be normalized without empty, dot, or traversal segments"
            }
            require(path.none { it.code < 0x20 || it.code == 0x7f }) {
                "projectRelativePath must not contain control characters"
            }
        }
    }
}

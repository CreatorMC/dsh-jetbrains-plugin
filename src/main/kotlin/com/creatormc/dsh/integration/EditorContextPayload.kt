package com.creatormc.dsh.integration

/**
 * 独立于 IDE 的编辑器上下文，供未来的编辑器操作显式发送给 DSH。
 *
 * 偏移量遵循 JVM 和 IntelliJ 的字符串索引约定，以 UTF-16 码元计数。
 * 行号从 1 开始，范围包含首尾两行。
 * 模型不依赖 IntelliJ 或浏览器类型，因此传输层可以独立于内嵌界面演进。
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

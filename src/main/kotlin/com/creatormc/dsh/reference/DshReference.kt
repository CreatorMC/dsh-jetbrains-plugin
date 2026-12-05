package com.creatormc.dsh.reference

/** 通过路径引用项目工作区中的文件或目录，不保留源码文本。 */
internal data class DshReference(
    val path: String,
    val kind: Kind,
    val lines: LineRange? = null,
) {
    enum class Kind { FILE, DIRECTORY }
}

/** 行号从 1 开始，范围包含首尾两行。 */
internal data class LineRange(val start: Int, val endInclusive: Int = start) {
    init {
        require(start > 0 && endInclusive >= start)
    }
}

/** 只格式化符合当前 DSH 版本 `@file` 语法的路径。 */
internal object DshReferenceFormatter {
    private val forbidden = Regex("[\\u0000-\\u001f\\u007f-\\u009f\\\"]")

    fun format(reference: DshReference): String? {
        val rawPath = reference.path.replace('\\', '/')
        if (rawPath.isEmpty() || rawPath.startsWith('/') || forbidden.containsMatchIn(rawPath)) return null
        if (rawPath == ".") {
            if (reference.kind != DshReference.Kind.DIRECTORY) return null
        } else if (rawPath.split('/').any { it == ".." || it == "." || it.isEmpty() }) {
            return null
        }
        if (reference.kind == DshReference.Kind.DIRECTORY && reference.lines != null) return null

        val path = when {
            reference.kind == DshReference.Kind.DIRECTORY && rawPath == "." -> "./"
            reference.kind == DshReference.Kind.DIRECTORY -> "$rawPath/"
            else -> rawPath
        }
        val quoted = path.any(Char::isWhitespace)
        val mention = if (quoted) "@\"$path\"" else "@$path"
        val rangeHint = reference.lines?.let { lines ->
            " (lines ${lines.start}-${lines.endInclusive})"
        }.orEmpty()
        return "$mention$rangeHint "
    }
}

/** 将编辑器中的非空选区换算为逻辑行范围，行号从 1 开始，含首尾两行。 */
internal fun selectedLineRange(textLength: Int, lineAtOffset: (Int) -> Int, start: Int, end: Int): LineRange? {
    if (start < 0 || end <= start || end > textLength) return null
    val firstLine = lineAtOffset(start) + 1
    val lastLine = lineAtOffset(end - 1) + 1
    if (firstLine <= 0 || lastLine < firstLine) return null
    return LineRange(firstLine, lastLine)
}

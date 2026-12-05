package com.creatormc.dsh.settings

/** 只保留进程输出的最后若干字符，便于排查启动初期的故障。 */
internal class DshProcessOutputTail(private val maxCharacters: Int = DEFAULT_MAX_CHARACTERS) {
    private val contents = StringBuilder()

    init {
        require(maxCharacters > 0) { "maxCharacters must be positive" }
    }

    @Synchronized
    fun append(text: String) {
        if (text.isEmpty()) return
        contents.append(text)
        if (contents.length > maxCharacters) {
            contents.delete(0, contents.length - maxCharacters)
        }
    }

    @Synchronized
    fun snapshot(): String = contents.toString()

    companion object {
        const val DEFAULT_MAX_CHARACTERS = 12_000
    }
}

internal object DshProcessDiagnostics {
    private val ansiEscape = Regex("\\u001B\\[[0-?]*[ -/]*[@-~]")
    private val tokenParameter = Regex("(?i)([?&]token=)[^&\\s\\\"'<>]+")

    fun exitMessage(exitCode: Int, rawOutput: String): String {
        val output = cleanOutput(rawOutput).ifEmpty { DshBundle.message("process.error.no.output") }
        return DshBundle.message(
            "process.error.exit",
            exitCode,
            DshProcessOutputTail.DEFAULT_MAX_CHARACTERS,
            output,
        )
    }

    /** JLabel 支持 Swing 的轻量 HTML，可在工具窗口中分行显示诊断信息。 */
    fun exitHtmlMessage(exitCode: Int, rawOutput: String): String {
        val output = cleanOutput(rawOutput).ifEmpty { DshBundle.message("process.error.no.output") }
        val escapedOutput = output
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
            .replace("\n", "<br>")
        return DshBundle.message(
            "process.error.exit.html",
            exitCode,
            DshProcessOutputTail.DEFAULT_MAX_CHARACTERS,
            escapedOutput,
        )
    }

    private fun cleanOutput(rawOutput: String): String = tokenParameter.replace(
        ansiEscape.replace(rawOutput.replace("\r\n", "\n").replace('\r', '\n'), ""),
    ) { match -> "${match.groupValues[1]}<redacted>" }.trim()
}

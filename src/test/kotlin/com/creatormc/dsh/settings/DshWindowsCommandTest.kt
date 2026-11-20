package com.creatormc.dsh.settings

import com.intellij.execution.configurations.GeneralCommandLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** Exercise the actual IntelliJ command launcher, not just its displayed command line. */
class DshWindowsCommandTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun launchesBatchScriptWhosePathContainsSpaces() {
        val directory = temporaryFolder.newFolder("Harness test tools")
        val script = directory.toPath().resolve("dsh test.cmd")
        Files.writeString(script, "@echo off\r\necho DSH-COMMAND-OK:%1:%2:%3:%4\r\n")
        val state = DshSettingsState().also { it.dshExecutablePath = script.toString() }
        val commandLine = GeneralCommandLine("cmd.exe")
            .withParameters(DshSettingsValidator.commandInterpreterArguments(state))
            .withWorkDirectory(directory)
            .withRedirectErrorStream(true)
        val process = commandLine.createProcess()
        assertTrue("Timed out waiting for cmd.exe", process.waitFor(10, TimeUnit.SECONDS))
        val output = process.inputStream.bufferedReader(Charset.defaultCharset()).readText()
        assertEquals("Command output: $output", 0, process.exitValue())
        assertTrue("Command output: $output", output.contains("DSH-COMMAND-OK:web:--port:0:--no-open"))
    }
}

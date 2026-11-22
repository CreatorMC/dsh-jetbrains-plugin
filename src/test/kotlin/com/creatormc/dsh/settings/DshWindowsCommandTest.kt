package com.creatormc.dsh.settings

import com.intellij.openapi.util.SystemInfoRt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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
        assumeTrue(SystemInfoRt.isWindows)
        val directory = temporaryFolder.newFolder("Harness test tools")
        val script = directory.toPath().resolve("dsh test.cmd")
        Files.writeString(script, "@echo off\r\necho DSH-COMMAND-OK:%1:%2:%3:%4\r\nset DSH_HOME 2>nul\r\nexit /b 0\r\n")
        val state = DshSettingsState(dshExecutablePath = script.toString())
        val output = runScript(state, directory.path)
        assertTrue("Command output: $output", "DSH-COMMAND-OK:web:--port:0:--no-open" in output)
        assertEquals(System.getenv("DSH_HOME").orEmpty(), reportedHome(output))

        val customHome = directory.resolve("custom home")
        val withOverride = runScript(state.copy(dshHome = customHome.path), directory.path)
        assertEquals(customHome.path, reportedHome(withOverride))
    }

    private fun reportedHome(output: List<String>): String =
        output.singleOrNull { it.startsWith("DSH_HOME=", ignoreCase = true) }?.substringAfter('=').orEmpty()

    private fun runScript(state: DshSettingsState, projectPath: String): List<String> {
        val process = localDshCommandLine(state, projectPath).createProcess()
        try {
            assertTrue("Timed out waiting for cmd.exe", process.waitFor(10, TimeUnit.SECONDS))
            val output = process.inputStream.bufferedReader(Charset.defaultCharset()).use { it.readLines() }
            assertEquals("Command output: $output", 0, process.exitValue())
            return output
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
}

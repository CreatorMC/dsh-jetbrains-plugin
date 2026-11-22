package com.creatormc.dsh.settings

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.util.SystemInfoRt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class DshLocalCommandTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun windowsUsesCmdAndPreservesTheInheritedHomeWhenSettingsAreBlank() {
        val state = DshSettingsState(dshExecutablePath = "C:\\Tools With Spaces\\dsh.cmd", dshHome = "  ")
        val project = temporaryFolder.root
        val command = localDshCommandLine(state, project.path, isWindows = true)

        assertEquals("cmd.exe", command.exePath)
        assertEquals(listOf("/d", "/s", "/c", "call", state.dshExecutablePath, "web", "--port", "0", "--no-open"), command.parametersList.list)
        assertEquals(project, command.workDirectory)
        assertEquals(GeneralCommandLine.ParentEnvironmentType.SYSTEM, command.parentEnvironmentType)
        assertTrue(command.environment.isEmpty())
        assertEquals(System.getenv("DSH_HOME"), command.effectiveEnvironment["DSH_HOME"])
    }

    @Test
    fun posixUsesTheConfiguredExecutableDirectlyAndPassesAnExplicitHome() {
        val project = temporaryFolder.root
        val home = File(project, "my DSH home")
        val state = DshSettingsState(dshExecutablePath = "tools/dsh launcher", port = "42123", dshHome = home.path)
        val command = localDshCommandLine(state, project.path, isWindows = false)

        assertEquals(File(project, state.dshExecutablePath).absolutePath, command.exePath)
        assertEquals(listOf("web", "--port", "42123", "--no-open"), command.parametersList.list)
        assertEquals(project, command.workDirectory)
        assertEquals(home.path, command.effectiveEnvironment["DSH_HOME"])
        assertEquals(mapOf("DSH_HOME" to home.path), command.environment)
    }

    @Test
    fun launchesPosixScriptWhosePathContainsSpaces() {
        assumeTrue(SystemInfoRt.isMac || SystemInfoRt.isLinux)
        val directory = temporaryFolder.newFolder("Harness test tools")
        val script = directory.toPath().resolve("dsh test")
        val home = directory.resolve("test DSH data")
        Files.writeString(script, "#!/bin/sh\nprintf '%s\\n' \"\$@\" \"\$DSH_HOME\"\n")
        assertTrue(script.toFile().setExecutable(true))
        val state = DshSettingsState(dshExecutablePath = script.toString(), dshHome = home.path)
        val command = localDshCommandLine(state, projectBasePath = null)
        assertEquals(directory, command.workDirectory)

        val process = command.createProcess()
        try {
            assertTrue("Timed out waiting for the DSH test script", process.waitFor(10, TimeUnit.SECONDS))
            val output = process.inputStream.bufferedReader().use { it.readLines() }
            assertEquals("Command output: $output", 0, process.exitValue())
            assertEquals(listOf("web", "--port", "0", "--no-open", home.path), output)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
}

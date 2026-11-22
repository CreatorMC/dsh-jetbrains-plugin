package com.creatormc.dsh.settings

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.util.SystemInfoRt
import java.io.File

internal fun localDshCommandLine(
    settings: DshSettingsState,
    projectBasePath: String?,
    isWindows: Boolean = SystemInfoRt.isWindows,
): GeneralCommandLine {
    val executable = settings.dshExecutablePath.trim()
    val script = File(executable)
    val projectDirectory = projectBasePath?.takeIf { it.isNotBlank() }
    val commandLine = if (isWindows) {
        GeneralCommandLine("cmd.exe", "/d", "/s", "/c", "call", executable)
    } else {
        // Resolve a relative file path against the project, but allow bare commands on PATH.
        val program = if ('/' in executable && !script.isAbsolute) {
            File(projectDirectory, executable).absolutePath
        } else executable
        GeneralCommandLine(program)
    }
    return commandLine
        .withParameters("web", "--port", DshSettingsValidator.portArgument(settings.port), "--no-open")
        .withWorkDirectory(projectDirectory ?: script.absoluteFile.parent)
        .withEnvironment(DshSettingsValidator.commandEnvironment(settings))
        .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.SYSTEM)
        .withRedirectErrorStream(true)
}

package com.creatormc.dsh.settings

import com.intellij.openapi.util.SystemInfoRt
import java.io.File
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

object DshSettingsValidator {
    fun validate(state: DshSettingsState, checkHomeDirectory: Boolean = true): String? {
        val portText = state.port.trim()
        if (portText.isNotEmpty()) {
            val port = portText.toIntOrNull()
            if (port == null || port !in 1..65535) {
                return DshBundle.message("settings.error.port")
            }
        }

        if (state.dshHome.isBlank()) return null
        val home = try {
            resolveDshHome(state.dshHome)
        } catch (_: InvalidPathException) {
            return DshBundle.message("settings.error.home.path")
        }
        if (checkHomeDirectory && Files.exists(home) && !Files.isDirectory(home)) {
            return DshBundle.message("settings.error.home.directory")
        }
        return null
    }

    private fun currentUserHome(): String =
        System.getenv(if (SystemInfoRt.isWindows) "USERPROFILE" else "HOME")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("user.home")

    internal fun resolveDshHome(value: String, userHome: String = currentUserHome()): Path {
        val cleaned = value.trim()
        val expanded = when {
            cleaned == "~" -> userHome
            cleaned.startsWith("~/") || cleaned.startsWith("~\\") -> userHome + File.separator + cleaned.substring(2)
            else -> cleaned
                .replace("\$USER_HOME\$", userHome)
                .replace("%USERPROFILE%", userHome, ignoreCase = true)
                .replace("\$HOME", userHome)
        }
        return Path.of(expanded).toAbsolutePath().normalize()
    }

    fun portArgument(value: String): String = value.trim().ifEmpty { "0" }

    /** With no override, let DSH use the inherited variable or its own platform default. */
    internal fun commandEnvironment(state: DshSettingsState): Map<String, String> =
        if (state.dshHome.isBlank()) emptyMap() else mapOf("DSH_HOME" to resolveDshHome(state.dshHome).toString())
}

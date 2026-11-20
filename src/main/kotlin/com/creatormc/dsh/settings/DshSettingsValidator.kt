package com.creatormc.dsh.settings

import java.io.File

object DshSettingsValidator {
    fun validate(state: DshSettingsState): String? {
        val portText = state.port.trim()
        if (portText.isNotEmpty()) {
            val port = portText.toIntOrNull()
            if (port == null || port !in 1..65535) {
                return DshBundle.message("settings.error.port")
            }
        }

        val home = resolveDshHome(state.dshHome)
        if (home.isBlank()) return DshBundle.message("settings.error.home.empty")
        val homeFile = File(home)
        val homeIsWindowsDrivePath = Regex("^[A-Za-z]:[\\\\/].+").matches(home)
        if (homeFile.exists() && !homeFile.isDirectory) {
            return DshBundle.message("settings.error.home.directory")
        }
        if (homeFile.isAbsolute.not() && !homeIsWindowsDrivePath) {
            return DshBundle.message("settings.error.home.absolute")
        }
        return null
    }

    private fun currentUserHome(): String =
        if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            System.getenv("USERPROFILE")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
        } else {
            System.getProperty("user.home")
        }

    fun resolveDshHome(value: String, userHome: String = currentUserHome()): String {
        val cleaned = value.trim()
        val expanded = cleaned
            .replace("\$USER_HOME\$", userHome)
            .replace("%USERPROFILE%", userHome, ignoreCase = true)
            .replace("\$HOME", userHome)
        val normalizedInput = if (Regex("^[A-Za-z]:[\\\\/].+").matches(expanded)) {
            expanded.replace('/', '\\')
        } else expanded
        return File(normalizedInput).toPath().toAbsolutePath().normalize().toString()
    }

    fun portArgument(value: String): String = value.trim().ifEmpty { "0" }

    /** CLI arguments forwarded to the configured command script. */
    fun commandArguments(state: DshSettingsState): List<String> = listOf(
        "web",
        "--port",
        portArgument(state.port),
        "--no-open",
    )

    fun commandInterpreterArguments(state: DshSettingsState): List<String> = listOf(
        "/d", "/s", "/c", "call", state.dshExecutablePath.trim(),
    ) + commandArguments(state)

    fun commandEnvironment(state: DshSettingsState, userHome: String = currentUserHome()): Map<String, String> = mapOf(
        "DSH_HOME" to resolveDshHome(state.dshHome, userHome),
    )
}

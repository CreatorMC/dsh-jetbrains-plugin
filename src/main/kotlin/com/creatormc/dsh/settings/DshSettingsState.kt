package com.creatormc.dsh.settings

/** Serializable application-level preferences for the DSH tool window integration. */
class DshSettingsState {
    var dshExecutablePath: String = ""
    var port: String = ""
    var dshHome: String = DEFAULT_DSH_HOME
    var autoStartOnProjectOpen: Boolean = true

    fun copyState(): DshSettingsState = DshSettingsState().also {
        it.dshExecutablePath = dshExecutablePath
        it.port = port
        it.dshHome = dshHome
        it.autoStartOnProjectOpen = autoStartOnProjectOpen
    }

    companion object {
        const val LEGACY_DEFAULT_DSH_HOME = "\$USER_HOME\$/.dsh"

        // Show the actual directory passed to DSH instead of a placeholder in settings.
        val DEFAULT_DSH_HOME: String
            get() = DshSettingsValidator.resolveDshHome(LEGACY_DEFAULT_DSH_HOME)
    }
}

package com.creatormc.dsh.settings

enum class DshConnectionMode { LOCAL, REMOTE }

/** Serializable application-level preferences; the remote query/fragment belongs in Password Safe. */
data class DshSettingsState(
    var dshExecutablePath: String = "",
    var port: String = "",
    var dshHome: String = DEFAULT_DSH_HOME,
    var autoStartOnProjectOpen: Boolean = true,
    var connectionMode: DshConnectionMode = DshConnectionMode.LOCAL,
    var remoteAddress: String = "",
    var remoteAddressHasPrivateSuffix: Boolean = false,
    // Changes when a suffix is replaced, without exposing any information about the suffix.
    var remoteAddressCredentialId: String = "",
) {
    fun copyState(): DshSettingsState = copy()

    companion object {
        const val LEGACY_DEFAULT_DSH_HOME = "\$USER_HOME\$/.dsh"

        // Show the actual directory passed to DSH instead of a placeholder in settings.
        val DEFAULT_DSH_HOME: String
            get() = DshSettingsValidator.resolveDshHome(LEGACY_DEFAULT_DSH_HOME)
    }
}

package com.creatormc.dsh.settings

enum class DshConnectionMode { LOCAL, REMOTE }

/** Serializable application-level preferences; the remote query/fragment belongs in Password Safe. */
data class DshSettingsState(
    var dshExecutablePath: String = "",
    var port: String = "",
    var dshHome: String = "", // Empty means inherit DSH_HOME and let DSH resolve its default.
    var autoStartOnProjectOpen: Boolean = true,
    var connectionMode: DshConnectionMode = DshConnectionMode.LOCAL,
    var remoteAddress: String = "",
    var remoteAddressHasPrivateSuffix: Boolean = false,
    // Changes when a suffix is replaced, without exposing any information about the suffix.
    var remoteAddressCredentialId: String = "",
    var copyReferenceToClipboard: Boolean = false,
) {
    fun copyState(): DshSettingsState = copy()

    companion object {
        internal const val LEGACY_DEFAULT_DSH_HOME = "\$USER_HOME\$/.dsh"
    }
}

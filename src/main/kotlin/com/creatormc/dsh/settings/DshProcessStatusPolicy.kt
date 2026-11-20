package com.creatormc.dsh.settings

/** Pure mapping used by startup and test code to decide if configuration is required. */
internal object DshProcessStatusPolicy {
    fun statusForSettings(settings: DshSettingsState): DshProjectProcessService.Status? = when {
        settings.dshExecutablePath.isBlank() -> DshProjectProcessService.Status.NeedsConfiguration
        !settings.autoStartOnProjectOpen -> DshProjectProcessService.Status.Disabled
        else -> null
    }
}

package com.creatormc.dsh.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

@State(name = "DeepSeekHarnessSettings", storages = [Storage("deepSeekHarness.xml")])
class DshSettingsService : PersistentStateComponent<DshSettingsState> {
    @Volatile private var state = DshSettingsState()

    @Synchronized
    override fun getState(): DshSettingsState = state.copyState()

    @Synchronized
    override fun loadState(state: DshSettingsState) {
        this.state = state.copyState().also {
            if (it.dshHome == DshSettingsState.LEGACY_DEFAULT_DSH_HOME) {
                it.dshHome = DshSettingsState.DEFAULT_DSH_HOME
            }
        }
    }

    @Synchronized
    fun settings(): DshSettingsState = state.copyState()

    @Synchronized
    fun update(transform: (DshSettingsState) -> Unit) {
        val updated = state.copyState()
        transform(updated)
        state = updated
    }

    companion object {
        fun getInstance(): DshSettingsService =
            ApplicationManager.getApplication().getService(DshSettingsService::class.java)
    }
}

package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.settings.DshConnectionMode
import javax.swing.JButton
import javax.swing.JLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MissingSettingsPanelTest {
    @Test
    fun panelShowsPromptAndButtonInvokesSettingsAction() {
        var opened = false
        val panel = MissingSettingsPanel.create(DshConnectionMode.LOCAL) { opened = true }
        val content = panel.components.single() as javax.swing.JPanel
        val labels = content.components.filterIsInstance<JLabel>()
        val button = content.components.filterIsInstance<JButton>().single()

        assertEquals(2, labels.size)
        assertTrue(labels.all { it.text.isNotBlank() })
        assertTrue(button.text.isNotBlank())
        assertTrue(!opened)

        button.doClick()

        assertTrue(opened)
    }

    @Test
    fun remoteModePromptsForTheWebAddress() {
        val panel = MissingSettingsPanel.create(DshConnectionMode.REMOTE) {}
        val content = panel.components.single() as javax.swing.JPanel
        assertEquals(DshBundle.message("toolwindow.status.missing.remote.description"),
            content.components.filterIsInstance<JLabel>()[1].text)
    }
}

package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.settings.DshConnectionMode
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.util.ui.JBUI
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.SwingConstants

/** Centered call to action when the selected mode requires configuration. */
internal object MissingSettingsPanel {
    fun create(mode: DshConnectionMode, onOpenSettings: () -> Unit): JBPanel<*> {
        val description = when (mode) {
            DshConnectionMode.LOCAL -> DshBundle.message("toolwindow.status.missing.description")
            DshConnectionMode.REMOTE -> DshBundle.message("toolwindow.status.missing.remote.description")
        }
        val content = JBPanel<JBPanel<*>>().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)

            add(JBLabel(DshBundle.message("toolwindow.status.missing.title"), SwingConstants.CENTER).apply {
                alignmentX = JComponent.CENTER_ALIGNMENT
            })
            add(Box.createVerticalStrut(JBUI.scale(8)))
            add(JBLabel(description, SwingConstants.CENTER).apply {
                alignmentX = JComponent.CENTER_ALIGNMENT
            })
            add(Box.createVerticalStrut(JBUI.scale(16)))
            add(JButton(DshBundle.message("toolwindow.status.missing.button")).apply {
                alignmentX = JComponent.CENTER_ALIGNMENT
                addActionListener { onOpenSettings() }
            })
        }
        return JBPanel<JBPanel<*>>(GridBagLayout()).apply {
            add(content, GridBagConstraints().apply {
                weightx = 1.0
                weighty = 1.0
                anchor = GridBagConstraints.CENTER
                insets = JBUI.insets(16)
            })
        }
    }
}

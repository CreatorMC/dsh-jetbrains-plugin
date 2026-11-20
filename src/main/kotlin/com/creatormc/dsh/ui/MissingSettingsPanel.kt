package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingConstants

/** Centered call to action shown when the required launcher path is not configured. */
internal object MissingSettingsPanel {
    fun create(onOpenSettings: () -> Unit): JPanel {
        val content = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)

            add(JLabel(DshBundle.message("toolwindow.status.missing.title"), SwingConstants.CENTER).apply {
                alignmentX = JLabel.CENTER_ALIGNMENT
            })
            add(Box.createVerticalStrut(8))
            add(JLabel(DshBundle.message("toolwindow.status.missing.description"), SwingConstants.CENTER).apply {
                alignmentX = JLabel.CENTER_ALIGNMENT
            })
            add(Box.createVerticalStrut(16))
            add(JButton(DshBundle.message("toolwindow.status.missing.button")).apply {
                alignmentX = JButton.CENTER_ALIGNMENT
                addActionListener { onOpenSettings() }
            })
        }
        return JPanel(GridBagLayout()).apply {
            add(content, GridBagConstraints().apply {
                gridx = 0
                gridy = 0
                weightx = 1.0
                weighty = 1.0
                anchor = GridBagConstraints.CENTER
                fill = GridBagConstraints.NONE
                insets = Insets(16, 16, 16, 16)
            })
        }
    }
}

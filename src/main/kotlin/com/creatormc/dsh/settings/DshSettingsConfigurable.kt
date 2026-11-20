package com.creatormc.dsh.settings

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.JComponent
import javax.swing.JPanel

class DshSettingsConfigurable : Configurable {
    private val executableField = TextFieldWithBrowseButton()
    private val portField = JBTextField()
    private val homeField = TextFieldWithBrowseButton()
    private val autoStartCheckBox = JBCheckBox()
    private var component: JPanel? = null

    override fun getDisplayName(): String = DshBundle.message("settings.name")

    override fun createComponent(): JComponent {
        autoStartCheckBox.text = DshBundle.message("settings.auto.start")
        executableField.toolTipText = DshBundle.message("settings.executable.tooltip")
        executableField.addBrowseFolderListener(
            DshBundle.message("settings.executable.chooser.title"),
            DshBundle.message("settings.executable.chooser.description"),
            null,
            FileChooserDescriptorFactory.createSingleFileDescriptor().withTitle(DshBundle.message("settings.executable.chooser.title")),
        )

        portField.emptyText.text = DshBundle.message("settings.port.empty")
        portField.columns = 12

        homeField.toolTipText = DshBundle.message("settings.home.tooltip", DshSettingsState.DEFAULT_DSH_HOME)
        homeField.addBrowseFolderListener(
            DshBundle.message("settings.home.chooser.title"),
            DshBundle.message("settings.home.chooser.description"),
            null,
            FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle(DshBundle.message("settings.home.chooser.title")),
        )

        val form = FormBuilder.createFormBuilder()
            .addLabeledComponent(DshBundle.message("settings.executable.label"), executableField, 1, false)
            .addLabeledComponent(DshBundle.message("settings.port.label"), portField, 1, false)
            .addLabeledComponent(DshBundle.message("settings.home.label"), homeField, 1, false)
            .addComponent(autoStartCheckBox)
            .panel
        form.preferredSize = Dimension(660, form.preferredSize.height)
        component = JPanel(BorderLayout()).also { it.add(form, BorderLayout.NORTH) }
        reset()
        return component!!
    }

    override fun isModified(): Boolean {
        val saved = DshSettingsService.getInstance().settings()
        return executableField.text != saved.dshExecutablePath ||
            portField.text != saved.port ||
            homeField.text != saved.dshHome ||
            autoStartCheckBox.isSelected != saved.autoStartOnProjectOpen
    }

    override fun apply() {
        DshSettingsService.getInstance().loadState(readForm())
        DshProjectProcessService.restartForOpenProjects()
    }

    override fun reset() {
        val state = DshSettingsService.getInstance().settings()
        executableField.text = state.dshExecutablePath
        portField.text = state.port
        homeField.text = state.dshHome
        autoStartCheckBox.isSelected = state.autoStartOnProjectOpen
    }

    override fun disposeUIResources() {
        component = null
    }

    private fun readForm() = DshSettingsState().also {
        it.dshExecutablePath = executableField.text.trim()
        it.port = portField.text.trim()
        it.dshHome = homeField.text.trim().ifEmpty { DshSettingsState.DEFAULT_DSH_HOME }
        it.autoStartOnProjectOpen = autoStartCheckBox.isSelected
    }
}

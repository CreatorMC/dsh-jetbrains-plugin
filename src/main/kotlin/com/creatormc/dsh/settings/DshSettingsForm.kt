package com.creatormc.dsh.settings

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.AnimatedIcon
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBRadioButton
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import javax.swing.JButton

/** 表单展示设置草稿和会话状态，不负责启动进程或打开浏览器。 */
internal class DshSettingsForm(
    project: Project,
    private val canRun: Boolean,
    onAction: (DshConnectionMode) -> Unit,
) {
    private val local = JBRadioButton(DshBundle.message("settings.mode.local"))
    private val remote = JBRadioButton(DshBundle.message("settings.mode.remote"))
    private val executable = TextFieldWithBrowseButton(JBTextField()).apply {
        toolTipText = DshBundle.message("settings.executable.tooltip")
        addBrowseFolderListener(project, FileChooserDescriptorFactory.singleFile()
            .withTitle(DshBundle.message("settings.executable.chooser.title"))
            .withDescription(DshBundle.message("settings.executable.chooser.description")))
    }
    private val port = JBTextField(12).apply {
        emptyText.text = DshBundle.message("settings.port.empty")
    }
    private val home = TextFieldWithBrowseButton(JBTextField().apply {
        emptyText.text = DshBundle.message("settings.home.empty")
        toolTipText = DshBundle.message("settings.home.tooltip")
    }).apply {
        addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFolderDescriptor()
            .withTitle(DshBundle.message("settings.home.chooser.title"))
            .withDescription(DshBundle.message("settings.home.chooser.description")))
    }
    private val remoteAddress = JBTextField(36).apply {
        emptyText.text = DshBundle.message("settings.remote.address.empty")
        toolTipText = DshBundle.message("settings.remote.address.tooltip")
    }
    private val privateAddressHint = JBLabel(DshBundle.message("settings.remote.saved.private"))
        .setAllowAutoWrapping(true)
    private val autoStart = JBCheckBox(DshBundle.message("settings.auto.start"))
    private val copyReference = JBCheckBox(DshBundle.message("settings.reference.clipboard"))
    private val localAction = JButton().apply { addActionListener { onAction(DshConnectionMode.LOCAL) } }
    private val remoteAction = JButton().apply { addActionListener { onAction(DshConnectionMode.REMOTE) } }
    private val localError = errorLabel()
    private val remoteError = errorLabel()
    private var savedRemoteText = ""
    private var status: DshSessionStatus = DshSessionStatus.Idle

    val panel = panel {
        buttonsGroup(indent = false) {
            group(DshBundle.message("settings.section.local")) {
                row { cell(local) }
                row(DshBundle.message("settings.executable.label")) { cell(executable).align(AlignX.FILL).resizableColumn() }
                row(DshBundle.message("settings.port.label")) { cell(port).align(AlignX.FILL).resizableColumn() }
                row(DshBundle.message("settings.home.label")) { cell(home).align(AlignX.FILL).resizableColumn() }
                row { cell(localAction); cell(localError).align(AlignX.FILL).resizableColumn() }
            }
            group(DshBundle.message("settings.section.remote")) {
                row { cell(remote) }
                row(DshBundle.message("settings.remote.address.label")) {
                    cell(remoteAddress).align(AlignX.FILL).resizableColumn()
                }
                row { cell(privateAddressHint).align(AlignX.FILL).resizableColumn() }
                row { cell(remoteAction); cell(remoteError).align(AlignX.FILL).resizableColumn() }
            }
        }
        group(DshBundle.message("settings.section.general")) {
            row { cell(autoStart) }
            row { cell(copyReference) }
        }
    }

    init {
        local.addItemListener { updateControls() }
        remote.addItemListener { updateControls() }
    }

    fun reset(settings: DshSettingsState) {
        executable.text = settings.dshExecutablePath
        port.text = settings.port
        home.text = settings.dshHome
        savedRemoteText = settings.remoteAddress
        remoteAddress.text = savedRemoteText
        privateAddressHint.isVisible = settings.remoteAddressHasPrivateSuffix
        autoStart.isSelected = settings.autoStartOnProjectOpen
        copyReference.isSelected = settings.copyReferenceToClipboard
        local.isSelected = settings.connectionMode == DshConnectionMode.LOCAL
        remote.isSelected = settings.connectionMode == DshConnectionMode.REMOTE
        render(status)
    }

    fun readSettings(saved: DshSettingsState): DshSettingsState = saved.copyState().apply {
        dshExecutablePath = executable.text.trim()
        port = this@DshSettingsForm.port.text.trim()
        // 旧默认占位符仅用于迁移；若用户手动填写它，则改用等价路径，以免重新加载时被清空。
        dshHome = home.text.trim().let { if (it == DshSettingsState.LEGACY_DEFAULT_DSH_HOME) "~/.dsh" else it }
        connectionMode = selectedMode()
        autoStartOnProjectOpen = autoStart.isSelected
        copyReferenceToClipboard = copyReference.isSelected
    }

    /** 返回 null 表示地址未修改；即使其他设置有变，也沿用已保存的地址和凭据。 */
    fun editedRemoteText(): String? = remoteAddress.text.trim().takeUnless { it == savedRemoteText }

    fun render(value: DshSessionStatus) {
        status = value
        localError.text = ""
        remoteError.text = ""
        when (value) {
            is DshSessionStatus.Failed -> showError(value.mode, if (value.mode == DshConnectionMode.LOCAL) {
                DshBundle.message("settings.error.local.details")
            } else value.message)
            DshSessionStatus.LocalStopFailed -> showError(DshConnectionMode.LOCAL, DshBundle.message("process.error.stop.timeout"))
            else -> Unit
        }
        updateControls()
    }

    fun showError(mode: DshConnectionMode, message: String) {
        val label = if (mode == DshConnectionMode.LOCAL) localError else remoteError
        label.text = message
    }

    private fun selectedMode(): DshConnectionMode = if (remote.isSelected) DshConnectionMode.REMOTE else DshConnectionMode.LOCAL

    private fun updateControls() {
        val selected = selectedMode()
        val isLocal = selected == DshConnectionMode.LOCAL
        executable.isEnabled = isLocal
        port.isEnabled = isLocal
        home.isEnabled = isLocal
        remoteAddress.isEnabled = !isLocal
        privateAddressHint.isEnabled = !isLocal
        setAction(localAction, DshConnectionMode.LOCAL, selected)
        setAction(remoteAction, DshConnectionMode.REMOTE, selected)
    }

    private fun setAction(button: JButton, mode: DshConnectionMode, selected: DshConnectionMode) {
        val presentation = status.actionPresentation(mode, selected)
        button.text = DshBundle.message(presentation.textKey)
        button.isEnabled = canRun && presentation.enabled
        button.icon = if (presentation.busy) AnimatedIcon.Default.INSTANCE else null
        button.toolTipText = if (canRun) null else DshBundle.message("settings.error.no.project")
    }

    private companion object {
        fun errorLabel() = JBLabel().apply {
            foreground = JBColor.RED
            setAllowAutoWrapping(true)
        }
    }
}

internal fun DshSessionStatus.activeMode(): DshConnectionMode? = when (this) {
    is DshSessionStatus.Starting -> mode
    is DshSessionStatus.OpeningRemote -> DshConnectionMode.REMOTE
    is DshSessionStatus.Ready -> mode
    DshSessionStatus.StoppingLocal, DshSessionStatus.LocalStopFailed -> DshConnectionMode.LOCAL
    else -> null
}

internal data class DshActionPresentation(val textKey: String, val busy: Boolean, val enabled: Boolean)

internal fun DshSessionStatus.actionPresentation(mode: DshConnectionMode, selected: DshConnectionMode): DshActionPresentation {
    val active = activeMode() == mode
    val stopping = active && this == DshSessionStatus.StoppingLocal
    val busy = active && (stopping || this is DshSessionStatus.Starting || this is DshSessionStatus.OpeningRemote)
    val text = when {
        stopping -> "settings.action.stopping"
        busy && mode == DshConnectionMode.LOCAL -> "settings.action.starting"
        busy -> "settings.action.connecting"
        active && mode == DshConnectionMode.LOCAL -> "settings.action.stop"
        active -> "settings.action.disconnect"
        mode == DshConnectionMode.LOCAL -> "settings.action.start"
        else -> "settings.action.connect"
    }
    return DshActionPresentation(text, busy, !stopping && (mode == selected || active))
}

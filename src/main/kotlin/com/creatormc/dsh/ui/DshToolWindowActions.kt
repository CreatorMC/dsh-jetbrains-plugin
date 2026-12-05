package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.settings.DshProjectSessionService
import com.creatormc.dsh.settings.DshSessionStatus
import com.creatormc.dsh.settings.DshSettingsConfigurable
import com.intellij.icons.AllIcons
import com.intellij.ide.ActivityTracker
import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.openapi.project.Project
import java.net.URI
import javax.swing.Icon

internal class DshToolWindowActions(
    sessionStatus: (Project) -> DshSessionStatus? = { project ->
        project.getServiceIfCreated(DshProjectSessionService::class.java)?.controller?.status
    },
    openBrowser: (Project, URI) -> Unit = ::openDshInBrowser,
    openSettings: (Project) -> Unit = ::openDshSettings,
) {
    private val browser = PinnableAction(
        DshBundle.message("toolwindow.action.openBrowser"), AllIcons.General.Web, "com.creatormc.dsh.title.pinBrowser",
        available = { sessionStatus(it).browserUri() != null },
    ) { project ->
        // 菜单打开后会话可能已停止或切换，点击时要重新获取入口 URI。
        sessionStatus(project).browserUri()?.let { openBrowser(project, it) }
    }
    private val settings = PinnableAction(
        DshBundle.message("toolwindow.action.openSettings"), AllIcons.General.Settings, "com.creatormc.dsh.title.pinSettings",
        perform = openSettings,
    )

    val titleActions: List<AnAction> = listOf(browser, settings)
    val gearActions = DefaultActionGroup(titleActions).apply {
        val buttonsMenu = DefaultActionGroup(DshBundle.message("toolwindow.action.titleBarButtons"), true)
        buttonsMenu.add(browser.pinToggle)
        buttonsMenu.add(settings.pinToggle)
        add(buttonsMenu)
    }
}

private class PinnableAction(
    text: String,
    icon: Icon,
    private val pinKey: String,
    private val available: (Project) -> Boolean = { true },
    private val perform: (Project) -> Unit,
) : DumbAwareAction(text, null, icon) {
    private val pinned get() = PropertiesComponent.getInstance().getBoolean(pinKey)

    val pinToggle = object : DumbAwareToggleAction(text) {
        override fun getActionUpdateThread() = ActionUpdateThread.BGT
        override fun isSelected(e: AnActionEvent) = pinned
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            PropertiesComponent.getInstance().setValue(pinKey, state, false)
            ActivityTracker.getInstance().inc() // 刷新所有已打开项目的标题栏。
        }
    }

    // 会话控制器只能在 EDT 上访问。update() 不执行 I/O，也不创建服务。
    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        e.presentation.isVisible = e.place != ActionPlaces.TOOLWINDOW_TITLE || pinned
        e.presentation.isEnabled = e.project?.takeUnless { it.isDisposed }?.let(available) == true
    }

    override fun actionPerformed(e: AnActionEvent) {
        e.project?.takeUnless { it.isDisposed }?.let(perform)
    }
}

private fun DshSessionStatus?.browserUri(): URI? = when (this) {
    is DshSessionStatus.OpeningRemote -> uri
    is DshSessionStatus.Ready -> uri
    else -> null
}

internal fun openDshSettings(project: Project) {
    ShowSettingsUtil.getInstance().showSettingsDialog(project, DshSettingsConfigurable::class.java)
}

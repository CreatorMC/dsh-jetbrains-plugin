package com.creatormc.dsh.settings

import com.intellij.testFramework.LightPlatformTestCase
import com.intellij.ui.components.JBCheckBox
import com.intellij.util.ui.UIUtil
import com.intellij.util.xmlb.XmlSerializer
import org.jdom.Element

class ReferenceClipboardSettingsTest : LightPlatformTestCase() {
    fun testCopyPreferenceIsOffInOldSettingsAndPersistsOnlyAfterApply() {
        val settings = DshSettingsService.getInstance()
        val original = settings.settings()
        val configurable = DshSettingsConfigurable(project)
        try {
            val legacyXml = Element("DeepSeekHarnessSettings")
                .addContent(Element("option").setAttribute("name", "connectionMode").setAttribute("value", "REMOTE"))
            settings.loadState(XmlSerializer.deserialize(legacyXml, DshSettingsState::class.java))
            val checkbox = UIUtil.uiTraverser(configurable.createComponent()).filter(JBCheckBox::class.java)
                .single { it.text == DshBundle.message("settings.reference.clipboard") }
            assertFalse(checkbox.isSelected)
            assertTrue(checkbox.isEnabled)
            assertFalse(configurable.isModified)

            checkbox.isSelected = true
            assertTrue(configurable.isModified)
            assertFalse(settings.settings().copyReferenceToClipboard)
            configurable.apply()
            assertFalse(configurable.isModified)
            val xml = XmlSerializer.serialize(settings.settings())
            assertTrue(XmlSerializer.deserialize(xml, DshSettingsState::class.java).copyReferenceToClipboard)

            checkbox.isSelected = false
            configurable.reset()
            assertTrue(checkbox.isSelected)
            checkbox.isSelected = false
            configurable.apply()
            assertFalse(settings.settings().copyReferenceToClipboard)
        } finally {
            configurable.disposeUIResources()
            settings.loadState(original)
        }
    }
}

package com.creatormc.dsh.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.ResourceBundle

class DshBundleTest {
    @Test
    fun providesEnglishAndSimplifiedChineseTranslationsAndEnglishFallback() {
        assertEquals("DSH command path:", messageIn(Locale.US, "settings.executable.label"))
        assertEquals("DSH 命令路径：", messageIn(Locale.SIMPLIFIED_CHINESE, "settings.executable.label"))
        assertTrue(messageIn(Locale.JAPANESE, "settings.executable.label").contains("DSH command path"))
    }

    private fun messageIn(locale: Locale, key: String): String {
        val englishFallback = ResourceBundle.getBundle("messages.MyMessageBundle", Locale.ENGLISH)
        val bundle = ResourceBundle.getBundle(
            "messages.MyMessageBundle",
            locale,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT),
        )
        return bundle.getString(key).ifBlank { englishFallback.getString(key) }
    }
}

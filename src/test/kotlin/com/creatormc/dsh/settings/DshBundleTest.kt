package com.creatormc.dsh.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.Properties
import java.util.ResourceBundle

class DshBundleTest {
    @Test
    fun providesEnglishAndSimplifiedChineseTranslationsAndEnglishFallback() {
        assertEquals("DSH command path:", messageIn(Locale.US, "settings.executable.label"))
        assertEquals("DSH 命令路径：", messageIn(Locale.SIMPLIFIED_CHINESE, "settings.executable.label"))
        assertTrue(messageIn(Locale.JAPANESE, "settings.executable.label").contains("DSH command path"))
    }

    @Test
    fun referenceActionsHaveLocalizedNames() {
        assertEquals("添加文件引用至 DSH 草稿", messageIn(Locale.SIMPLIFIED_CHINESE, "reference.action.file"))
        assertEquals("添加所在文件夹引用至 DSH 草稿", messageIn(Locale.SIMPLIFIED_CHINESE, "reference.action.containingFolder"))
        assertEquals("添加所选文件夹引用至 DSH 草稿", messageIn(Locale.SIMPLIFIED_CHINESE, "reference.action.folder"))
        assertEquals("添加代码片段引用至 DSH 草稿", messageIn(Locale.SIMPLIFIED_CHINESE, "reference.action.snippet"))
    }

    @Test
    fun allMessageKeysHaveEnglishAndChineseValues() {
        val english = properties("messages/MyMessageBundle.properties")
        val chinese = properties("messages/MyMessageBundle_zh.properties")
        assertEquals(english.stringPropertyNames(), chinese.stringPropertyNames())
        assertTrue(english.stringPropertyNames().all { english.getProperty(it).isNotBlank() && chinese.getProperty(it).isNotBlank() })
    }

    private fun properties(path: String) = Properties().apply {
        requireNotNull(DshBundleTest::class.java.classLoader.getResourceAsStream(path))
            .bufferedReader(Charsets.UTF_8).use { load(it) }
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

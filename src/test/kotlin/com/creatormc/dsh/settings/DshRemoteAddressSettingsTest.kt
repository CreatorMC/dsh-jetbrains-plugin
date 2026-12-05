package com.creatormc.dsh.settings

import com.intellij.util.xmlb.XmlSerializer
import org.jdom.Element
import org.jdom.output.XMLOutputter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DshRemoteAddressSettingsTest {
    @Test
    fun legacyXmlDefaultsToLocalAndMigratesTheOldHomePlaceholder() {
        val legacy = Element("DeepSeekHarnessSettings")
            .addContent(option("dshHome", DshSettingsState.LEGACY_DEFAULT_DSH_HOME))
            .addContent(option("autoStartOnProjectOpen", "false"))
        val service = DshSettingsService(FakeStore())
        service.loadState(XmlSerializer.deserialize(legacy, DshSettingsState::class.java))

        val state = service.settings()
        assertEquals(DshConnectionMode.LOCAL, state.connectionMode)
        assertEquals("", state.dshHome)
        assertEquals("", state.remoteAddress)
        assertFalse(state.autoStartOnProjectOpen)
        assertFalse(state.remoteAddressHasPrivateSuffix)
        assertEquals(state, state.copyState())
        assertNotSame(state, state.copyState())
    }

    @Test
    fun blankHomeStaysBlankAndPreviouslySavedPathsRemainExplicit() {
        val service = DshSettingsService(FakeStore())
        val options = Element("DeepSeekHarnessSettings")
        service.loadState(XmlSerializer.deserialize(options, DshSettingsState::class.java))
        assertEquals("", service.settings().dshHome)

        val oldPath = File(System.getProperty("user.home"), ".dsh").path
        options.addContent(option("dshHome", oldPath))
        service.loadState(XmlSerializer.deserialize(options, DshSettingsState::class.java))
        assertEquals(oldPath, service.settings().dshHome)

        service.update { it.dshHome = "   " }
        val reloaded = DshSettingsService(FakeStore())
        reloaded.loadState(XmlSerializer.deserialize(XmlSerializer.serialize(service.getState()), DshSettingsState::class.java))
        assertEquals("", reloaded.settings().dshHome)
    }

    @Test
    fun xmlPersistsOnlyThePublicAddressAndReloadRestoresTheExactSuffix() {
        val store = FakeStore()
        val service = DshSettingsService(store)
        val draft = service.settings().apply { connectionMode = DshConnectionMode.REMOTE }
        val address = parse("https://example.com/proxy%2Fmount/?token=private%2Bvalue&tab=chat#private%23route")
        service.saveRemoteAddress(draft, address)
        assertEquals(DshSettingsState(), service.settings())
        assertEquals(listOf(address.privateSuffix), store.entries.values.toList())
        service.loadState(draft)

        val xml = XmlSerializer.serialize(service.getState())
        val xmlText = XMLOutputter().outputString(xml)
        assertTrue(xmlText.contains(address.publicAddress))
        assertFalse(xmlText.contains("private%2Bvalue"))
        assertFalse(xmlText.contains("private%23route"))
        val restored = DshSettingsService(store)
        restored.loadState(XmlSerializer.deserialize(xml, DshSettingsState::class.java))
        assertEquals(draft, restored.settings())
        assertEquals(address.uri.toString(), restored.remoteAddressText(restored.settings()))

        store.entries.clear()
        assertNull(restored.remoteAddressText(restored.settings()))
        assertEquals(draft, restored.settings())
    }

    @Test
    fun unsafeLoadedUrlsAndCredentialIdsAreNeverRewrittenToXml() {
        val store = FakeStore()
        val service = DshSettingsService(store)
        service.loadState(DshSettingsState(remoteAddress = "https://example.com/ui/?token=private-xml-value%zz"))
        assertEquals("https://example.com/ui/", service.settings().remoteAddress)
        assertTrue(service.settings().remoteAddressHasPrivateSuffix)
        assertNull(service.remoteAddressText(service.settings()))
        assertFalse(XMLOutputter().outputString(XmlSerializer.serialize(service.getState())).contains("private-xml-value"))

        service.loadState(DshSettingsState(remoteAddress = "https://user:private-xml-value@example.com/#token"))
        assertEquals("", service.settings().remoteAddress)
        assertFalse(service.settings().remoteAddressHasPrivateSuffix)
        assertFalse(XMLOutputter().outputString(XmlSerializer.serialize(service.getState())).contains("private-xml-value"))

        service.loadState(DshSettingsState(
            remoteAddress = "https://example.com/ui/",
            remoteAddressHasPrivateSuffix = true,
            remoteAddressCredentialId = "private-xml-value",
        ))
        assertNull(service.remoteAddressText(service.settings()))
        assertFalse(XMLOutputter().outputString(XmlSerializer.serialize(service.getState())).contains("private-xml-value"))
        assertEquals(emptyList<String>(), store.readKeys)
    }

    @Test
    fun replacesSuffixWithNewCredentialIdAndClearsStoredSecret() {
        val store = FakeStore()
        val service = savedService(store)
        val original = service.settings()
        val draft = original.copyState()
        val same = parse("$PUBLIC?token=old-token")
        service.saveRemoteAddress(draft, same)
        assertEquals(original, draft)

        val replacement = parse("$PUBLIC#another%23route")
        service.saveRemoteAddress(draft, replacement)
        assertEquals(original.remoteAddress, draft.remoteAddress)
        assertNotEquals(original.remoteAddressCredentialId, draft.remoteAddressCredentialId)
        assertEquals(listOf(replacement.privateSuffix), store.entries.values.toList())
        service.loadState(draft)

        val reset = service.settings()
        service.saveRemoteAddress(reset, null)
        assertTrue(store.entries.isEmpty())
        assertEquals("", reset.remoteAddress)
        assertFalse(reset.remoteAddressHasPrivateSuffix)
        assertEquals("", reset.remoteAddressCredentialId)
        assertEquals(draft, service.settings())
    }

    @Test
    fun neverAttachesAStaleOrMalformedCredentialToAUrl() {
        val store = FakeStore()
        val service = savedService(store)
        val edited = service.settings().copy(remoteAddress = "https://other.example.com/ui/")
        assertNull(service.remoteAddressText(edited))

        val key = store.entries.keys.single()
        listOf("", "/extra/path", "?q=%zz", "#route ").forEach { corrupt ->
            store.entries[key] = corrupt
            assertNull(service.remoteAddressText(service.settings()))
        }
    }

    @Test
    fun unavailableOrFailedReplacementLeavesExistingAddressUntouchedAndDoesNotExposeSecret() {
        val store = FakeStore()
        val service = savedService(store)
        val original = service.settings()
        val draft = original.copyState()
        val replacement = parse("$PUBLIC?token=new-token")
        store.failReads = true
        assertNull(service.remoteAddressText(original))
        assertThrows(DshRemoteAddressStorageException::class.java) { service.saveRemoteAddress(draft, null) }
        assertEquals(original, draft)
        store.failReads = false

        store.ignoreNextWrite = true
        assertThrows(DshRemoteAddressStorageException::class.java) { service.saveRemoteAddress(draft, replacement) }
        assertEquals(original, draft)
        assertEquals(listOf("?token=old-token"), store.entries.values.toList())

        store.failAfterNextDeletion = true
        val failure = assertThrows(DshRemoteAddressStorageException::class.java) {
            service.saveRemoteAddress(draft, replacement)
        }
        assertNull(failure.cause)
        assertFalse(failure.toString().contains("old-token"))
        assertEquals(original, draft)
        assertEquals(original, service.settings())
        assertEquals("$PUBLIC?token=old-token", service.remoteAddressText(original))
        assertEquals(listOf("?token=old-token"), store.entries.values.toList())
    }

    @Test
    fun plainAddressDoesNotNeedPasswordSafeWhenThereIsNoPrivateSuffixToDelete() {
        val store = FakeStore().apply { failReads = true }
        val service = DshSettingsService(store)
        val draft = service.settings()
        service.saveRemoteAddress(draft, parse(PUBLIC))
        assertEquals(PUBLIC, service.remoteAddressText(draft))
        assertFalse(draft.remoteAddressHasPrivateSuffix)
        assertTrue(store.entries.isEmpty())
        assertTrue(store.readKeys.isEmpty())
    }

    private fun option(name: String, value: String) = Element("option").setAttribute("name", name).setAttribute("value", value)

    private fun savedService(store: FakeStore) = DshSettingsService(store).apply {
        val draft = settings().apply { connectionMode = DshConnectionMode.REMOTE }
        saveRemoteAddress(draft, parse("$PUBLIC?token=old-token"))
        loadState(draft)
    }

    private fun parse(text: String) = requireNotNull(DshRemoteAddress.parse(text))

    private class FakeStore : DshRemoteAddressSecretStore {
        val entries = mutableMapOf<String, String>()
        val readKeys = mutableListOf<String>()
        var failReads = false
        var ignoreNextWrite = false
        var failAfterNextDeletion = false

        override fun read(key: String): String? {
            readKeys += key
            check(!failReads) { "Provider unavailable" }
            return entries[key]
        }

        override fun write(key: String, privateSuffix: String?) {
            if (ignoreNextWrite) {
                ignoreNextWrite = false
                return
            }
            if (privateSuffix != null) {
                entries[key] = privateSuffix
            } else {
                val previous = entries.remove(key)
                if (failAfterNextDeletion) {
                    failAfterNextDeletion = false
                    error("Provider failed deleting $previous")
                }
            }
        }
    }

    companion object {
        private const val PUBLIC = "https://example.com/ui/"
    }
}

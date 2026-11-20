package com.creatormc.dsh.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.CancellationException

@State(name = "DeepSeekHarnessSettings", storages = [Storage("deepSeekHarness.xml")])
class DshSettingsService internal constructor(
    private val secretStore: DshRemoteAddressSecretStore,
) : PersistentStateComponent<DshSettingsState> {
    constructor() : this(DshPasswordSafeRemoteAddressStore)

    @Volatile private var state = DshSettingsState()

    @Synchronized
    override fun getState(): DshSettingsState = state.copyState()

    @Synchronized
    override fun loadState(state: DshSettingsState) {
        this.state = state.copyState().also {
            if (it.dshHome == DshSettingsState.LEGACY_DEFAULT_DSH_HOME) {
                it.dshHome = DshSettingsState.DEFAULT_DSH_HOME
            }
            it.sanitizeRemoteAddress()
        }
    }

    fun settings(): DshSettingsState = getState()

    @Synchronized
    fun update(transform: (DshSettingsState) -> Unit) {
        val updated = state.copyState()
        transform(updated)
        loadState(updated)
    }

    /** A required suffix is never silently dropped. Call off the EDT. */
    fun remoteAddressText(state: DshSettingsState): String? {
        val saved = state.copyState().apply { sanitizeRemoteAddress() }
        if (!saved.remoteAddressHasPrivateSuffix) return saved.remoteAddress
        val key = saved.credentialKey() ?: return null
        val suffix = try {
            secretStore.read(key)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        } ?: return null

        val restored = DshRemoteAddress.parse(saved.remoteAddress + suffix) ?: return null
        if (restored.publicAddress != saved.remoteAddress || restored.privateSuffix != suffix) return null
        return restored.uri.toString()
    }

    /** Updates the draft only after Password Safe succeeds. Call off the EDT, then commit the draft. */
    internal fun saveRemoteAddress(state: DshSettingsState, address: DshRemoteAddress?) {
        val previous = state.copyState().apply { sanitizeRemoteAddress() }
        val previousKey = previous.credentialKey()
        val publicAddress = address?.publicAddress.orEmpty()
        val suffix = address?.privateSuffix
        val credentialId = if (suffix == null) "" else UUID.randomUUID().toString()
        val key = if (suffix == null) null else credentialKey(credentialId, publicAddress)
        var previousSuffix: String? = null
        var writingNew = false
        var deletingPrevious = false
        try {
            previousSuffix = previousKey?.let(secretStore::read)
            if (suffix != null && suffix == previousSuffix && publicAddress == previous.remoteAddress) return

            if (key != null) {
                writingNew = true
                secretStore.write(key, suffix)
                check(secretStore.read(key) == suffix)
            }
            if (previousKey != null && previousSuffix != null) {
                deletingPrevious = true
                secretStore.write(previousKey, null)
                check(secretStore.read(previousKey) == null)
            }
        } catch (failure: Exception) {
            // A provider may have applied a write before reporting failure.
            if (deletingPrevious && previousKey != null) tryWrite(previousKey, previousSuffix)
            if (writingNew && key != null) tryWrite(key, null)
            if (failure is CancellationException) throw failure
            throw DshRemoteAddressStorageException()
        }

        state.remoteAddress = publicAddress
        state.remoteAddressHasPrivateSuffix = suffix != null
        state.remoteAddressCredentialId = credentialId
    }

    private fun tryWrite(key: String, suffix: String?) {
        try {
            secretStore.write(key, suffix)
        } catch (_: Exception) {
            // Best-effort rollback. The original failure is reported without the provider's data.
        }
    }

    private fun DshSettingsState.sanitizeRemoteAddress() {
        val suffixStart = remoteAddress.indexOfAny(charArrayOf('?', '#'))
        if (suffixStart >= 0) {
            // Never serialize a suffix supplied through XML or another caller of loadState/update.
            remoteAddress = remoteAddress.substring(0, suffixStart)
            remoteAddressHasPrivateSuffix = true
            remoteAddressCredentialId = ""
        }
        remoteAddress = DshRemoteAddress.parse(remoteAddress)?.publicAddress.orEmpty()
        if (remoteAddress.isEmpty()) remoteAddressHasPrivateSuffix = false
        if (!remoteAddressHasPrivateSuffix || !CREDENTIAL_ID.matches(remoteAddressCredentialId)) {
            remoteAddressCredentialId = ""
        }
    }

    private fun DshSettingsState.credentialKey(): String? =
        remoteAddressCredentialId.takeIf { remoteAddressHasPrivateSuffix && it.isNotEmpty() }
            ?.let { credentialKey(it, remoteAddress) }

    // Do not let a stale ID restore a suffix onto a different public address (e.g. edited XML).
    private fun credentialKey(id: String, publicAddress: String): String {
        val addressDigest = MessageDigest.getInstance("SHA-256").digest(publicAddress.toByteArray())
        return "$id/${HexFormat.of().formatHex(addressDigest)}"
    }

    companion object {
        private val CREDENTIAL_ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        fun getInstance(): DshSettingsService =
            ApplicationManager.getApplication().getService(DshSettingsService::class.java)
    }
}

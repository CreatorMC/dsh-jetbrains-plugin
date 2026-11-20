package com.creatormc.dsh.settings

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.generateServiceName
import com.intellij.ide.passwordSafe.PasswordSafe

/** A null read means absent; an unavailable credential store must fail instead. */
internal interface DshRemoteAddressSecretStore {
    fun read(key: String): String?
    fun write(key: String, privateSuffix: String?)
}

internal object DshPasswordSafeRemoteAddressStore : DshRemoteAddressSecretStore {
    override fun read(key: String): String? {
        val safe = PasswordSafe.instance
        val credentials = safe.get(attributes(key))
        // The IDE may switch to memory-only after initializing an unavailable provider.
        check(!safe.isMemoryOnly)
        if (credentials == null) return null
        // Some providers return credentials without a password if locked or access is denied.
        return checkNotNull(credentials.getPasswordAsString())
    }

    override fun write(key: String, privateSuffix: String?) {
        val safe = PasswordSafe.instance
        check(!safe.isMemoryOnly)
        safe.setPassword(attributes(key), privateSuffix)
        check(!safe.isMemoryOnly)
    }

    private fun attributes(key: String): CredentialAttributes = CredentialAttributes(
        generateServiceName("com.creatormc.DSHJetbrainsPlugin", "remote-address/$key"),
        "remote-address",
    )
}

/** Intentionally does not retain the provider exception, which may contain sensitive input. */
internal class DshRemoteAddressStorageException : IllegalStateException("Unable to update the private DSH address in Password Safe")

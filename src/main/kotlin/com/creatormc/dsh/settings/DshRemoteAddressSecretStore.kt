package com.creatormc.dsh.settings

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.generateServiceName
import com.intellij.ide.passwordSafe.PasswordSafe

/** 返回 null 仅表示凭据不存在；凭据库不可用时必须抛出异常。 */
internal interface DshRemoteAddressSecretStore {
    fun read(key: String): String?
    fun write(key: String, privateSuffix: String?)
}

internal object DshPasswordSafeRemoteAddressStore : DshRemoteAddressSecretStore {
    override fun read(key: String): String? {
        val safe = PasswordSafe.instance
        val credentials = safe.get(attributes(key))
        // 若凭据库不可用，IDE 可能在尝试初始化后切换到仅内存模式。
        check(!safe.isMemoryOnly)
        if (credentials == null) return null
        // 有些凭据库被锁定或拒绝访问时，仍会返回不含密码的凭据。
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

/** 不保留凭据库抛出的原始异常，以免泄露敏感输入。 */
internal class DshRemoteAddressStorageException : IllegalStateException("Unable to update the private DSH address in Password Safe")

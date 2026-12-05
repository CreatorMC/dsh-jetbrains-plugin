package com.creatormc.dsh.settings

enum class DshConnectionMode { LOCAL, REMOTE }

/** 可序列化的应用级设置；远程地址的查询串和片段只存入 Password Safe。 */
data class DshSettingsState(
    var dshExecutablePath: String = "",
    var port: String = "",
    var dshHome: String = "", // 留空时继承 DSH_HOME，默认路径由 DSH 决定。
    var autoStartOnProjectOpen: Boolean = true,
    var connectionMode: DshConnectionMode = DshConnectionMode.LOCAL,
    var remoteAddress: String = "",
    var remoteAddressHasPrivateSuffix: Boolean = false,
    // 替换私密后缀时更换凭据标识；标识本身不透露后缀内容。
    var remoteAddressCredentialId: String = "",
    var copyReferenceToClipboard: Boolean = false,
) {
    fun copyState(): DshSettingsState = copy()

    companion object {
        internal const val LEGACY_DEFAULT_DSH_HOME = "\$USER_HOME\$/.dsh"
    }
}

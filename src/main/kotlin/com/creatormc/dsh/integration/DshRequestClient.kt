package com.creatormc.dsh.integration

/**
 * 为后续实现项目级 DSH 传输层预留的接口。
 *
 * 目前只定义不依赖 IDE 或浏览器的接口约定。
 * 不建立本地网络连接，也不传输编辑器内容。
 */
interface DshRequestClient {
    /** 显式提交编辑器上下文；实现方不得在用户未主动提交时发送内容。 */
    suspend fun send(context: EditorContextPayload)
}

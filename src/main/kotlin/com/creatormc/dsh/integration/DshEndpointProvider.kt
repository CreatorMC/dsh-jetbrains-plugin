package com.creatormc.dsh.integration

/** 为后续实现预留的接口，用于提供已配置的本地 Harness 界面端点。 */
fun interface DshEndpointProvider {
    /** 用户尚未完成端点配置和校验时返回 null。 */
    fun endpoint(): DshEndpoint?
}

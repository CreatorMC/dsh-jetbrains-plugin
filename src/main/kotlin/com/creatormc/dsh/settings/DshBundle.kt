package com.creatormc.dsh.settings

import com.intellij.DynamicBundle
import org.jetbrains.annotations.PropertyKey

/** 根据 IntelliJ Platform 的语言和地区设置读取消息。 */
internal object DshBundle {
    private const val BUNDLE_NAME = "messages.MyMessageBundle"
    private val bundle = DynamicBundle(DshBundle::class.java, BUNDLE_NAME)

    fun message(
        @PropertyKey(resourceBundle = BUNDLE_NAME) key: String,
        vararg params: Any,
    ): String = bundle.getMessage(key, *params)
}

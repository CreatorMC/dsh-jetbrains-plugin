package com.creatormc.dsh.settings

import com.intellij.DynamicBundle
import org.jetbrains.annotations.PropertyKey

/** Messages are resolved using the locale selected by the IntelliJ Platform. */
internal object DshBundle {
    private const val BUNDLE_NAME = "messages.MyMessageBundle"
    private val bundle = DynamicBundle(DshBundle::class.java, BUNDLE_NAME)

    fun message(
        @PropertyKey(resourceBundle = BUNDLE_NAME) key: String,
        vararg params: Any,
    ): String = bundle.getMessage(key, *params)
}

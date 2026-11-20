package com.creatormc.dsh.integration

/**
 * Extension seam for a future project-scoped DSH transport.
 *
 * This session only defines the IDE- and browser-independent contract. No local
 * network connection is initiated and no editor content is transmitted yet.
 */
interface DshRequestClient {
    /** Explicitly submit editor context; implementations must not send content implicitly. */
    suspend fun send(context: EditorContextPayload)
}

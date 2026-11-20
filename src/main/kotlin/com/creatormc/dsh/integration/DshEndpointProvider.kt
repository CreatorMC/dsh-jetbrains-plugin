package com.creatormc.dsh.integration

/** Supplies a configured local Harness UI endpoint in a future implementation. */
fun interface DshEndpointProvider {
    /** Return null until the user has configured and validated an endpoint. */
    fun endpoint(): DshEndpoint?
}

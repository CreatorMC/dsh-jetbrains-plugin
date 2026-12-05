package com.creatormc.dsh.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DshProcessTerminationTest {
    @Test
    fun requestsGracefulTerminationOnceAndReturnsWhenProcessExits() {
        var terminated = false
        var destroyCalls = 0
        var forceCalls = 0
        var waits = 0
        val termination = DshProcessTermination(
            isTerminated = { terminated },
            destroy = { destroyCalls++; terminated = true },
            waitFor = { waits++; terminated },
            destroyForcibly = { forceCalls++; terminated = true },
            waitMillis = 100,
        )

        assertTrue(termination.terminate())
        assertTrue(termination.stopping)
        assertEquals(1, destroyCalls)
        assertEquals(0, forceCalls)
        assertEquals(0, waits)
        assertTrue(termination.terminate())
        assertEquals(1, destroyCalls)
    }

    @Test
    fun escalatesToForceAfterGracefulWaitTimesOut() {
        var terminated = false
        val waits = mutableListOf<Long>()
        var forceCalls = 0
        val termination = DshProcessTermination(
            isTerminated = { terminated },
            destroy = {},
            waitFor = { timeout -> waits += timeout; if (forceCalls > 0) terminated = true; terminated },
            destroyForcibly = { forceCalls++ },
            waitMillis = 250,
        )

        assertTrue(termination.terminate())
        assertEquals(listOf(250L, 250L), waits)
        assertEquals(1, forceCalls)
        assertTrue(terminated)
    }

    @Test
    fun destroyRequestFailureStillEscalatesToForce() {
        var forceCalls = 0
        var terminated = false
        val termination = DshProcessTermination(
            isTerminated = { terminated },
            destroy = { error("graceful destroy failed") },
            waitFor = { terminated },
            destroyForcibly = { forceCalls++; terminated = true },
            waitMillis = 10,
        )

        assertTrue(termination.terminate())
        assertEquals(1, forceCalls)
        assertTrue(terminated)
    }

    @Test
    fun reportsFailureWhenProcessSurvivesForcedTermination() {
        var destroyCalls = 0
        var forceCalls = 0
        val termination = DshProcessTermination(
            isTerminated = { false },
            destroy = { destroyCalls++ },
            waitFor = { false },
            destroyForcibly = { forceCalls++ },
            waitMillis = 1,
        )

        assertFalse(termination.terminate())
        assertEquals(1, destroyCalls)
        assertEquals(1, forceCalls)
        assertTrue(termination.stopping)
    }
}

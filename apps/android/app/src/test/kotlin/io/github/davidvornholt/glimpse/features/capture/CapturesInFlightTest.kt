package io.github.davidvornholt.glimpse.features.capture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CapturesInFlightTest {
    @Test
    fun `a covered camera stays on until every photo has ended`() {
        val captures = CapturesInFlight()
        assertTrue(captures.keepCameraOn(inFront = true))
        assertFalse(captures.keepCameraOn(inFront = false))
        captures.begin("a")
        captures.begin("b")
        assertTrue(captures.keepCameraOn(inFront = false))
        captures.end("a")
        assertTrue(captures.keepCameraOn(inFront = false))
        captures.end("b")
        assertFalse(captures.keepCameraOn(inFront = false))
    }

    @Test
    fun `ending a photo twice doesn't release another one`() {
        val captures = CapturesInFlight()
        captures.begin("a")
        captures.begin("b")
        captures.end("a")
        captures.end("a")
        assertTrue(captures.keepCameraOn(inFront = false))
    }

    @Test
    fun `tells when the first photo begins and when the last one ends`() {
        val changes = mutableListOf<Boolean>()
        val captures = CapturesInFlight { changes += it }
        captures.begin("a")
        captures.begin("b")
        captures.end("a")
        captures.end("a")
        captures.end("b")
        assertEquals(listOf(true, false), changes)
    }
}

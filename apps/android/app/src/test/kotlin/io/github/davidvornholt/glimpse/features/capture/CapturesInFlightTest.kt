package io.github.davidvornholt.glimpse.features.capture

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CapturesInFlightTest {
    @Test
    fun `holds the camera until every photo has ended`() {
        val captures = CapturesInFlight()
        assertTrue(captures.isEmpty)
        captures.begin("a")
        captures.begin("b")
        captures.end("a")
        assertFalse(captures.isEmpty)
        captures.end("b")
        assertTrue(captures.isEmpty)
    }

    @Test
    fun `ending a photo twice doesn't release another one`() {
        val captures = CapturesInFlight()
        captures.begin("a")
        captures.begin("b")
        captures.end("a")
        captures.end("a")
        assertFalse(captures.isEmpty)
    }
}

package io.github.davidvornholt.glimpse.features.photos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ViewerStartTest {
    @Test
    fun `waits for the saved id through an empty or local-only list`() {
        assertNull(viewerStart(-1, false))
        assertEquals(2, viewerStart(2, false))
        assertEquals(3, viewerStart(3, true))
        assertEquals(-1, viewerStart(-1, true))
    }

    @Test
    fun `closes when its photo or list is gone, but not while a note is being written`() {
        assertTrue(viewerCloses(start = -1, anchored = false, empty = false, writingNote = false))
        assertFalse(viewerCloses(start = -1, anchored = false, empty = false, writingNote = true))
        assertFalse(viewerCloses(start = null, anchored = false, empty = true, writingNote = false))
        assertTrue(viewerCloses(start = 0, anchored = true, empty = true, writingNote = false))
        assertFalse(viewerCloses(start = 0, anchored = true, empty = true, writingNote = true))
        assertFalse(viewerCloses(start = -1, anchored = true, empty = false, writingNote = false))
    }
}

package `in`.mrgb.anton.vm

import org.junit.Assert.*
import org.junit.Test

class LatestReadTest {
    @Test
    fun anOlderReadThatFinishesLastDoesNotLand() {
        val reads = LatestRead()
        var shown = "none"
        val older = reads.begin()
        val newer = reads.begin()
        assertTrue(reads.land(newer) { shown = "working" })
        assertFalse(reads.land(older) { shown = "idle" })
        assertEquals("working", shown)
    }

    @Test
    fun readsThatFinishInOrderAllLand() {
        val reads = LatestRead()
        val shown = mutableListOf<Int>()
        val first = reads.begin()
        val second = reads.begin()
        assertTrue(reads.land(first) { shown += 1 })
        assertTrue(reads.land(second) { shown += 2 })
        assertEquals(listOf(1, 2), shown)
    }
}

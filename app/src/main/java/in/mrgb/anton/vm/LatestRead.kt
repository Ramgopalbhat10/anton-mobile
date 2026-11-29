package `in`.mrgb.anton.vm

import java.util.concurrent.atomic.AtomicLong

/**
 * Reads of the same thing can overlap (an event, the poll and a send each start one), and they finish in any order.
 * A read lands only if no read started after it has landed already, so an older answer never replaces a newer one.
 */
class LatestRead {
    private val started = AtomicLong()
    private var landed = 0L

    fun begin(): Long = started.incrementAndGet()

    /** Runs [apply] when the read started as [ticket] is still the newest to land; says whether it ran. */
    fun land(ticket: Long, apply: () -> Unit): Boolean = synchronized(this) {
        if (ticket <= landed) return false
        landed = ticket
        apply()
        true
    }
}

package com.julian.panicbutton.widget

/** Three taps, each soon after the previous one: one accidental touch never asks for help. */
object TapPolicy {
    const val TAPS_NEEDED = 3
    const val MAX_GAP_MS = 4_000L

    data class Taps(val count: Int = 0, val lastAt: Long = -1L)

    /** [now] is monotonic. A late tap starts a new count. */
    fun tap(previous: Taps, now: Long): Taps {
        val follows = previous.count in 1 until TAPS_NEEDED && now - previous.lastAt in 0..MAX_GAP_MS
        return Taps(if (follows) previous.count + 1 else 1, now)
    }

    fun complete(taps: Taps) = taps.count >= TAPS_NEEDED
}

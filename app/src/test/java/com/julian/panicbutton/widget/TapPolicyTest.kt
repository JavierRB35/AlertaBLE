package com.julian.panicbutton.widget

import com.julian.panicbutton.widget.TapPolicy.MAX_GAP_MS
import com.julian.panicbutton.widget.TapPolicy.Taps
import org.junit.Assert.*
import org.junit.Test

class TapPolicyTest {
    private fun count(vararg times: Long) = times.fold(Taps()) { t, now -> TapPolicy.tap(t, now) }

    @Test fun threeTapsAskForHelpEvenIfSlow() {
        assertTrue(TapPolicy.complete(count(0, 150, 300)))
        assertTrue(TapPolicy.complete(count(0, MAX_GAP_MS, 2 * MAX_GAP_MS)))
    }

    @Test fun oneOrTwoTapsNeverDo() {
        assertFalse(TapPolicy.complete(count(0))); assertFalse(TapPolicy.complete(count(0, 100)))
    }

    @Test fun aLateTapStartsAgain() {
        assertEquals(1, count(0, 100, 101 + MAX_GAP_MS).count)
        assertEquals(1, count(5_000, 10).count) // Clock restarted after a reboot.
    }

    @Test fun aFourthTapStartsANewCount() = assertEquals(1, count(0, 100, 200, 300).count)
}

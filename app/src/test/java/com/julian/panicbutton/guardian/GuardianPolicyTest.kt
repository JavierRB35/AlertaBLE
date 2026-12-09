package com.julian.panicbutton.guardian

import com.julian.panicbutton.guardian.GuardianPolicy.PROBLEM_AFTER_MS
import com.julian.panicbutton.guardian.GuardianPolicy.REMINDER_AFTER_MS
import com.julian.panicbutton.guardian.GuardianPolicy.RETRY_AFTER_FAILURE_MS
import org.junit.Assert.*
import org.junit.Test

class GuardianPolicyTest {
    private val t0 = 1_800_000_000_000L

    @Test fun shortTransientsNeverReachTheResponsibleContact() {
        var s = GuardianState()
        var d = GuardianPolicy.evaluate(s, true, t0); s = d.state
        assertEquals(GuardianNotice.NONE, d.notice)
        d = GuardianPolicy.evaluate(s, true, t0 + PROBLEM_AFTER_MS - 1); s = d.state
        assertEquals(GuardianNotice.NONE, d.notice)
        d = GuardianPolicy.evaluate(s, false, t0 + PROBLEM_AFTER_MS + 5)
        assertEquals(GuardianNotice.NONE, d.notice)
        assertEquals(-1L, d.state.problemSinceWall)
    }

    @Test fun persistentProblemOneSmsThenTwelveHourRemindersThenResolved() {
        var s = GuardianPolicy.evaluate(GuardianState(), true, t0).state
        var d = GuardianPolicy.evaluate(s, true, t0 + PROBLEM_AFTER_MS)
        assertEquals(GuardianNotice.PROBLEM, d.notice)
        s = GuardianPolicy.afterSend(d, true, t0 + PROBLEM_AFTER_MS)
        assertTrue(s.notifiedOpen)

        d = GuardianPolicy.evaluate(s, true, t0 + PROBLEM_AFTER_MS + 60_000)
        assertEquals(GuardianNotice.NONE, d.notice)
        d = GuardianPolicy.evaluate(s, true, t0 + PROBLEM_AFTER_MS + REMINDER_AFTER_MS)
        assertEquals(GuardianNotice.REMINDER, d.notice)
        s = GuardianPolicy.afterSend(d, true, t0 + PROBLEM_AFTER_MS + REMINDER_AFTER_MS)

        d = GuardianPolicy.evaluate(s, false, t0 + PROBLEM_AFTER_MS + REMINDER_AFTER_MS + 1)
        assertEquals(GuardianNotice.RESOLVED, d.notice)
        assertEquals(GuardianState(), GuardianPolicy.afterSend(d, true, t0))
    }

    @Test fun failedSubmissionIsRetriedLaterNotInALoop() {
        var s = GuardianPolicy.evaluate(GuardianState(), true, t0).state
        val now = t0 + PROBLEM_AFTER_MS
        val d = GuardianPolicy.evaluate(s, true, now)
        s = GuardianPolicy.afterSend(d, false, now)
        assertFalse(s.notifiedOpen)
        assertEquals(GuardianNotice.NONE, GuardianPolicy.evaluate(s, true, now + 30_000).notice)
        assertEquals(GuardianNotice.PROBLEM, GuardianPolicy.evaluate(s, true, now + RETRY_AFTER_FAILURE_MS).notice)
    }

    @Test fun clockGoingBackwardsRestartsTheCountInsteadOfFiringEarly() {
        val s = GuardianState(problemSinceWall = t0 + 10 * PROBLEM_AFTER_MS)
        val d = GuardianPolicy.evaluate(s, true, t0)
        assertEquals(GuardianNotice.NONE, d.notice)
        assertEquals(t0, d.state.problemSinceWall)
    }

    @Test fun textsAreShortAndIdentifyTheOrigin() {
        val text = GuardianPolicy.problemText("Mamá", listOf("Bluetooth apagado o no comprobable", "batería crítica del móvil al 9%"), 16 * 60_000L)
        assertTrue(text.startsWith("Alerta BLE (Mamá):"))
        assertTrue(text.contains("16 min"))
        assertTrue(text.contains("Bluetooth apagado"))
        assertTrue(GuardianPolicy.disarmedText("", "21:05").contains("DESACTIVADO"))
        assertTrue(GuardianPolicy.disarmedText("", "21:05").startsWith("Alerta BLE:"))
        assertTrue(text.length < 400)
    }
}

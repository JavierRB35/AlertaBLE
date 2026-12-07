package com.julian.panicbutton.guardian

/**
 * v1.2.0: decides when the responsible contact ("contacto responsable") must be told by SMS that
 * surveillance is compromised. Pure and wall-clock based so it survives process death and reboots.
 *
 * - A critical problem must persist [PROBLEM_AFTER_MS] before the first SMS (boot/SIM transients).
 * - While it persists, one reminder every [REMINDER_AFTER_MS].
 * - When it clears after a problem SMS, one "resolved" SMS.
 * - A failed submission is retried after [RETRY_AFTER_FAILURE_MS], never in a tight loop.
 */
data class GuardianState(
    val problemSinceWall: Long = -1L,
    val notifiedOpen: Boolean = false,
    val lastNotifiedWall: Long = -1L,
    val nextAttemptWall: Long = -1L
)

enum class GuardianNotice { NONE, PROBLEM, REMINDER, RESOLVED }

data class GuardianDecision(val notice: GuardianNotice, val state: GuardianState)

object GuardianPolicy {
    const val PROBLEM_AFTER_MS = 15 * 60_000L
    const val REMINDER_AFTER_MS = 12 * 60 * 60_000L
    const val RETRY_AFTER_FAILURE_MS = 15 * 60_000L

    fun evaluate(state: GuardianState, problem: Boolean, nowWall: Long): GuardianDecision {
        val waiting = state.nextAttemptWall > nowWall
        if (problem) {
            val since = if (state.problemSinceWall in 1..nowWall) state.problemSinceWall else nowWall
            val s = state.copy(problemSinceWall = since)
            if (waiting) return GuardianDecision(GuardianNotice.NONE, s)
            if (!s.notifiedOpen) {
                return GuardianDecision(if (nowWall - since >= PROBLEM_AFTER_MS) GuardianNotice.PROBLEM else GuardianNotice.NONE, s)
            }
            val sinceLast = nowWall - s.lastNotifiedWall
            val remind = s.lastNotifiedWall <= 0L || sinceLast < 0L || sinceLast >= REMINDER_AFTER_MS
            return GuardianDecision(if (remind) GuardianNotice.REMINDER else GuardianNotice.NONE, s)
        }
        val s = state.copy(problemSinceWall = -1L)
        if (!s.notifiedOpen) return GuardianDecision(GuardianNotice.NONE, s.copy(nextAttemptWall = -1L))
        return GuardianDecision(if (waiting) GuardianNotice.NONE else GuardianNotice.RESOLVED, s)
    }

    fun afterSend(decision: GuardianDecision, submitted: Boolean, nowWall: Long): GuardianState {
        val s = decision.state
        if (!submitted) return s.copy(nextAttemptWall = nowWall + RETRY_AFTER_FAILURE_MS)
        return when (decision.notice) {
            GuardianNotice.PROBLEM, GuardianNotice.REMINDER ->
                s.copy(notifiedOpen = true, lastNotifiedWall = nowWall, nextAttemptWall = -1L)
            GuardianNotice.RESOLVED -> GuardianState()
            GuardianNotice.NONE -> s
        }
    }

    private fun header(origin: String): String {
        val clean = origin.trim().replace(Regex("[\\r\\n\\t]+"), " ").take(40)
        return if (clean.isEmpty()) "Alerta BLE:" else "Alerta BLE ($clean):"
    }

    private fun issues(list: List<String>): String =
        list.take(3).joinToString("; ").replace(Regex("[\\r\\n\\t]+"), " ").take(220)

    fun problemText(origin: String, critical: List<String>, sinceMs: Long): String =
        "${header(origin)} la vigilancia tiene un problema desde hace ${(sinceMs / 60_000L).coerceAtLeast(1)} min: " +
            "${issues(critical)}. Revisa el telefono o llama."

    fun reminderText(origin: String, critical: List<String>): String =
        "${header(origin)} el problema de vigilancia continua: ${issues(critical)}. Revisa el telefono o llama."

    fun resolvedText(origin: String): String =
        "${header(origin)} la vigilancia vuelve a funcionar sin incidencias criticas."

    fun disarmedText(origin: String, time: String): String =
        "${header(origin)} la vigilancia se ha DESACTIVADO en el telefono a las $time. " +
            "Los botones no enviaran avisos hasta que se vuelva a activar."

    fun rearmedText(origin: String, time: String): String =
        "${header(origin)} la vigilancia se ha vuelto a ACTIVAR a las $time."
}

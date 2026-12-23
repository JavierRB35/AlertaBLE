package com.julian.panicbutton.guardian

/**
 * Decides when the family must be told by SMS that the button has a problem. Pure and wall-clock
 * based, so it survives process death and reboots.
 *
 * - A problem must last [PROBLEM_AFTER_MS] before the first SMS (boot/SIM transients), except the
 *   phone battery: that phone may switch off before the wait ends.
 * - v1.6.0: each kind of problem is followed separately, so a second, different one is also told.
 * - While something told persists, one reminder every [REMINDER_AFTER_MS].
 * - When everything clears after a problem SMS, one "resolved" SMS.
 */
data class GuardianState(
    val since: Map<ProblemKind, Long> = emptyMap(),
    val notified: Set<ProblemKind> = emptySet(),
    val lastNotifiedWall: Long = -1L
)

enum class GuardianNotice { NONE, PROBLEM, REMINDER, RESOLVED }

/** [confirmed] = problems that have lasted long enough to be told. */
data class GuardianDecision(val notice: GuardianNotice, val confirmed: Set<ProblemKind>, val state: GuardianState)

object GuardianPolicy {
    const val PROBLEM_AFTER_MS = 15 * 60_000L
    const val REMINDER_AFTER_MS = 12 * 60 * 60_000L

    fun delay(kind: ProblemKind): Long = if (kind == ProblemKind.PHONE_BATTERY) 0L else PROBLEM_AFTER_MS

    fun evaluate(state: GuardianState, problems: Set<ProblemKind>, nowWall: Long): GuardianDecision {
        val since = problems.associateWith { k -> state.since[k]?.takeIf { it in 1..nowWall } ?: nowWall }
        val confirmed = since.filter { (k, at) -> k in state.notified || nowWall - at >= delay(k) }.keys
        val s = state.copy(since = since)
        if (problems.isEmpty())
            return if (state.notified.isEmpty()) GuardianDecision(GuardianNotice.NONE, emptySet(), GuardianState())
            else GuardianDecision(GuardianNotice.RESOLVED, emptySet(), GuardianState())
        if (confirmed.any { it !in state.notified })
            return GuardianDecision(GuardianNotice.PROBLEM, confirmed, s.copy(notified = state.notified + confirmed, lastNotifiedWall = nowWall))
        val sinceLast = nowWall - state.lastNotifiedWall
        if (confirmed.isNotEmpty() && (sinceLast < 0L || sinceLast >= REMINDER_AFTER_MS))
            return GuardianDecision(GuardianNotice.REMINDER, confirmed, s.copy(lastNotifiedWall = nowWall))
        return GuardianDecision(GuardianNotice.NONE, confirmed, s)
    }

    /** The periodic message waits while a problem is too recent to know whether it is real. */
    fun unsettled(d: GuardianDecision): Boolean = d.state.since.keys.any { it !in d.confirmed }
}

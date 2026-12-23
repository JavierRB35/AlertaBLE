package com.julian.panicbutton.guardian

/**
 * v1.6.0: SMS to the family waiting to leave, one entry per contact, so a phone without signal does
 * not lose them and nobody gets a message twice because another contact failed. Pure rules.
 */
data class PendingNotice(val kind: Kind, val phone: String, val body: String, val nextWall: Long, val expiresWall: Long) {
    /** Only the newest message of a kind makes sense for each contact. */
    enum class Kind { HEALTH, STATUS, PLAN }
}

object GuardianOutbox {
    const val RETRY_MS = 15 * 60_000L
    const val EXPIRES_MS = 12 * 60 * 60_000L
    const val PLAN_EXPIRES_MS = 7L * 24 * 60 * 60_000L

    fun add(list: List<PendingNotice>, kind: PendingNotice.Kind, phones: List<String>, body: String, nowWall: Long): List<PendingNotice> {
        val life = if (kind == PendingNotice.Kind.PLAN) PLAN_EXPIRES_MS else EXPIRES_MS
        return list.filterNot { it.kind == kind && it.phone in phones } +
            phones.map { PendingNotice(kind, it, body, nowWall, nowWall + life) }
    }

    /** "Fixed" is only useful to those who really were told about the problem. */
    fun resolved(list: List<PendingNotice>, phones: List<String>, body: String, nowWall: Long): List<PendingNotice> {
        val neverTold = list.filter { it.kind == PendingNotice.Kind.HEALTH }.map { it.phone }.toSet()
        return add(list.filterNot { it.kind == PendingNotice.Kind.HEALTH }, PendingNotice.Kind.HEALTH, phones - neverTold, body, nowWall)
    }

    /** Sends what is due with [send]; keeps failures for later and drops what is too old. */
    fun flush(list: List<PendingNotice>, nowWall: Long, send: (PendingNotice) -> Boolean): List<PendingNotice> =
        list.mapNotNull { n ->
            when {
                nowWall >= n.expiresWall -> null
                // A clock moved back must not hold an entry forever.
                nowWall < n.nextWall && n.nextWall - nowWall <= RETRY_MS -> n
                send(n) -> null
                else -> n.copy(nextWall = nowWall + RETRY_MS)
            }
        }
}

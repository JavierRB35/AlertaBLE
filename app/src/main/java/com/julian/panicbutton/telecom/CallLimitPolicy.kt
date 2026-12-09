package com.julian.panicbutton.telecom

/**
 * Pure decision for the per-call duration cap.
 *
 * Android cannot tell a voicemail from a person: both are a connected call. A long voicemail,
 * answering machine or forwarding can therefore keep the line busy and stall the cascade. The cap
 * hangs up OUR outgoing call once it has lasted the configured time, so the next contact is called.
 * The SMS with location has already gone to every contact independently of calls.
 */
object CallLimitPolicy {
    /** 0 means "no cap" (v1.1.9 behaviour). */
    const val NO_LIMIT = 0
    const val DEFAULT_MINUTES = 5
    val OPTIONS_MINUTES = listOf(NO_LIMIT, 3, 5, 8, 12)

    fun normalize(minutes: Int): Int = if (minutes in OPTIONS_MINUTES) minutes else DEFAULT_MINUTES

    fun limitMs(minutes: Int): Long = normalize(minutes) * 60_000L

    fun label(minutes: Int): String = when (val m = normalize(minutes)) {
        NO_LIMIT -> "sin límite"
        else -> "$m min"
    }

    /**
     * @param callAgeMs time since the call was requested.
     * @param alreadyRequested a hang-up was already attempted for this call; never insist.
     * @param foreignCallSeen an incoming call rang while ours was open: from then on the live call
     *        may be a contact calling back, which must never be cut.
     * @param offHook the phone reports an active (not ringing) call.
     */
    fun shouldHangUp(
        limitMs: Long,
        callAgeMs: Long,
        alreadyRequested: Boolean,
        foreignCallSeen: Boolean,
        offHook: Boolean
    ): Boolean = limitMs > 0L && !alreadyRequested && !foreignCallSeen && offHook && callAgeMs >= limitMs
}

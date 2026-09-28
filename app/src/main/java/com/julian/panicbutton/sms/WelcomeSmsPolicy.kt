package com.julian.panicbutton.sms

/** Pure retry policy for the one-time informational SMS sent when a contact is added. */
object WelcomeSmsPolicy {
    const val MAX_ATTEMPTS = 3
    const val CALLBACK_TIMEOUT_MS = 5 * 60_000L

    fun retryDelayAfterFailure(attempts:Int):Long? = when(attempts) {
        0, 1 -> 60_000L
        2 -> 5 * 60_000L
        else -> null
    }

    fun exhausted(attempts:Int):Boolean = attempts >= MAX_ATTEMPTS

    fun retryReady(state:String, attempts:Int, nowWall:Long, nextRetryWall:Long):Boolean {
        if(state=="FAILED_FINAL" || exhausted(attempts)) return false
        if(state!="FAILED") return true
        return nowWall >= nextRetryWall
    }
}

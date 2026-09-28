package com.julian.panicbutton.alert

/** Pure decisions. SMS delivery and call attempts are independent channels. */
object AlertPolicy {
    /** Full emergency phase: alerts, retries and call cascade. */
    const val WINDOW_MS = 30 * 60_000L
    /** Location-follow-up horizon, counted from the latest valid activation. */
    const val TRACKING_WINDOW_MS = 2 * 60 * 60_000L
    const val SMS_CALLBACK_TIMEOUT_MS = 60_000L
    const val UNKNOWN_RETRY_DELAY_MS = 75_000L
    const val SERVICE_RECHECK_MS = 60_000L
    const val RETRIGGER_COOLDOWN_MS = 60_000L
    const val CALL_GAP_MS = 5_000L
    const val MAX_SMS_ATTEMPTS = 5

    fun age(createdWall: Long, createdElapsed: Long, boot: Int, wall: Long, elapsed: Long, currentBoot: Int): Long =
        if (boot >= 0 && boot == currentBoot) elapsed - createdElapsed else wall - createdWall

    fun mayAutomate(age: Long, status: String, untilAge: Long = WINDOW_MS): Boolean = age in 0 until untilAge && status == "OPEN"
    fun mayTrack(age: Long, status: String, untilAge: Long = TRACKING_WINDOW_MS): Boolean = age in 0 until untilAge && status == "OPEN"
    fun mayRetrySms(age: Long, status: String, fullUntilAge: Long, trackingUntilAge: Long, trackingOnly: Boolean): Boolean =
        if (trackingOnly) mayTrack(age,status,trackingUntilAge) else mayAutomate(age,status,fullUntilAge)
    fun serviceRetryReady(age:Long,dueAge:Long,confirmedOutage:Boolean,reportedInService:Boolean):Boolean =
        reportedInService && (confirmedOutage || age>=dueAge)

    /** Backoff when the modem reports NO_SERVICE but TelephonyManager has not confirmed an outage. */
    fun serviceRetryDelay(attempts:Int):Long? = when(attempts) {
        1 -> 60_000L
        2 -> 2 * 60_000L
        3 -> 5 * 60_000L
        4 -> 10 * 60_000L
        else -> null
    }

    fun retryDelay(attempts: Int): Long? = when (attempts) {
        1 -> 15_000L
        2 -> 45_000L
        3 -> 3 * 60_000L
        4 -> 5 * 60_000L
        else -> null
    }
    fun freshAdvertisement(nowElapsed: Long, observedElapsed: Long): Boolean =
        nowElapsed - observedElapsed in 0..30_000L
    fun repeatedPacket(fingerprint: String, previous: String?, nowElapsed: Long, lastElapsed: Long): Boolean =
        fingerprint == previous && nowElapsed - lastElapsed in 0..5_000L
}

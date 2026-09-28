package com.julian.panicbutton.ble

/** Pure health policy for the periodic Shelly beacon. */
object ButtonHealthPolicy {
    /** SBBT-102C documented periodic interval with Beacon Mode enabled. */
    const val BEACON_EXPECTED_MS = 12_000L
    const val SIGNAL_RECENT_MS = 60_000L
    const val DEGRADED_AFTER_MS = 3 * 60_000L
    const val STALE_AFTER_MS = 5 * 60_000L
    const val LOW_BATTERY_PERCENT = 20
    const val CRITICAL_BATTERY_PERCENT = 10
    const val BATTERY_FRESH_MS = 5 * 60_000L
    const val HEALTH_FRESH_MS = 5 * 60_000L

    enum class SignalState { UNKNOWN, FRESH, DELAYED, DEGRADED, STALE }

    /**
     * Age used to decide whether monitoring has gone stale. After a reboot this deliberately
     * grants a fresh monotonic grace period, but that grace is NOT evidence that a new beacon was
     * received. UI code must use [signalAgeMs] / [seenThisBoot] for that distinction.
     */
    fun ageMs(
        lastSeenWall: Long, lastSeenElapsed: Long, lastSeenBoot: Int,
        monitoringStartedWall: Long, monitoringStartedElapsed: Long, monitoringStartedBoot: Int,
        nowWall: Long, nowElapsed: Long, currentBoot: Int
    ): Long? {
        if (lastSeenElapsed >= 0L && lastSeenBoot >= 0 && lastSeenBoot == currentBoot)
            return (nowElapsed - lastSeenElapsed).coerceAtLeast(0L)
        if (monitoringStartedElapsed >= 0L && monitoringStartedBoot >= 0 && monitoringStartedBoot == currentBoot)
            return (nowElapsed - monitoringStartedElapsed).coerceAtLeast(0L)
        if (lastSeenWall > 0L) return (nowWall - lastSeenWall).coerceAtLeast(0L)
        if (monitoringStartedWall > 0L) return (nowWall - monitoringStartedWall).coerceAtLeast(0L)
        return null
    }

    /** Age of an actual received beacon/press, never substituting monitoring-start grace. */
    fun signalAgeMs(
        lastSeenWall: Long, lastSeenElapsed: Long, lastSeenBoot: Int,
        nowWall: Long, nowElapsed: Long, currentBoot: Int
    ): Long? {
        if (lastSeenElapsed >= 0L && lastSeenBoot >= 0 && lastSeenBoot == currentBoot)
            return (nowElapsed - lastSeenElapsed).coerceAtLeast(0L)
        if (lastSeenWall > 0L) return (nowWall - lastSeenWall).coerceAtLeast(0L)
        return null
    }

    fun seenThisBoot(lastSeenElapsed: Long, lastSeenBoot: Int, currentBoot: Int): Boolean =
        lastSeenElapsed >= 0L && lastSeenBoot >= 0 && lastSeenBoot == currentBoot

    fun signalState(ageMs: Long?): SignalState = when {
        ageMs == null -> SignalState.UNKNOWN
        ageMs <= SIGNAL_RECENT_MS -> SignalState.FRESH
        ageMs < DEGRADED_AFTER_MS -> SignalState.DELAYED
        ageMs < STALE_AFTER_MS -> SignalState.DEGRADED
        else -> SignalState.STALE
    }

    fun degraded(ageMs: Long?): Boolean = ageMs != null && ageMs >= DEGRADED_AFTER_MS

    fun stale(
        lastSeenWall: Long, lastSeenElapsed: Long, lastSeenBoot: Int,
        monitoringStartedWall: Long, monitoringStartedElapsed: Long, monitoringStartedBoot: Int,
        nowWall: Long, nowElapsed: Long, currentBoot: Int
    ): Boolean = ageMs(
        lastSeenWall,lastSeenElapsed,lastSeenBoot,
        monitoringStartedWall,monitoringStartedElapsed,monitoringStartedBoot,
        nowWall,nowElapsed,currentBoot
    )?.let { it >= STALE_AFTER_MS } ?: false

    fun readingAgeMs(readWall: Long, readElapsed: Long, readBoot: Int, nowWall: Long, nowElapsed: Long, currentBoot: Int): Long? {
        if (readElapsed >= 0L && readBoot >= 0 && readBoot == currentBoot)
            return (nowElapsed - readElapsed).coerceAtLeast(0L)
        if (readWall > 0L) return (nowWall - readWall).coerceAtLeast(0L)
        return null
    }

    fun healthVerifiedThisBoot(readElapsed: Long, readBoot: Int, nowElapsed: Long, currentBoot: Int): Boolean =
        readElapsed >= 0L && readBoot >= 0 && readBoot == currentBoot &&
            nowElapsed - readElapsed in 0..HEALTH_FRESH_MS

    fun ageMinutes(ageMs: Long?): Long? = ageMs?.let { it / 60_000L }
    fun ageShort(ageMs: Long?): String? = ageMs?.let {
        if (it < 120_000L) "${it / 1_000L} s" else "${it / 60_000L} min"
    }

    fun lowBattery(percent: Int?): Boolean = percent != null && percent in 0..LOW_BATTERY_PERCENT
    fun criticalBattery(percent: Int?): Boolean = percent != null && percent in 0..CRITICAL_BATTERY_PERCENT
    fun batteryFresh(ageMs: Long?): Boolean = ageMs != null && ageMs in 0..BATTERY_FRESH_MS
}

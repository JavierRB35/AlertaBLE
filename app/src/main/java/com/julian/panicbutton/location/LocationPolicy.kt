package com.julian.panicbutton.location

import kotlin.math.*

/** Pure policy. Accuracy is Android's estimated 68% radius, NOT a maximum error. */
data class GeoFix(
    val latitude: Double, val longitude: Double, val accuracyM: Float,
    val measuredAtMs: Long, val elapsedMs: Long, val provider: String,
    val mock: Boolean = false
)

class LocationPolicy(private val startedMs: Long) {
    companion object {
        const val MAX_AGE_MS = 5_000L
        const val TARGET_METRES = 10f
        const val FIRST_DEADLINE_MS = 30_000L
        const val FINAL_DEADLINE_MS = 90_000L
        const val TRACK_SAMPLE_INTERVAL_MS = 30_000L
        const val TRACK_UPDATE_MIN_MS = 5 * 60_000L
        const val TRACK_ACCURACY_UPDATE_MIN_MS = 5 * 60_000L
        const val TRACK_MOVEMENT_METRES = 150.0
        const val ACCURACY_IMPROVEMENT_RATIO = 0.60f
        const val ACCURACY_IMPROVEMENT_MIN_METRES = 10f

        fun valid(fix: GeoFix, nowMs: Long, startedMs: Long): Boolean =
            !fix.mock && fix.latitude.isFinite() && fix.longitude.isFinite() &&
            fix.latitude in -90.0..90.0 && fix.longitude in -180.0..180.0 &&
            fix.accuracyM.isFinite() && fix.accuracyM > 0f &&
            fix.measuredAtMs > 0 && fix.elapsedMs >= startedMs &&
            nowMs - fix.elapsedMs in 0..MAX_AGE_MS

        fun distance(a: GeoFix, b: GeoFix): Double {
            val lat = Math.toRadians(b.latitude - a.latitude)
            val lon = Math.toRadians(b.longitude - a.longitude)
            val h = sin(lat / 2).pow(2) + cos(Math.toRadians(a.latitude)) *
                cos(Math.toRadians(b.latitude)) * sin(lon / 2).pow(2)
            return 6_371_000 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }

        /** Movement must beat both the configured threshold and the combined uncertainty. */
        fun significantMovement(previous: GeoFix, current: GeoFix): Boolean {
            val required = max(TRACK_MOVEMENT_METRES, previous.accuracyM.toDouble() + current.accuracyM.toDouble())
            return distance(previous, current) >= required
        }

        /** A much better fix matters even when the person has not moved. */
        fun significantAccuracyImprovement(previousAccuracyM: Float, currentAccuracyM: Float): Boolean =
            previousAccuracyM.isFinite() && currentAccuracyM.isFinite() && previousAccuracyM > 0f && currentAccuracyM > 0f &&
                currentAccuracyM <= previousAccuracyM * ACCURACY_IMPROVEMENT_RATIO &&
                previousAccuracyM - currentAccuracyM >= ACCURACY_IMPROVEMENT_MIN_METRES
    }

    private val fixes = mutableListOf<GeoFix>()

    fun offer(fix: GeoFix, nowMs: Long) {
        fixes.removeAll { !valid(it, nowMs, startedMs) }
        if (valid(fix, nowMs, startedMs) && fixes.none {
            it.elapsedMs == fix.elapsedMs && it.provider == fix.provider
        }) fixes.add(fix)
        while (fixes.size > 50) fixes.removeAt(0)
    }

    fun best(nowMs: Long): GeoFix? {
        val fresh = fixes.filter { valid(it, nowMs, startedMs) }
        val newest = fresh.maxOfOrNull { it.elapsedMs } ?: return null
        // A moving phone must not keep an older, deceptively precise point.
        return fresh.filter { newest - it.elapsedMs <= 2_000 }
            .minWithOrNull(compareBy<GeoFix> { it.accuracyM }.thenByDescending { it.elapsedMs })
    }

    fun stable(nowMs: Long): GeoFix? {
        if (nowMs - startedMs < 5_000) return null
        val candidate = best(nowMs) ?: return null
        if (candidate.accuracyM > TARGET_METRES) return null
        // Two separate, spatially consistent fixes. This does not raise 68% to 95%.
        return candidate.takeIf {
            fixes.any { other ->
                valid(other, nowMs, startedMs) && other.accuracyM <= TARGET_METRES &&
                abs(other.elapsedMs - candidate.elapsedMs) >= 1_000 &&
                distance(other, candidate) <= max(15.0, (other.accuracyM + candidate.accuracyM).toDouble())
            }
        }
    }
}

data class LocationDispatch(val fix: GeoFix?, val update: Boolean)

/** Short acquisition timeline used by the safe simulation; real alerts use continuous tracking in PanicService. */
class LocationTimeline(private val startedMs: Long) {
    val policy = LocationPolicy(startedMs)
    var firstSent = false
        private set
    var finished = false
        private set
    private var initialFix: GeoFix? = null

    fun tick(nowMs: Long): LocationDispatch? {
        if (finished) return null
        val age = nowMs - startedMs
        if (!firstSent) {
            val good = policy.stable(nowMs)
            if (good != null || age >= LocationPolicy.FIRST_DEADLINE_MS) {
                firstSent = true
                initialFix = good ?: policy.best(nowMs)
                return LocationDispatch(initialFix, false)
            }
            return null
        }
        val final = age >= LocationPolicy.FINAL_DEADLINE_MS
        val candidate = if (final) policy.best(nowMs) else policy.stable(nowMs)
        val old = initialFix
        val improved = candidate != null && (old == null ||
            (candidate.accuracyM <= old.accuracyM * 0.6f && old.accuracyM - candidate.accuracyM >= 5f))
        if (improved) {
            finished = true
            return LocationDispatch(candidate, true)
        }
        if (final) finished = true
        return null
    }

    fun cancel() { finished = true }
}

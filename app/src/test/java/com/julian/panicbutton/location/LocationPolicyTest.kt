package com.julian.panicbutton.location

import org.junit.Assert.*
import org.junit.Test

class LocationPolicyTest {
    private fun fix(time: Long, accuracy: Float = 8f) = GeoFix(39.47, -0.37, accuracy, 1_800_000_000_000L, time, "gps")

    @Test fun rejectsOldCachedReading() { assertFalse(LocationPolicy.valid(fix(1000), 10_000, 0)) }
    @Test fun rejectsPreAlertReading() { assertFalse(LocationPolicy.valid(fix(9000), 10_000, 9500)) }
    @Test fun rejectsFutureMonotonicReading() { assertFalse(LocationPolicy.valid(fix(10_001), 10_000, 0)) }
    @Test fun rejectsMockLocation() { assertFalse(LocationPolicy.valid(fix(10_000).copy(mock = true), 10_000, 0)) }
    @Test fun rejectsMissingOrInvalidAccuracy() {
        for (accuracy in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY))
            assertFalse(LocationPolicy.valid(fix(10_000, accuracy), 10_000, 0))
    }
    @Test fun rejectsInvalidCoordinates() {
        assertFalse(LocationPolicy.valid(fix(10_000).copy(latitude = 91.0), 10_000, 0))
        assertFalse(LocationPolicy.valid(fix(10_000).copy(longitude = Double.NaN), 10_000, 0))
    }
    @Test fun acceptsZeroCoordinatesAndFreshReading() {
        assertTrue(LocationPolicy.valid(fix(10_000).copy(latitude = 0.0, longitude = 0.0), 10_000, 0))
    }
    @Test fun staleAccurateFixNeverBeatsFreshCoarseOne() {
        val p = LocationPolicy(0)
        p.offer(fix(1000, 2f), 1000)
        p.offer(fix(10_000, 50f), 10_000)
        assertEquals(50f, p.best(10_000)!!.accuracyM, 0f)
        assertNull(p.best(16_000))
    }
    @Test fun equalAccuracyChoosesNewestReading() {
        val p = LocationPolicy(0)
        p.offer(fix(1000), 1000); p.offer(fix(2000), 2000)
        assertEquals(2000L, p.best(2000)!!.elapsedMs)
    }
    @Test fun newerFixReplacesMoreAccurateButLaggingPoint() {
        val p = LocationPolicy(0)
        p.offer(fix(1000, 2f), 1000)
        p.offer(fix(4500, 15f), 4500)
        assertEquals(4500L, p.best(4500)!!.elapsedMs)
    }
    @Test fun oneGoodFixDoesNotShortCircuitCollection() {
        val t = LocationTimeline(0)
        t.policy.offer(fix(5000), 5000)
        assertNull(t.tick(5000))
        t.policy.offer(fix(6000), 6000)
        assertNotNull(t.tick(6000)?.fix)
    }
    @Test fun conflictingLocationsDoNotMeetStableTarget() {
        val p = LocationPolicy(0)
        p.offer(fix(4000), 4000)
        p.offer(fix(5000, 5f).copy(latitude = 40.0), 5000)
        assertNull(p.stable(5000))
    }
    @Test fun repeatsFromSameInstantAreNotIndependentFixes() {
        val p = LocationPolicy(0)
        p.offer(fix(5000), 5000)
        p.offer(fix(5000).copy(provider = "fused"), 5000)
        assertNull(p.stable(5000))
    }
    @Test fun deadlineSendsFreshCoarseLocation() {
        val t = LocationTimeline(0)
        t.policy.offer(fix(29_000, 100f), 29_000)
        val out = t.tick(30_000)!!
        assertFalse(out.update)
        assertEquals(100f, out.fix!!.accuracyM, 0f)
    }
    @Test fun deadlineNeverUsesExpiredBestFix() {
        val t = LocationTimeline(0)
        t.policy.offer(fix(1000), 1000)
        assertNull(t.tick(30_000)!!.fix)
    }
    @Test fun sendsAlertWithoutFixAndDoesNotWaitIndefinitely() {
        val t = LocationTimeline(0)
        assertNull(t.tick(29_999))
        assertNull(t.tick(30_000)!!.fix)
        assertNull(t.tick(90_000))
        assertTrue(t.finished)
    }
    @Test fun lateLocationCanProduceOneUpdate() {
        val t = LocationTimeline(0)
        t.tick(30_000)
        t.policy.offer(fix(50_000), 50_000)
        t.policy.offer(fix(51_000), 51_000)
        assertTrue(t.tick(51_000)!!.update)
        assertTrue(t.finished)
        assertNull(t.tick(60_000))
    }
    @Test fun finalCoarseLocationIsBetterThanNoLocation() {
        val t = LocationTimeline(0)
        t.tick(30_000)
        t.policy.offer(fix(89_000, 60f), 89_000)
        assertTrue(t.tick(90_000)!!.update)
    }
    @Test fun substantialImprovementSendsOnlyOneUpdate() {
        val t = LocationTimeline(0)
        t.policy.offer(fix(29_000, 50f), 29_000); t.tick(30_000)
        t.policy.offer(fix(40_000, 8f), 40_000)
        t.policy.offer(fix(41_000, 7f), 41_000)
        assertTrue(t.tick(41_000)!!.update)
        t.policy.offer(fix(42_000, 2f), 42_000)
        assertNull(t.tick(42_000))
    }
    @Test fun smallImprovementDoesNotSpamRecipients() {
        val t = LocationTimeline(0)
        t.policy.offer(fix(29_000, 12f), 29_000); t.tick(30_000)
        t.policy.offer(fix(89_000, 10f), 89_000)
        assertNull(t.tick(90_000))
        assertTrue(t.finished)
    }
    @Test fun movementBelowConfiguredThresholdDoesNotTriggerUpdate() {
        val a=fix(10_000, 8f)
        val b=a.copy(latitude=a.latitude+0.0005, elapsedMs=11_000) // about 56 m
        assertFalse(LocationPolicy.significantMovement(a,b))
    }
    @Test fun clearMovementOverThresholdTriggersUpdate() {
        val a=fix(10_000, 8f)
        val b=a.copy(latitude=a.latitude+0.0020, elapsedMs=11_000) // about 222 m
        assertTrue(LocationPolicy.significantMovement(a,b))
    }
    @Test fun poorAccuracyRaisesMovementThresholdToAvoidFalseTrackingSms() {
        val a=fix(10_000, 120f)
        val b=a.copy(latitude=a.latitude+0.0018, accuracyM=120f, elapsedMs=11_000) // about 200 m, uncertainty sum 240 m
        assertFalse(LocationPolicy.significantMovement(a,b))
    }
    @Test fun majorAccuracyImprovementCountsEvenWithoutMovement() {
        assertTrue(LocationPolicy.significantAccuracyImprovement(400f,30f))
        assertTrue(LocationPolicy.significantAccuracyImprovement(30f,15f))
        assertFalse(LocationPolicy.significantAccuracyImprovement(30f,24f))
        assertFalse(LocationPolicy.significantAccuracyImprovement(12f,7f)) // only 5 m absolute improvement
    }

    @Test fun cancelPreventsAllDispatches() {
        val t = LocationTimeline(0)
        t.cancel()
        assertNull(t.tick(30_000))
    }
}

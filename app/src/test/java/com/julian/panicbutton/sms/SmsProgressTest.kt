package com.julian.panicbutton.sms

import com.julian.panicbutton.alert.AlertPolicy
import com.julian.panicbutton.alert.SmsJob
import org.junit.Assert.*
import org.junit.Test

class SmsProgressTest {
    private fun job(parts:Int=1)=SmsJob("id","Familiar","+34611111111","Help",state="SUBMITTING",attempts=1,parts=parts)
    private fun sent(j:SmsJob,part:Int,code:Int,mayRetry:Boolean=true)=SmsProgress.sent(j,part,code,-1,setOf(2,4),5_000,mayRetry,emptySet(),setOf(4))
    @Test fun multipartIsNotSentOrDeliveredUntilEveryPartIsConfirmed() {
        val j=job(2); sent(j,0,-1); assertEquals("SUBMITTING",j.state)
        sent(j,1,-1); assertEquals("SENT",j.state)
        SmsProgress.delivered(j,0); assertEquals("SENT",j.state)
        SmsProgress.delivered(j,1); assertEquals("DELIVERED",j.state)
    }
    @Test fun deliveredCanArriveBeforeSentWithoutDowngradingTheResult() {
        val j=job(); SmsProgress.delivered(j,0); sent(j,0,-1); assertEquals("DELIVERED",j.state)
    }
    @Test fun noServicePreservesTheMessageForRecoveryInsteadOfExhaustingQuickly() {
        val j=job(); sent(j,0,4); assertEquals("WAITING_SERVICE",j.state); assertTrue(j.waitingForService)
        assertEquals(5_000L+AlertPolicy.SERVICE_RECHECK_MS,j.dueAge)
    }
    @Test fun aNoServiceFailureAfterTheHardBudgetDoesNotLoopForever() {
        val j=job().apply { attempts=AlertPolicy.MAX_SMS_ATTEMPTS }; sent(j,0,4); assertEquals("FAILED",j.state)
    }
    @Test fun otherTransientFailuresUseLongerBoundedBackoff() {
        val j=job(); SmsProgress.sent(j,0,2,-1,setOf(2),5_000,true); assertEquals("QUEUED",j.state); assertEquals(20_000L,j.dueAge)
        val fourth=job().apply { attempts=4 }; SmsProgress.sent(fourth,0,2,-1,setOf(2),5_000,true); assertEquals("QUEUED",fourth.state); assertEquals(305_000L,fourth.dueAge)
        val final=job().apply { attempts=5 }; SmsProgress.sent(final,0,2,-1,setOf(2),5_000,true); assertEquals("FAILED",final.state)
    }
    @Test fun unknownOrPermanentFailureDoesNotRetryAutomatically() {
        val j=job(); sent(j,0,1); assertEquals("FAILED",j.state)
        val mixed=job(2); sent(mixed,0,2); sent(mixed,1,1); assertEquals("FAILED",mixed.state)
    }
    @Test fun cancellationPreventsSchedulingAFurtherRetry() {
        val j=job(); sent(j,0,4,false); assertEquals("FAILED",j.state)
    }
    @Test fun duplicateReportsDoNotChangeTheFirstRecordedResult() {
        val j=job(); sent(j,0,-1); assertFalse(sent(j,0,4)); assertEquals("SENT",j.state)
    }
    @Test fun aMissingCallbackGetsExactlyOneSafetyRetry() {
        val j=job(); assertFalse(SmsProgress.timeout(j,59_999,true)); assertTrue(SmsProgress.timeout(j,60_000,true))
        assertEquals("QUEUED",j.state); assertEquals(1,j.unknownRetries)
        assertEquals(60_000L+AlertPolicy.UNKNOWN_RETRY_DELAY_MS,j.dueAge)
        j.state="SUBMITTING"; j.submittedAge=j.dueAge; j.attempts=2
        assertTrue(SmsProgress.timeout(j,j.submittedAge+AlertPolicy.SMS_CALLBACK_TIMEOUT_MS,true))
        assertEquals("UNKNOWN",j.state); assertEquals(1,j.unknownRetries)
    }
    @Test fun inactiveAlertDoesNotScheduleUnknownRetry() {
        val j=job(); assertTrue(SmsProgress.timeout(j,60_000,false)); assertEquals("UNKNOWN",j.state); assertEquals(0,j.unknownRetries)
    }
    @Test fun exceptionUsesTheSameSingleSafetyRetryBudget() {
        val j=job(); SmsProgress.submissionUnknown(j,10_000,true)
        assertEquals("QUEUED",j.state); assertEquals(1,j.unknownRetries)
        j.state="SUBMITTING"; j.attempts=2; SmsProgress.submissionUnknown(j,100_000,true)
        assertEquals("UNKNOWN",j.state)
    }
    @Test fun invalidPartNumbersCannotCompleteAMessage() {
        val j=job(); sent(j,-1,-1); SmsProgress.delivered(j,9); assertEquals("SUBMITTING",j.state)
    }
    @Test fun explicitCallBlockingWaitsForTheLineWithoutBlindRetries() {
        val j=job()
        SmsProgress.sent(j,0,101,-1,setOf(101),5_000,true,setOf(101),emptySet())
        assertEquals("QUEUED",j.state); assertTrue(j.waitForCallEnd); assertEquals(20_000L,j.dueAge)
    }
}

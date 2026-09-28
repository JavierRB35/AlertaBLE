package com.julian.panicbutton.validation

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.julian.panicbutton.alert.*
import com.julian.panicbutton.model.PanicContact
import com.julian.panicbutton.data.RuntimeStorage
import org.junit.Assert.*
import org.junit.Test

class JournalContractTest {
    class MemoryPrefs:SharedPreferences {
        val values=mutableMapOf<String,Any?>(); var failCommit=false
        override fun getAll():Map<String,*> = values.toMap()
        override fun getString(k:String?,d:String?):String? = values[k] as? String ?: d
        @Suppress("UNCHECKED_CAST") override fun getStringSet(k:String?,d:MutableSet<String>?):MutableSet<String>? = (values[k] as? Set<String>)?.toMutableSet() ?: d
        override fun getInt(k:String?,d:Int)=values[k] as? Int ?: d
        override fun getLong(k:String?,d:Long)=values[k] as? Long ?: d
        override fun getFloat(k:String?,d:Float)=values[k] as? Float ?: d
        override fun getBoolean(k:String?,d:Boolean)=values[k] as? Boolean ?: d
        override fun contains(k:String?)=values.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l:SharedPreferences.OnSharedPreferenceChangeListener?)=Unit
        override fun unregisterOnSharedPreferenceChangeListener(l:SharedPreferences.OnSharedPreferenceChangeListener?)=Unit
        override fun edit():SharedPreferences.Editor=object:SharedPreferences.Editor {
            val updates=mutableMapOf<String,Any?>(); var clear=false
            override fun putString(k:String?,v:String?)=apply { updates[k!!]=v }
            override fun putStringSet(k:String?,v:MutableSet<String>?)=apply { updates[k!!]=v }
            override fun putInt(k:String?,v:Int)=apply { updates[k!!]=v }
            override fun putLong(k:String?,v:Long)=apply { updates[k!!]=v }
            override fun putFloat(k:String?,v:Float)=apply { updates[k!!]=v }
            override fun putBoolean(k:String?,v:Boolean)=apply { updates[k!!]=v }
            override fun remove(k:String?)=apply { updates[k!!]=null }
            override fun clear()=apply { clear=true }
            override fun commit():Boolean { if(failCommit) return false; if(clear) values.clear(); updates.forEach { (k,v)-> if(v==null) values.remove(k) else values[k]=v }; return true }
            override fun apply() { commit() }
        }
    }
    class TestContext(val prefs:MemoryPrefs=MemoryPrefs()):ContextWrapper(null) {
        override fun getSharedPreferences(name:String?,mode:Int):SharedPreferences=prefs
        override fun createDeviceProtectedStorageContext():Context=this
        override fun getSystemService(name:String):Any?=null
        override fun getSystemServiceName(serviceClass:Class<*>):String?=Context.USER_SERVICE
    }
    private fun alert()=AlertRecord("alert-id","Botón Papá",123,456,5,
        listOf(PanicContact("María","+34611111111"),PanicContact("Casa","+34961234567")),true,true,3,7,"sim-handle",emergencyText="Texto guardado")

    @Test fun pendingRequestsSurviveAStoreRecreation() {
        val c=TestContext(); val a=alert(); a.status="OPEN"; a.enqueue("Alerta con ubicación ñ")
        a.sms[0].apply { state="SUBMITTING"; attempts=2; parts=2; sent[0]=-1; delivered.add(0); submittedAge=8_000; waitForCallEnd=true; unknownRetries=1 }
        AlertStore(c).save(a)
        val restored=AlertStore(c).load()!!
        assertEquals("OPEN",restored.status); assertEquals(2,restored.sms.size); assertEquals(3,restored.callRounds)
        assertEquals("SUBMITTING",restored.sms[0].state); assertEquals(2,restored.sms[0].attempts)
        assertEquals(-1,restored.sms[0].sent[0]); assertEquals(setOf(0),restored.sms[0].delivered); assertEquals(1,restored.sms[0].unknownRetries)
        assertEquals("+34961234567",restored.sms[1].phone); assertEquals("Alerta con ubicación ñ",restored.sms[1].body)
        assertEquals("Botón Papá",restored.source); assertEquals("Texto guardado",restored.emergencyText)
    }

    @Test fun everyQueuedMessageTargetsEveryActiveContactSnapshot() {
        val a=alert(); a.prepareInitial(); assertEquals(2,a.sms.size)
        assertEquals(setOf("+34611111111","+34961234567"),a.sms.map { it.phone }.toSet())
        a.enqueue("Ubicación"); assertEquals(4,a.sms.size)
        assertEquals(2,a.sms.count { it.phone=="+34611111111" }); assertEquals(2,a.sms.count { it.phone=="+34961234567" })
    }

    @Test fun retriggerFlagSurvivesTheJournalAndChangesTheInitialMessage() {
        val c=TestContext(); val a=AlertRecord("repeat","Botón Mamá",123,456,5,
            listOf(PanicContact("María","+34611111111")),false,true,2,retriggered=true)
        a.prepareInitial(); AlertStore(c).save(a)
        val restored=AlertStore(c).load()!!
        assertTrue(restored.retriggered); assertTrue(restored.sms.first().body.contains("ALERTA REITERADA"))
    }


    @Test fun retriggerHistoryAndLatestSourceSurviveTheJournal() {
        val c=TestContext(); val a=alert()
        a.latestSource="Botón Mamá"; a.retriggered=true; a.retriggerCount=1
        a.triggerHistory.add("0|Botón Papá"); a.triggerHistory.add("65000|Botón Mamá")
        AlertStore(c).save(a)
        val restored=AlertStore(c).load()!!
        assertEquals("Botón Mamá",restored.latestSource)
        assertEquals(listOf("0|Botón Papá","65000|Botón Mamá"),restored.triggerHistory)
    }

    @Test fun firstSmsIsReadyAtCreationAndRestoringDoesNotEnqueueDuplicates() {
        val c=TestContext(); val a=alert(); a.prepareInitial(); assertEquals("OPEN",a.status); assertEquals(2,a.sms.size)
        AlertStore(c).save(a); val restored=AlertStore(c).load()!!; restored.prepareInitial(); assertEquals(2,restored.sms.size)
    }

    @Test fun locationTrackingCheckpointPersistsAcrossServiceRecreation() {
        val c=TestContext(); val a=alert()
        a.lastLocationLat=39.470123; a.lastLocationLon=-0.370456; a.lastLocationAccuracyM=14f
        a.lastLocationSentAge=240_000; a.locationMessages=2
        a.automationUntilAge=1_800_000; a.trackingUntilAge=7_200_000; a.followUpStarted=true
        a.enqueue("Ubicación seguimiento", trackingOnly=true)
        AlertStore(c).save(a)
        val restored=AlertStore(c).load()!!
        assertEquals(39.470123,restored.lastLocationLat!!,0.0)
        assertEquals(-0.370456,restored.lastLocationLon!!,0.0)
        assertEquals(14f,restored.lastLocationAccuracyM!!,0f)
        assertEquals(240_000L,restored.lastLocationSentAge); assertEquals(2,restored.locationMessages)
        assertEquals(1_800_000L,restored.automationUntilAge); assertEquals(7_200_000L,restored.trackingUntilAge); assertTrue(restored.followUpStarted)
        assertTrue(restored.sms.last().trackingOnly)
    }

    @Test fun callProgressIsRoundAgnosticAndPersists() {
        val c=TestContext(); val a=alert(); a.callIndex=4; a.callPhase="IN_CALL"; AlertStore(c).save(a)
        val restored=AlertStore(c).load()!!; assertEquals(4,restored.callIndex); assertEquals("IN_CALL",restored.callPhase); assertEquals(0,restored.currentContactIndex())
        restored.finishCall(20_000); assertEquals(5,restored.callIndex); assertEquals(25_000L,restored.callSinceAge)
    }

    @Test fun phaseTransitionStopsGeneralSmsButKeepsLocationQueued() {
        val a=alert(); a.prepareInitial(); a.enqueue("Ubicación", trackingOnly=true)
        a.sms[0].state="SENT"; a.stopFullPhaseQueued("Solo ubicación")
        assertEquals("SENT",a.sms[0].state); assertEquals("STOPPED",a.sms[1].state)
        assertTrue(a.sms.takeLast(2).all { it.state=="QUEUED" && it.trackingOnly })
        a.stopQueued("Cancelado"); assertTrue(a.sms.takeLast(2).all { it.state=="STOPPED" })
    }

    @Test fun failedCommitIsReportedBeforeNetworkSubmissionCanContinue() {
        val c=TestContext(); c.prefs.failCommit=true
        assertThrows(IllegalStateException::class.java) { AlertStore(c).save(alert()) }; assertNull(AlertStore(c).load())
    }

    @Test fun bootMigrationPreservesNewerRuntimeDataAndExcludesHistory() {
        val old=MemoryPrefs(); old.values.putAll(mapOf("monitoring_v3" to true,"contacts" to "old contacts","logs" to "private history"))
        val device=MemoryPrefs(); device.values["contacts"]="new contacts"
        RuntimeStorage.migrate(old,device,setOf("logs"))
        assertTrue(device.getBoolean("monitoring_v3",false)); assertEquals("new contacts",device.getString("contacts",null))
        assertFalse(device.contains("logs")); assertTrue(device.getBoolean("storage_migrated_v4",false))
    }

    @Test fun migrationFailureDoesNotClaimBootReadiness() {
        val device=MemoryPrefs(); device.failCommit=true
        assertThrows(IllegalStateException::class.java) { RuntimeStorage.migrate(MemoryPrefs(),device,emptySet()) }
        assertFalse(device.getBoolean("storage_migrated_v4",false))
    }
}

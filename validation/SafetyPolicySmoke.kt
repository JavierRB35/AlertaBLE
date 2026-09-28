package com.julian.panicbutton.validation

import com.julian.panicbutton.alert.AlertPolicy
import com.julian.panicbutton.alert.SmsJob
import com.julian.panicbutton.ble.BthomeParser
import com.julian.panicbutton.ble.ButtonHealthPolicy
import com.julian.panicbutton.location.GeoFix
import com.julian.panicbutton.location.LocationPolicy
import com.julian.panicbutton.sms.SmsProgress

private fun checkThat(value:Boolean, message:String) { if(!value) error(message) }

fun main() {
    checkThat(AlertPolicy.WINDOW_MS == 30*60_000L, "fase completa")
    checkThat(AlertPolicy.TRACKING_WINDOW_MS == 2*60*60_000L, "seguimiento de dos horas")
    checkThat(AlertPolicy.mayAutomate(29*60_000L,"OPEN"), "fase completa activa")
    checkThat(!AlertPolicy.mayAutomate(30*60_000L,"OPEN"), "fase completa termina a 30 min")
    checkThat(AlertPolicy.mayTrack(119*60_000L,"OPEN"), "seguimiento sigue activo antes de 2 h")
    checkThat(!AlertPolicy.mayTrack(120*60_000L,"OPEN"), "seguimiento termina a 2 h")
    checkThat(!AlertPolicy.mayRetrySms(31*60_000L,"OPEN",30*60_000L,2*60*60_000L,false), "SMS general no revive tras 30 min")
    checkThat(AlertPolicy.mayRetrySms(31*60_000L,"OPEN",30*60_000L,2*60*60_000L,true), "SMS de ubicación sigue permitido tras 30 min")
    checkThat(!AlertPolicy.mayRetrySms(2*60*60_000L,"OPEN",30*60_000L,2*60*60_000L,true), "SMS de ubicación termina a las 2 h")
    checkThat(AlertPolicy.RETRIGGER_COOLDOWN_MS == 60_000L, "antirrafaga")
    checkThat(AlertPolicy.MAX_SMS_ATTEMPTS == 5, "presupuesto SMS")

    val serviceJob=SmsJob("1","Mar","+34611111111","help",state="SUBMITTING",attempts=1,parts=1)
    SmsProgress.sent(serviceJob,0,4,-1,setOf(2,4),5_000,true,emptySet(),setOf(4))
    checkThat(serviceJob.state=="WAITING_SERVICE" && serviceJob.waitingForService, "NO_SERVICE debe esperar cobertura")
    checkThat(serviceJob.attempts==1, "esperar cobertura no debe consumir otro intento")
    checkThat(!AlertPolicy.serviceRetryReady(4_000,60_000,false,true), "ServiceState atrasado no debe quemar reintentos")
    checkThat(AlertPolicy.serviceRetryReady(60_000,60_000,false,true), "el cooldown permite sondeo controlado")
    checkThat(AlertPolicy.serviceRetryReady(5_000,60_000,true,true), "una transicion OUT->IN confirmada puede reactivar antes")
    checkThat(AlertPolicy.serviceRetryDelay(1)==60_000L && AlertPolicy.serviceRetryDelay(2)==120_000L, "backoff inicial de NO_SERVICE")
    checkThat(AlertPolicy.serviceRetryDelay(3)==300_000L && AlertPolicy.serviceRetryDelay(4)==600_000L, "backoff extendido de NO_SERVICE")

    val unknown=SmsJob("2","Mar","+34611111111","help",state="SUBMITTING",attempts=1,parts=1,submittedAge=0)
    checkThat(SmsProgress.timeout(unknown,AlertPolicy.SMS_CALLBACK_TIMEOUT_MS,true), "timeout SMS")
    checkThat(unknown.state=="QUEUED" && unknown.unknownRetries==1, "UNKNOWN debe tener un reintento")
    unknown.state="SUBMITTING"; unknown.attempts=2; unknown.submittedAge=unknown.dueAge
    SmsProgress.timeout(unknown,unknown.submittedAge+AlertPolicy.SMS_CALLBACK_TIMEOUT_MS,true)
    checkThat(unknown.state=="UNKNOWN" && unknown.unknownRetries==1, "UNKNOWN no debe ciclar")
    val expired=SmsJob("3","Mar","+34611111111","help",state="SUBMITTING",attempts=1,parts=1,submittedAge=0)
    SmsProgress.timeout(expired,AlertPolicy.SMS_CALLBACK_TIMEOUT_MS,false)
    checkThat(expired.state=="UNKNOWN", "un SMS expirado debe reconciliarse como UNKNOWN sin reenvio")

    val badBattery=BthomeParser.parseAdvertisement(byteArrayOf(0x40,0x01,0xFF.toByte()))
    checkThat(badBattery!=null && badBattery.batteryObserved && badBattery.batteryPercent==null, "bateria BTHome invalida debe ser desconocida y reconocida como lectura")
    val beacon=BthomeParser.parseAdvertisement(byteArrayOf(0x40,0x01,0x55))
    checkThat(beacon?.batteryObserved==true && beacon.batteryPercent==85 && beacon.event==null, "heartbeat BTHome")
    val identified=BthomeParser.parseAdvertisement(byteArrayOf(0x40,0x01,0x55,0xF0.toByte(),0x17,0x00,0xF2.toByte(),0x01,0x02,0x03))
    checkThat(identified?.deviceTypeId==0x17 && identified.firmwareLabel=="1.2.3", "modelo y firmware Shelly")
    checkThat(ButtonHealthPolicy.BEACON_EXPECTED_MS==12_000L, "periodo beacon SBBT-102C")
    checkThat(ButtonHealthPolicy.signalState(61_000L)==ButtonHealthPolicy.SignalState.DELAYED, "senal retrasada")
    checkThat(ButtonHealthPolicy.signalState(3*60_000L)==ButtonHealthPolicy.SignalState.DEGRADED, "vigilancia degradada")
    checkThat(ButtonHealthPolicy.signalState(5*60_000L)==ButtonHealthPolicy.SignalState.STALE, "senal perdida")

    val age=ButtonHealthPolicy.ageMs(9_000_000,1_000_000,7,8_000_000,900_000,7,1_000,1_000_000+46*60_000L,7)
    checkThat(age==46*60_000L, "heartbeat debe usar reloj monotono dentro del arranque")
    val batteryAge=ButtonHealthPolicy.readingAgeMs(9_000_000,2_000_000,7,1_000,2_120_000,7)
    checkThat(batteryAge==120_000L, "edad de bateria monotona")
    val actualOldSignal=ButtonHealthPolicy.signalAgeMs(9_400_000,999_000,6,10_000_000,2_000,7)
    checkThat(actualOldSignal==600_000L, "el periodo de gracia tras reinicio no debe fingir una recepcion nueva")
    checkThat(!ButtonHealthPolicy.seenThisBoot(999_000,6,7), "una señal del arranque anterior no puede mostrarse como actual")

    checkThat(LocationPolicy.TRACK_UPDATE_MIN_MS==5*60_000L && LocationPolicy.TRACK_ACCURACY_UPDATE_MIN_MS==5*60_000L, "SMS de ubicación limitados a una actualización cada 5 min")

    val old=GeoFix(39.47,-0.37,400f,1_800_000_000_000L,10_000,"gps")
    val better=old.copy(accuracyM=30f,elapsedMs=11_000)
    checkThat(LocationPolicy.significantAccuracyImprovement(old.accuracyM,better.accuracyM), "mejora de precision debe contar sin movimiento")

    println("OK: safety policy smoke tests")
}

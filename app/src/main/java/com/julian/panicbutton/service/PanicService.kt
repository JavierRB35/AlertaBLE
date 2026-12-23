package com.julian.panicbutton.service

import android.Manifest
import android.app.*
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.*
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.julian.panicbutton.MainActivity
import com.julian.panicbutton.R
import com.julian.panicbutton.alert.*
import com.julian.panicbutton.ble.BleScanner
import com.julian.panicbutton.ble.ButtonHealthPolicy
import com.julian.panicbutton.ble.PanicDeviceRegistry
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.guardian.PlainStatus
import com.julian.panicbutton.location.*
import com.julian.panicbutton.sms.*
import com.julian.panicbutton.telecom.AutoAnswer
import com.julian.panicbutton.telecom.CallCascade
import com.julian.panicbutton.setup.SimSelection
import java.util.UUID
import kotlin.math.ceil

class PanicService : Service() {
    companion object {
        const val ARM="arm"; const val SIMULATE="simulate"; const val TRIGGER="trigger"
        const val CANCEL="cancel"; const val DISARM="disarm"; const val RESTORE="restore"
        const val RESTORE_STATUS_NOTIFICATION="restore_status_notification"
        const val CONFIRM_CANCEL="confirm_cancel"
        const val EXTRA_SOURCE="source"; const val EXTRA_ALERT_ID="alert_id"; const val VISIBLE="visible"
        const val EXTRA_IDLE_WATCHDOG="idle_watchdog"
        const val CHANNEL="monitoring_v3"
        const val PROBLEMS_CHANNEL="critical_problems_v1"
        const val EMERGENCY_CHANNEL="emergency_v1"
        private const val SERVICE_NOTIFICATION_ID=102
        private const val EMERGENCY_NOTIFICATION_ID=103
        private const val PROBLEM_NOTIFICATION_ID=202
        private const val BLE_WATCHDOG_STALE_MS = 60_000L
        private const val BLE_REPAIR_COOLDOWN_MS = 60_000L
        private const val BLE_PROACTIVE_REFRESH_MS = 10 * 60_000L
        private const val HEALTH_CHECK_INTERVAL_MS = 30_000L
        private const val STATUS_HEALTH_FRESH_MS = 75_000L
        /** v1.3.1: loop period with no active alert. BLE detection never depends on this loop:
         *  a press starts the service with RESTORE/TRIGGER, which runs a step immediately. */
        const val IDLE_TICK_MS = 5_000L
        const val ACTIVE_TICK_MS = 1_000L
        private var instance:PanicService?=null
        private var lastWakeAttempt = -30_001L
        val running get()=instance!=null
        val armed get()=instance?.store?.monitoringEnabled==true
        val tracking get()=instance?.searching==true
        val simulatingNow get()=instance?.simulating==true
        val busy get()=tracking || simulatingNow
        fun control(context:Context,action:String,expectedAlertId:String?=null) {
            runCatching {
                val settings=SettingsStore(context)
                val wasMonitoring=settings.monitoringEnabled
                var cancelled=false
                var cancelledAlert:AlertRecord?=null
                var staleRequest=false
                AlertStore(context).update { a ->
                    if(a.status in setOf("COUNTDOWN","OPEN","UNRESOLVED") && action in setOf(CANCEL,DISARM)) {
                        if(action==CANCEL && expectedAlertId!=null && a.id!=expectedAlertId) {
                            staleRequest=true
                            return@update
                        }
                        a.status="CANCELLED"
                        a.stopQueued("Pendiente detenido por el usuario")
                        cancelled=true
                        cancelledAlert=a
                    }
                }
                // v1.2.0: contacts already warned are told that the alert was cancelled on the phone.
                cancelledAlert?.let { notifyCancellation(context,it) }
                if(staleRequest) {
                    settings.status="La solicitud de cancelación pertenecía a otra alerta y se ha ignorado"
                    settings.log("Cancelación antigua ignorada: la emergencia activa es distinta")
                    return@runCatching
                }
                if(action==DISARM) {
                    settings.monitoringEnabled=false; settings.smsConsent=false; settings.monitoringStartedWall=0L; settings.monitoringStartedElapsed=-1L; settings.monitoringStartedBoot=-1
                    settings.healthIssueSignature=""; settings.healthAdvisorySignature=""; settings.healthStatus="Supervisión detenida"
                    BleScanner(context).stop()
                    IdleWatchdog.cancel(context)
                    runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(PROBLEM_NOTIFICATION_ID) }
                    if(wasMonitoring) runCatching { com.julian.panicbutton.guardian.GuardianNotifier.onDisarmed(context) }
                }
                if(cancelled || action==DISARM || (action==CANCEL && instance?.simulating==true)) {
                    instance?.releaseSearch(); instance?.cascade?.stopDialing(AlertStore(context).load())
                    instance?.simulating=false; AlertFeedback.stop()
                    runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(EMERGENCY_NOTIFICATION_ID) }
                }
                settings.status=when {
                    action==DISARM -> "Vigilancia desactivada"
                    cancelled -> "Alerta cancelada. Los SMS ya enviados no pueden retirarse"
                    action==CANCEL -> "Prueba cancelada. Los SMS ya enviados y una llamada ya abierta no pueden retirarse"
                    else -> settings.status
                }
                if(action==DISARM || !settings.monitoringEnabled) context.stopService(Intent(context,PanicService::class.java)) else wake(context)
            }.onFailure { issue(context,"No se pudo registrar el cambio. Revisa la alerta") }
        }
        /** Best effort, once per cancellation: only contacts that already had an SMS submitted. */
        private fun notifyCancellation(context:Context,a:AlertRecord) {
            val settings=SettingsStore(context)
            if(!settings.cancelNoticeEnabled) return
            val recipients=a.contacts.filter { c -> a.sms.any { it.phone==c.phone && it.attempts>0 } }
            if(recipients.isEmpty()) return
            val body=AlertMessage.cancelled(a.test,NoticeSms.localTime())
            val sent=recipients.count { NoticeSms.send(context,it.phone,body).isSuccess }
            settings.log("Aviso de cancelación solicitado a $sent de ${recipients.size} contacto${if(recipients.size==1) "" else "s"}")
        }
        fun wake(context:Context) {
            val service=instance
            if(service!=null) { service.handler.post { service.step() }; return }
            val s=SettingsStore(context)
            val now=SystemClock.elapsedRealtime()
            if(!s.monitoringEnabled || !s.smsConsent || now-lastWakeAttempt<30_000) return
            lastWakeAttempt=now
            runCatching { ContextCompat.startForegroundService(context,Intent(context,PanicService::class.java).setAction(RESTORE)) }
                .onFailure { issue(context,"Petición guardada; Android no permitió recuperar el servicio. Abre Alerta BLE") }
        }
        /**
         * Called by [IdleWatchdogReceiver] while the phone may be in deep sleep. A live service
         * is checked synchronously (onReceive and the service handler share the main thread).
         * If the service is gone, it is restored and performs the same check on start.
         */
        fun idleWatchdog(context:Context) {
            val service=instance
            if(service!=null) { service.idleWatchdogCheck(); return }
            val s=SettingsStore(context)
            if(!s.monitoringEnabled || !s.smsConsent) return
            runCatching {
                ContextCompat.startForegroundService(context,Intent(context,PanicService::class.java)
                    .setAction(RESTORE).putExtra(EXTRA_IDLE_WATCHDOG,true))
            }.onFailure { issue(context,"La comprobación periódica no pudo recuperar la vigilancia. Abre Alerta BLE") }
        }
        /**
         * Android 13+ may let the user swipe away an ongoing foreground-service notification.
         * Restore the status card only when THIS service instance is still alive and monitoring is
         * still enabled. Never manufacture a green status from stored preferences alone.
         */
        fun restoreStatusNotification(context:Context) {
            val service=instance ?: return
            service.handler.post {
                if(instance!==service || (!service.store.monitoringEnabled && !service.simulating)) return@post
                service.lastMonitoringNotificationSignature=null
                val nm=service.getSystemService(NotificationManager::class.java)
                runCatching { nm?.notify(SERVICE_NOTIFICATION_ID,service.notification(service.store.status)) }
                service.lastMonitoringNotificationSignature=service.monitoringNotificationSignature()
            }
        }

        fun ensureChannels(context:Context) {
            val nm=context.getSystemService(NotificationManager::class.java) ?: return
            val monitoring=NotificationChannel(CHANNEL,"Vigilancia",NotificationManager.IMPORTANCE_LOW).apply {
                description="Estado permanente y silencioso de AlertaBLE"
                setSound(null,null); enableVibration(false); setShowBadge(false)
            }
            val audio=android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .build()
            val problems=NotificationChannel(PROBLEMS_CHANNEL,"Problemas críticos",NotificationManager.IMPORTANCE_HIGH).apply {
                description="Solo incidencias que pueden impedir o comprometer la función principal"
                enableVibration(true)
                setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,audio)
            }
            val emergency=NotificationChannel(EMERGENCY_CHANNEL,"Emergencias",NotificationManager.IMPORTANCE_HIGH).apply {
                description="Alerta real activada desde un botón o desde la pantalla"
                enableVibration(true)
                setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,audio)
            }
            nm.createNotificationChannels(listOf(monitoring,problems,emergency))
            // v1.1.2 used this broader channel for warnings. The new channel is intentionally
            // restricted to critical problems, so remove the obsolete channel after migration.
            runCatching { nm.deleteNotificationChannel("problems_v3") }
        }
        /** [sound]=true rings again even if an older problem notification is still on screen. */
        fun issue(context:Context,message:String,sound:Boolean=false) {
            val store=SettingsStore(context); store.status=message; store.log(message)
            ensureChannels(context)
            val nm=context.getSystemService(NotificationManager::class.java)
            val open=PendingIntent.getActivity(context,PROBLEM_NOTIFICATION_ID,Intent(context,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            runCatching { nm?.notify(PROBLEM_NOTIFICATION_ID,NotificationCompat.Builder(context,PROBLEMS_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_alert).setColor(ContextCompat.getColor(context,R.color.status_problem))
                .setContentTitle("AlertaBLE necesita atención")
                .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setCategory(NotificationCompat.CATEGORY_ERROR).setPriority(NotificationCompat.PRIORITY_HIGH).setOnlyAlertOnce(!sound)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build()) }
        }
        fun triggerFromBle(context:Context,source:String) {
            val store=SettingsStore(context)
            if(store.monitoringEnabled) {
                if(!store.smsConsent) { store.log("Pulsación detectada, pero la vigilancia real no tiene consentimiento activo"); return }
                runCatching {
                    val a=createAlert(context,source,false) ?: return
                    // Submit the basic alert before service startup, scanning, GPS or audio preparation.
                    SmsSender(context).dispatch(a)
                    ContextCompat.startForegroundService(context,Intent(context,PanicService::class.java).setAction(RESTORE))
                }.onFailure {
                    fallbackSms(context)
                    issue(context,"Vigilancia interrumpida. Se ha intentado el SMS básico; abre la app para recuperar llamadas y ubicación")
                }
            } else {
                // Test mode is intentionally end-to-end while the app is open: the same SMS/call/location
                // chain runs, but AlertRecord.test makes every SMS clearly say PRUEBA / NO ES EMERGENCIA.
                runCatching {
                    ContextCompat.startForegroundService(context,Intent(context,PanicService::class.java)
                        .setAction(SIMULATE).putExtra(EXTRA_SOURCE,source).putExtra(VISIBLE,true))
                }.onFailure {
                    store.status="No se pudo iniciar la prueba completa desde el botón. Abre AlertaBLE y revisa permisos"
                    store.log(store.status)
                }
            }
        }
        private fun fallbackSms(context:Context) {
            // A service startup restriction must not block the initial SMS.
            runCatching {
                val settings=SettingsStore(context)
                if(!settings.monitoringEnabled || !settings.smsConsent) return@runCatching
                val journal=AlertStore(context); val a=journal.load() ?: return@runCatching
                val age=a.age(context)
                if((a.status=="COUNTDOWN" && age in 0 until AlertPolicy.WINDOW_MS) || (a.status=="OPEN" && a.automating(context))) {
                    a.prepareInitial(); journal.save(a)
                }
                SmsSender(context).dispatch(a)
            }
        }
        // Compatibility wrapper retained for the frozen regression/audit battery.
        // Runtime code selects PRUEBA/ALERTA explicitly through the 3-argument overload below.
        private fun createAlert(context:Context,source:String):AlertRecord? =
            createAlert(context,source,SettingsStore(context).testLabel)

        private fun createAlert(context:Context,source:String,testMode:Boolean):AlertRecord? {
            val settings=SettingsStore(context); val journal=AlertStore(context)
            val current=journal.load()
            if(current!=null) {
                val age=current.age(context)
                val currentActive=(current.status=="COUNTDOWN" && age in 0 until AlertPolicy.WINDOW_MS) ||
                    (current.status=="OPEN" && current.tracking(context))
                if(currentActive) when(AlertModePolicy.transition(current.test,testMode)) {
                    AlertModePolicy.Transition.CLOSE_TEST_AND_CREATE_REAL -> {
                        current.status="CANCELLED"
                        current.stopQueued("Prueba cerrada al iniciar una emergencia real")
                        journal.save(current)
                        settings.log("Prueba persistida cerrada antes de crear una ALERTA real")
                    }
                    AlertModePolicy.Transition.REJECT_TEST -> {
                        settings.status="Existe una alerta real activa; no se inicia una prueba"
                        settings.log(settings.status)
                        return null
                    }
                    AlertModePolicy.Transition.REUSE -> {
                    val sinceLast=(age-current.lastTriggerAge).coerceAtLeast(0L)
                    if(sinceLast < AlertPolicy.RETRIGGER_COOLDOWN_MS) {
                        settings.log("Pulsación adicional de $source dentro de ${AlertPolicy.RETRIGGER_COOLDOWN_MS/1000} s · se mantiene la alerta actual para evitar duplicados")
                        current.prepareInitial(); journal.save(current); return current
                    }
                    current.retriggered=true
                    current.retriggerCount++
                    current.lastTriggerAge=age
                    current.latestSource=source
                    current.triggerHistory.add("$age|${source.trim().take(60)}")
                    while(current.triggerHistory.size>20) current.triggerHistory.removeAt(0)
                    current.automationUntilAge=maxOf(current.automationUntilAge, age+AlertPolicy.WINDOW_MS)
                    current.trackingUntilAge=maxOf(current.trackingUntilAge, age+AlertPolicy.TRACKING_WINDOW_MS)
                    current.followUpStarted=false
                    current.extraRounds=0; current.noAnswerStage=0
                    current.plannedCallRounds += current.callRounds
                    // v1.2.0: a new press means help is still needed, so an earlier OK no longer stops calls.
                    if(current.acknowledged) {
                        settings.log("Nueva pulsación tras la respuesta de ${current.acknowledgedBy} · se reanudan las llamadas")
                        current.clearAcknowledgement()
                        if(current.callPhase=="ACKNOWLEDGED") current.callPhase="READY"
                    }
                    current.enqueue(AlertMessage.initial(source,current.test,current.emergencyText,true,current.ackHint,current.callbackPhone))
                    current.locationDone=false
                    current.locationWaitingForAvailability=false
                    current.feedbackIssued=false
                    if(current.callPhase=="EXHAUSTED") {
                        current.callPhase="READY"
                        current.callSinceAge=maxOf(current.callSinceAge,age+AlertPolicy.CALL_GAP_MS)
                    }
                    settings.log("ALERTA REITERADA por $source · se conservan avisos previos y la secuencia continúa desde el contacto pendiente")
                    journal.save(current); return current
                    }
                }
            }
            val contacts=settings.contacts().filter { it.enabled }.mapNotNull { c ->
                AlertMessage.normalizePhone(c.phone)?.let { c.copy(phone=it) }
            }.distinctBy { it.phone }
            if(contacts.isEmpty()) {
                if(testMode) {
                    settings.status="No hay destinatarios válidos para la prueba"
                    settings.log(settings.status)
                } else issue(context,"No hay destinatarios válidos para la alerta")
                return null
            }
            if(contacts.size!=settings.contacts().count { it.enabled }) settings.log("Se omiten destinatarios inválidos o duplicados; se avisa al resto")
            val a=AlertRecord(
                UUID.randomUUID().toString(), source,
                System.currentTimeMillis(), SystemClock.elapsedRealtime(), AlertRecord.bootCount(context), contacts,
                testMode, settings.callsEnabled, settings.callRounds, SimSelection.sms(context),
                runCatching { SimSelection.call(context)?.let { SimSelection.key(it) } }.getOrNull() ?: settings.callSim,
                voiceEnabled=settings.voiceEnabled, emergencyText=settings.emergencyText,
                callMaxMs=com.julian.panicbutton.telecom.CallLimitPolicy.limitMs(settings.callMaxMinutes),
                // Only invite an OK reply when this phone can actually read it.
                ackHint=settings.smsAckEnabled && ContextCompat.checkSelfPermission(context,Manifest.permission.RECEIVE_SMS)==PackageManager.PERMISSION_GRANTED,
                callbackPhone=AlertMessage.callbackPhone(settings.callOriginPhone,settings.smsOriginPhone),
                homeAddress=settings.homeAddress
            )
            a.lastTriggerAge=0L
            a.latestSource=source
            a.triggerHistory.add("0|${source.trim().take(60)}")
            a.automationUntilAge=AlertPolicy.WINDOW_MS
            a.trackingUntilAge=AlertPolicy.TRACKING_WINDOW_MS
            a.followUpStarted=false
            a.plannedCallRounds=a.callRounds
            a.prepareInitial()
            journal.save(a); return a
        }
    }
    private lateinit var store:SettingsStore
    private lateinit var cascade:CallCascade
    private lateinit var autoAnswer:AutoAnswer
    private val handler=Handler(Looper.getMainLooper())
    private var collector:PreciseLocationCollector?=null
    private var collectorIntervalMs=0L
    private var timeline:LocationTimeline?=null
    private var collectingId=""
    private var searchStartedElapsed=0L
    private var searching=false
    private var simulating=false
    private var locationForeground=false
    private var wakeLock:PowerManager.WakeLock?=null
    private var automationWakeLock:PowerManager.WakeLock?=null
    private var automationWakeAlertId=""
    private var automationWakeUntilAge=0L
    // Deep-sleep supervision (v1.1.9): see IdleWatchdog.
    private var idleWatchdogWakeLock:PowerManager.WakeLock?=null
    private var healthDeferredUntil=0L
    private val idleWatchdogSettled=Runnable {
        healthDeferredUntil=0L
        lastHealthCheck=-(HEALTH_CHECK_INTERVAL_MS+1L)
        step()
        releaseIdleWatchdogWake()
    }
    // Android 13+ lets the user dismiss a foreground-service notification. Do not repost
    // the quiet surveillance card on every 1 s service tick. A user swipe is handled by the
    // notification deleteIntent and is restored only while this live service is still monitoring.
    private var lastMonitoringNotificationSignature:String?=null
    private var lastScanAttempt=-30_001L
    private var lastLiveScanAttempt=-30_001L
    private var lastBleRepairAttempt=-60_001L
    private var lastProactiveBleRefresh=SystemClock.elapsedRealtime()
    private var lastWatchdogLogElapsed=-5 * 60_000L
    private var lastHealthCheck=-(HEALTH_CHECK_INTERVAL_MS+1L)
    private val bluetoothReceiver=RecoveryReceiver()
    private var bluetoothReceiverRegistered=false
    private var idleTick=false
    private val tick=object:Runnable { override fun run() { step(); handler.postDelayed(this,if(idleTick) IDLE_TICK_MS else ACTIVE_TICK_MS) } }
    override fun onCreate() {
        super.onCreate(); store=SettingsStore(this); cascade=CallCascade(this); autoAnswer=AutoAnswer(this); instance=this
        ensureChannels(this)
        runCatching {
            val filter=android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(Intent.ACTION_USER_UNLOCKED) }
            ContextCompat.registerReceiver(this,bluetoothReceiver,filter,ContextCompat.RECEIVER_EXPORTED)
            bluetoothReceiverRegistered=true
        }.onFailure { store.log("No se pudo observar el estado de Bluetooth") }
    }
    private fun has(p:String)=ContextCompat.checkSelfPermission(this,p)==PackageManager.PERMISSION_GRANTED
    private fun foreground(visible:Boolean):Boolean {
        val deviceType=if(Build.VERSION.SDK_INT<31 || has(Manifest.permission.BLUETOOTH_SCAN) || has(Manifest.permission.BLUETOOTH_CONNECT))
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        val locationOn=getSystemService(android.location.LocationManager::class.java)?.let {
            androidx.core.location.LocationManagerCompat.isLocationEnabled(it)
        }==true
        val wantsLocation=locationOn && has(Manifest.permission.ACCESS_COARSE_LOCATION) &&
            (locationForeground || visible || Build.VERSION.SDK_INT<29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        val types=deviceType or if(wantsLocation) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        return try {
            if(Build.VERSION.SDK_INT>=29) {
                check(types!=0)
                try { startForeground(SERVICE_NOTIFICATION_ID,notification("Comprobando vigilancia"),types); lastMonitoringNotificationSignature=monitoringNotificationSignature(); locationForeground=wantsLocation }
                catch(e:Exception) {
                    if(deviceType==0) throw e
                    // GPS restrictions must not stop Bluetooth and basic communication.
                    startForeground(SERVICE_NOTIFICATION_ID,notification("Vigilancia con ubicación pendiente"),deviceType)
                    lastMonitoringNotificationSignature=monitoringNotificationSignature()
                    locationForeground=false
                    store.locationStatus="Ubicación en segundo plano no disponible; se mantiene el aviso básico"
                }
            } else { startForeground(SERVICE_NOTIFICATION_ID,notification("Comprobando vigilancia")); lastMonitoringNotificationSignature=monitoringNotificationSignature(); locationForeground=wantsLocation }
            true
        } catch(e:Exception) {
            fallbackSms(this)
            issue(this,"No se pudo iniciar la vigilancia. Se intentará el SMS básico si hay una alerta pendiente. Revisa Configuración")
            stopSelf(); false
        }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(!foreground(intent?.getBooleanExtra(VISIBLE,false)==true)) return START_NOT_STICKY
        when(intent?.action) {
            DISARM -> {
                store.monitoringEnabled=false; store.smsConsent=false; store.monitoringStartedWall=0L; store.monitoringStartedElapsed=-1L; store.monitoringStartedBoot=-1
                store.healthIssueSignature=""; store.healthAdvisorySignature=""; store.healthStatus="Supervisión detenida"
                cancel(); BleScanner(this).stop(); IdleWatchdog.cancel(this); stopSelf(); return START_NOT_STICKY
            }
            CANCEL -> cancel()
            ARM -> if(store.smsConsent) {
                // Test state is persisted in the alert journal, not only in the in-memory
                // `simulating` flag. A process death must never leave a PRUEBA session that a
                // later real activation could inherit.
                var closedPersistedTest=false
                AlertStore(this).update { a ->
                    if(a.test && a.status in setOf("COUNTDOWN","OPEN","UNRESOLVED")) {
                        a.status="CANCELLED"
                        a.stopQueued("Prueba cerrada al activar vigilancia real")
                        closedPersistedTest=true
                    }
                }
                if(closedPersistedTest) {
                    simulating=false
                    AlertFeedback.stop()
                    runCatching { getSystemService(NotificationManager::class.java)?.cancel(EMERGENCY_NOTIFICATION_ID) }
                    store.log("Prueba pendiente cerrada antes de activar la vigilancia real")
                }
                SimSelection.pinDefaults(this)
                if(!store.monitoringEnabled) runCatching { com.julian.panicbutton.guardian.GuardianNotifier.onArmed(this) }
                if(!store.monitoringEnabled || store.monitoringStartedWall<=0L) {
                    store.monitoringStartedWall=System.currentTimeMillis()
                    store.monitoringStartedElapsed=SystemClock.elapsedRealtime()
                    store.monitoringStartedBoot=AlertRecord.bootCount(this)
                }
                store.monitoringEnabled=true; store.healthIssueSignature=""; store.healthAdvisorySignature=""
                store.healthLastCheckedElapsed=-1L; store.healthLastCheckedBoot=-1; store.healthStatus="Supervisión pendiente de verificar"
                store.log("Vigilancia solicitada. SMS ${if(store.callsEnabled) "y llamadas" else "sin llamadas"}")
            }
            TRIGGER -> if(store.monitoringEnabled && store.smsConsent) createAlert(this,intent.getStringExtra(EXTRA_SOURCE) ?: "Pantalla",false)
            SIMULATE -> {
                if(!store.monitoringEnabled) {
                    val source=intent.getStringExtra(EXTRA_SOURCE) ?: "Botón de pantalla"
                    val a=createAlert(this,source,true)
                    if(a!=null) {
                        simulating=true
                        SmsSender(this).dispatch(a)
                        store.lastFullTestWall=System.currentTimeMillis()
                        store.log("PRUEBA completa iniciada por $source · SMS, ubicación y llamadas reales con etiqueta PRUEBA")
                    }
                }
            }
        }
        if(!store.monitoringEnabled && !simulating) { stopSelf(); return START_NOT_STICKY }
        if(store.monitoringEnabled) {
            val boot=AlertRecord.bootCount(this)
            if(store.monitoringStartedWall<=0L || store.monitoringStartedBoot!=boot) {
                store.monitoringStartedWall=System.currentTimeMillis(); store.monitoringStartedElapsed=SystemClock.elapsedRealtime(); store.monitoringStartedBoot=boot
            }
        }
        handler.removeCallbacks(tick); handler.post(tick)
        if(store.monitoringEnabled) {
            IdleWatchdog.schedule(this)
            if(intent?.getBooleanExtra(EXTRA_IDLE_WATCHDOG,false)==true) idleWatchdogCheck()
        }
        if(store.monitoringEnabled) store.recoveryStatus=if(com.julian.panicbutton.data.RuntimeStorage.unlocked(this))
            "Servicio iniciado con el teléfono desbloqueado. Comprueba la recepción con el botón" else
            "Servicio iniciado antes del primer desbloqueo. La recepción, SIM y Bluetooth requieren comprobación"
        return START_STICKY
    }
    /**
     * An already acquired LOCATION foreground-service session remains usable with foreground
     * ("while in use") location permission. ACCESS_BACKGROUND_LOCATION is only needed here to
     * acquire/recover that capability from background, not to keep a valid foreground session.
     */
    private fun locationProviderAndPermissionAvailable():Boolean {
        val locationOn=getSystemService(android.location.LocationManager::class.java)?.let {
            androidx.core.location.LocationManagerCompat.isLocationEnabled(it)
        }==true
        return locationOn && has(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun locationCapabilityAvailable():Boolean {
        if(!locationProviderAndPermissionAvailable()) return false
        return locationForeground || Build.VERSION.SDK_INT<29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }

    /** Upgrade the already running FGS when location becomes available during an emergency. */
    private fun promoteLocationForegroundIfPossible():Boolean {
        if(locationForeground && locationProviderAndPermissionAvailable()) return true
        if(!locationCapabilityAvailable()) return false
        return runCatching {
            if(Build.VERSION.SDK_INT>=29) {
                val deviceType=if(Build.VERSION.SDK_INT<31 || has(Manifest.permission.BLUETOOTH_SCAN) || has(Manifest.permission.BLUETOOTH_CONNECT))
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
                val types=deviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                startForeground(SERVICE_NOTIFICATION_ID,notification("Alerta activa · ubicación disponible"),types)
            }
            locationForeground=true
            store.locationStatus="Ubicación disponible. Reanudando seguimiento de la alerta"
            store.log("Ubicación activada durante la emergencia; se reanuda la búsqueda pendiente")
            true
        }.getOrElse {
            locationForeground=false
            store.locationStatus="Ubicación activada, pero Android no permitió incorporarla al servicio. El aviso básico continúa"
            false
        }
    }

    private fun startSearch(id:String) {
        releaseSearch(); collectingId=id
        if(!locationForeground) { store.locationStatus="Ubicación no disponible en segundo plano. El aviso se envía igualmente"; return }
        searchStartedElapsed=SystemClock.elapsedRealtime()
        timeline=LocationTimeline(searchStartedElapsed); searching=true
        // This short location lock covers the fast initial fix. A separate bounded automation lock
        // keeps critical alert work awake for the active emergency horizon.
        wakeLock=getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AlertaBLE:alerta")?.apply { acquire(100_000) }
        startCollector(1_000L)
    }
    private fun startCollector(intervalMs:Long) {
        if(collector!=null && collectorIntervalMs==intervalMs) return
        collector?.stop(); collectorIntervalMs=intervalMs
        collector=PreciseLocationCollector(this,{ fix -> timeline?.policy?.offer(fix,SystemClock.elapsedRealtime()) },{ store.log(it) },intervalMs).also { it.start() }
    }
    private fun ensureAutomationWake(a:AlertRecord) {
        if(!a.automating(this)) { releaseAutomationWake(); return }
        if(automationWakeAlertId==a.id && automationWakeLock?.isHeld==true && automationWakeUntilAge>=a.automationUntilAge) return
        releaseAutomationWake()
        val remaining=(a.automationUntilAge-a.age(this)).coerceAtLeast(30_000L)
        automationWakeAlertId=a.id; automationWakeUntilAge=a.automationUntilAge
        automationWakeLock=getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AlertaBLE:automatizacion")?.apply {
            setReferenceCounted(false)
            acquire(remaining+60_000L)
        }
    }
    private fun releaseAutomationWake() {
        automationWakeLock?.let { if(it.isHeld) it.release() }
        automationWakeLock=null; automationWakeAlertId=""; automationWakeUntilAge=0L
    }
    /**
     * Deep-sleep check fired by [IdleWatchdog]. Holds a bounded wake lock, repairs both BLE routes
     * if the heartbeat is stale, gives them [IdleWatchdog.SETTLE_MS] to receive the next beacon and
     * only then evaluates health, so a merely stuck scan does not raise a false critical warning.
     */
    private fun idleWatchdogCheck() {
        if(!store.monitoringEnabled) return
        releaseIdleWatchdogWake()
        idleWatchdogWakeLock=getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AlertaBLE:vigilancia-reposo")
            ?.apply { setReferenceCounted(false); acquire(IdleWatchdog.HOLD_MS) }
        healthDeferredUntil=SystemClock.elapsedRealtime()+IdleWatchdog.SETTLE_MS
        step()
        handler.removeCallbacks(idleWatchdogSettled)
        handler.postDelayed(idleWatchdogSettled,IdleWatchdog.SETTLE_MS)
    }
    private fun releaseIdleWatchdogWake() {
        idleWatchdogWakeLock?.let { if(it.isHeld) runCatching { it.release() } }
        idleWatchdogWakeLock=null
    }
    private fun healthCheck() {
        val elapsed=SystemClock.elapsedRealtime()
        if(elapsed<healthDeferredUntil) return
        if(elapsed-lastHealthCheck<HEALTH_CHECK_INTERVAL_MS || !store.monitoringEnabled) return
        lastHealthCheck=elapsed
        val critical=mutableListOf<String>()
        val advisory=mutableListOf<String>()
        val nowWall=System.currentTimeMillis()
        val currentBoot=AlertRecord.bootCount(this)
        val previousCheckedBoot=store.healthLastCheckedBoot
        store.healthLastCheckedWall=nowWall
        store.healthLastCheckedElapsed=elapsed
        store.healthLastCheckedBoot=currentBoot

        if(Build.VERSION.SDK_INT>=31 && (!has(Manifest.permission.BLUETOOTH_SCAN) || !has(Manifest.permission.BLUETOOTH_CONNECT)))
            critical.add("faltan permisos Bluetooth")
        val bluetoothOn=runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled }.getOrNull()
        if(bluetoothOn!=true) critical.add("Bluetooth apagado o no comprobable")
        if(store.monitoringEnabled) {
            val pending=BleScanner.registeredInProcess
            val live=BleScanner.liveRegisteredInProcess
            when {
                !pending && !live -> critical.add("las dos rutas de escucha BLE están detenidas")
                !pending -> advisory.add("la escucha BLE PendingIntent de respaldo está pendiente")
                !live -> advisory.add("la escucha BLE directa está pendiente")
            }
        }
        if(!store.smsConsent) critical.add("la vigilancia real no tiene consentimiento activo")
        if(!has(Manifest.permission.SEND_SMS)) critical.add("falta permiso para SMS")
        if(!has(Manifest.permission.READ_PHONE_STATE)) critical.add("falta permiso de estado del teléfono/SIM")
        if(store.callsEnabled && !has(Manifest.permission.CALL_PHONE)) critical.add("falta permiso para llamadas")
        if(store.callsEnabled && store.callMaxMinutes>0 && Build.VERSION.SDK_INT>=28 && !has(Manifest.permission.ANSWER_PHONE_CALLS))
            advisory.add("sin permiso para colgar llamadas largas; un buzón puede retrasar la llamada al siguiente contacto")
        if(!has(Manifest.permission.ACCESS_FINE_LOCATION)) critical.add("falta ubicación precisa")
        if(Build.VERSION.SDK_INT>=29 && !has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) critical.add("falta ubicación en segundo plano")
        val locationEnabled=runCatching {
            getSystemService(android.location.LocationManager::class.java)?.let {
                androidx.core.location.LocationManagerCompat.isLocationEnabled(it)
            }
        }.getOrNull()==true
        if(!locationEnabled) critical.add("ubicación del teléfono desactivada")

        val power=getSystemService(PowerManager::class.java)
        if(power?.isIgnoringBatteryOptimizations(packageName)!=true)
            advisory.add("Android puede limitar la recuperación por optimización de batería")
        if(!IdleWatchdog.exactAllowed(this))
            advisory.add("despertador exacto no permitido; en reposo el aviso de botón no detectado puede retrasarse")
        // v1.2.0 enhancements: missing permission degrades them, never the basic SMS/call alert.
        if(store.autoAnswerEnabled && !has(Manifest.permission.ANSWER_PHONE_CALLS))
            advisory.add("falta permiso para contestar llamadas durante una alerta")
        if(store.smsAckEnabled && !has(Manifest.permission.RECEIVE_SMS))
            advisory.add("falta permiso para leer las respuestas VOY de los contactos")

        val validContacts=store.contacts().filter { it.enabled }.mapNotNull { AlertMessage.normalizePhone(it.phone) }.distinct()
        if(validContacts.isEmpty()) critical.add("no hay destinatarios válidos y activos")

        val nm=getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=33 && !has(Manifest.permission.POST_NOTIFICATIONS)) critical.add("notificaciones no permitidas")
        if(runCatching { nm?.areNotificationsEnabled()==false }.getOrDefault(false)) critical.add("notificaciones bloqueadas por Android")
        if(Build.VERSION.SDK_INT>=26) {
            val monitoringChannel=runCatching { nm?.getNotificationChannel(CHANNEL) }.getOrNull()
            if(monitoringChannel?.importance==NotificationManager.IMPORTANCE_NONE) critical.add("estado permanente de vigilancia bloqueado")
            val problemChannel=runCatching { nm?.getNotificationChannel(PROBLEMS_CHANNEL) }.getOrNull()
            if(problemChannel?.importance==NotificationManager.IMPORTANCE_NONE) critical.add("avisos de problemas críticos bloqueados")
            else if(problemChannel!=null && (problemChannel.importance<NotificationManager.IMPORTANCE_DEFAULT || problemChannel.sound==null))
                advisory.add("los avisos críticos no tienen sonido normal/alto")
            val emergencyChannel=runCatching { nm?.getNotificationChannel(EMERGENCY_CHANNEL) }.getOrNull()
            if(emergencyChannel?.importance==NotificationManager.IMPORTANCE_NONE)
                advisory.add("las notificaciones visuales de emergencia están bloqueadas")
            else if(emergencyChannel!=null && (emergencyChannel.importance<NotificationManager.IMPORTANCE_DEFAULT || emergencyChannel.sound==null))
                advisory.add("el canal visual de emergencia no tiene sonido normal/alto")
        }

        val active=store.activeDeviceIds()
        if(active.isEmpty()) critical.add("no hay ningún botón autorizado y activo")
        active.forEach { id ->
            val name=store.deviceName(id)
            val protocolId=store.deviceProtocol(id)
            val heartbeatExpected=PanicDeviceRegistry.heartbeatExpected(protocolId)
            val monitoringAge=ButtonHealthPolicy.ageMs(
                store.lastSeen(id),store.lastSeenElapsed(id),store.lastSeenBoot(id),
                store.monitoringStartedWall,store.monitoringStartedElapsed,store.monitoringStartedBoot,
                nowWall,elapsed,currentBoot
            )
            val signalAge=ButtonHealthPolicy.signalAgeMs(
                store.lastSeen(id),store.lastSeenElapsed(id),store.lastSeenBoot(id),
                nowWall,elapsed,currentBoot
            )
            val seenThisBoot=ButtonHealthPolicy.seenThisBoot(store.lastSeenElapsed(id),store.lastSeenBoot(id),currentBoot)
            if(heartbeatExpected) {
                when {
                    !seenThisBoot && monitoringAge!=null && monitoringAge>=ButtonHealthPolicy.STALE_AFTER_MS ->
                        critical.add("$name no ha sido detectado desde que se inició la vigilancia")
                    !seenThisBoot -> advisory.add("esperando una señal BLE actual de $name en este arranque")
                    signalAge!=null && signalAge>=ButtonHealthPolicy.STALE_AFTER_MS ->
                        critical.add("$name no detectado desde hace ${ButtonHealthPolicy.ageShort(signalAge)}")
                    signalAge!=null && signalAge>ButtonHealthPolicy.SIGNAL_RECENT_MS ->
                        advisory.add("$name tiene la señal BLE retrasada (${ButtonHealthPolicy.ageShort(signalAge)})")
                }
            } else {
                advisory.add("$name no emite una baliza periódica verificable; solo puede comprobarse al transmitir")
            }
            val battery=store.deviceBattery(id)
            val batteryAge=ButtonHealthPolicy.readingAgeMs(
                store.deviceBatteryWall(id),store.deviceBatteryElapsed(id),store.deviceBatteryBoot(id),
                nowWall,elapsed,currentBoot
            )
            if(ButtonHealthPolicy.batteryFresh(batteryAge)) {
                if(ButtonHealthPolicy.criticalBattery(battery)) critical.add("batería crítica de $name ($battery%)")
                else if(ButtonHealthPolicy.lowBattery(battery)) advisory.add("batería baja de $name ($battery%)")
            }
            val modelId=store.deviceModelId(id)
            if(!PanicDeviceRegistry.modelMatches(protocolId,modelId))
                critical.add("$name anuncia un modelo no esperado para ${PanicDeviceRegistry.protocolLabel(protocolId)} (0x${modelId?.toString(16)?.uppercase() ?: "?"})")
            if(store.deviceEncrypted(id)==true) critical.add("$name usa un paquete BLE cifrado no compatible; sus pulsaciones no pueden descifrarse")
        }

        val sub=SimSelection.sms(this)
        if(store.callsEnabled && has(Manifest.permission.CALL_PHONE)) {
            val callAccount=runCatching { SimSelection.call(this) }.getOrNull()
            if(callAccount==null) {
                critical.add("SIM/cuenta de llamadas no disponible")
            } else if(has(Manifest.permission.READ_PHONE_STATE)) {
                when(cascade.mobileService(callAccount)) {
                    CallCascade.MobileService.UNAVAILABLE ->
                        critical.add("sin servicio móvil en la SIM seleccionada para llamadas")
                    CallCascade.MobileService.UNKNOWN ->
                        advisory.add("estado de red de la SIM de llamadas no comprobable")
                    CallCascade.MobileService.AVAILABLE -> Unit
                }
            }
        }
        if(!SubscriptionManager.isValidSubscriptionId(sub) || sub==SubscriptionManager.DEFAULT_SUBSCRIPTION_ID) {
            critical.add("SIM de SMS no seleccionada")
        } else if(has(Manifest.permission.READ_PHONE_STATE)) {
            val tm=runCatching { getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(sub) }.getOrNull()
            val simState=runCatching { tm?.simState }.getOrNull()
            if(simState!=TelephonyManager.SIM_STATE_READY) critical.add("SIM no preparada${when(simState) { TelephonyManager.SIM_STATE_PIN_REQUIRED -> " (PIN pendiente)"; TelephonyManager.SIM_STATE_PUK_REQUIRED -> " (PUK pendiente)"; else -> "" }}")
            val serviceState=runCatching { tm?.serviceState?.state }.getOrNull()
            if(serviceState!=null && serviceState!=android.telephony.ServiceState.STATE_IN_SERVICE) critical.add("sin servicio móvil normal")
        }

        val phoneBattery=runCatching { getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrNull()
        if(phoneBattery!=null && phoneBattery in 0..15) critical.add("batería crítica del móvil al $phoneBattery%")
        else if(phoneBattery!=null && phoneBattery in 16..25) advisory.add("batería baja del móvil al $phoneBattery%")

        // v1.3.1: only a real PRUEBA reveals failures outside the phone (changed numbers, SIM credit, carrier).
        if(store.testReminderBaselineWall<=0L) store.testReminderBaselineWall=nowWall
        TestReminderPolicy.daysSince(store.lastFullTestWall,store.testReminderBaselineWall,nowWall)?.let { days ->
            advisory.add(if(store.lastFullTestWall>0L) "hace $days días de la última PRUEBA completa; haz una para comprobar SMS y llamadas"
                else "aún no consta ninguna PRUEBA completa; haz una para comprobar SMS y llamadas")
        }

        val signature=critical.sorted().joinToString("|")
        val advisorySignature=advisory.sorted().joinToString("|")
        val previous=if(previousCheckedBoot==currentBoot) store.healthIssueSignature else ""
        store.healthIssueSignature=signature
        store.healthAdvisorySignature=advisorySignature
        store.healthStatus=when {
            critical.isNotEmpty() -> "Supervisión: ${critical.size} incidencia${if(critical.size==1) "" else "s"} crítica${if(critical.size==1) "" else "s"} · ${critical.joinToString(" · ")}" +
                if(advisory.isEmpty()) "" else " · ${advisory.size} aviso${if(advisory.size==1) "" else "s"} no crítico${if(advisory.size==1) "" else "s"}: ${advisory.joinToString(" · ")}"
            advisory.isNotEmpty() -> "Supervisión operativa · ${advisory.size} aviso${if(advisory.size==1) "" else "s"} no crítico${if(advisory.size==1) "" else "s"}: ${advisory.joinToString(" · ")}"
            else -> "Supervisión: sin incidencias detectadas"
        }
        if(signature!=previous) {
            if(critical.isEmpty()) {
                if(previous.isNotEmpty()) store.log("Supervisión: las incidencias críticas detectables se han resuelto")
                runCatching { nm?.cancel(PROBLEM_NOTIFICATION_ID) }
            } else {
                issue(this,"Vigilancia comprometida: ${critical.take(3).joinToString(". ")}${if(critical.size>3) ". Revisa Configuración" else ""}",
                    // v1.6.0: a different problem must be heard. Texts with minutes change all the time, kinds do not.
                    sound=previous.isNotEmpty() && (PlainStatus.kinds(critical)-PlainStatus.kinds(previous.split("|"))).isNotEmpty())
            }
        }
        // v1.2.0: a persistent critical problem is also reported by SMS to the responsible contact.
        runCatching { com.julian.panicbutton.guardian.GuardianNotifier.onHealth(this,critical.sorted()) }
            .onFailure { store.log("No se pudo evaluar el aviso a la familia (${it.javaClass.simpleName})") }
    }

    private fun step() {
        runCatching { doStep() }.onFailure { issue(this,"Error durante la alerta (${it.javaClass.simpleName}). Revisa el teléfono") }
    }
    private fun doStep() {
        idleTick=false
        if(store.monitoringEnabled) {
            val now=SystemClock.elapsedRealtime()
            val scanner=BleScanner(this)
            if(now-lastScanAttempt>15_000L) {
                lastScanAttempt=now
                scanner.start(true).onFailure { store.log("Escucha Bluetooth PendingIntent pendiente. ${store.scanIssue}") }
            }
            if(now-lastLiveScanAttempt>15_000L) {
                lastLiveScanAttempt=now
                scanner.startLive(true).onFailure { store.log("Escucha Bluetooth directa pendiente. ${store.scanIssue}") }
            }

            // Idle watchdog: only protocols that explicitly promise a heartbeat participate in
            // silence detection. Devices that advertise solely on button events must not cause
            // permanent repair loops. Proactive refresh still protects all authorised protocols.
            val active=store.activeDeviceIds()
            val heartbeatDevices=active.filter { PanicDeviceRegistry.heartbeatExpected(store.deviceProtocol(it)) }
            val boot=AlertRecord.bootCount(this)
            val nowWall=System.currentTimeMillis()
            val staleHeartbeat=heartbeatDevices.isNotEmpty() && heartbeatDevices.any { id ->
                ButtonHealthPolicy.ageMs(
                    store.lastSeen(id),store.lastSeenElapsed(id),store.lastSeenBoot(id),
                    store.monitoringStartedWall,store.monitoringStartedElapsed,store.monitoringStartedBoot,
                    nowWall,now,boot
                )?.let { it>=BLE_WATCHDOG_STALE_MS } == true
            }
            val bluetoothReady=runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled==true }.getOrDefault(false) &&
                (Build.VERSION.SDK_INT<31 || (has(Manifest.permission.BLUETOOTH_SCAN) && has(Manifest.permission.BLUETOOTH_CONNECT)))
            val proactive=active.isNotEmpty() && now-lastProactiveBleRefresh>=BLE_PROACTIVE_REFRESH_MS
            if(bluetoothReady && now-lastBleRepairAttempt>=BLE_REPAIR_COOLDOWN_MS && (staleHeartbeat || proactive)) {
                lastBleRepairAttempt=now
                if(proactive) lastProactiveBleRefresh=now
                val reason=if(staleHeartbeat) "watchdog: heartbeat BLE ausente >= ${BLE_WATCHDOG_STALE_MS/1000}s" else "refresco preventivo 10 min"
                scanner.repair(true,reason).onSuccess {
                    if(staleHeartbeat && now-lastWatchdogLogElapsed>=5*60_000L) {
                        lastWatchdogLogElapsed=now
                        store.log("Watchdog BLE: heartbeat no reciente; se han renovado las dos rutas de escucha")
                    }
                }.onFailure {
                    store.scanIssue=it.message ?: "No se pudo reparar la escucha BLE"
                }
            }
            // Self-repair of the deep-sleep alarm chain (e.g. alarm lost after an OEM cleanup).
            if(IdleWatchdog.overdue(IdleWatchdog.scheduledAtElapsed,now)) IdleWatchdog.schedule(this)
            healthCheck()
        }
        val journal=AlertStore(this)
        var a=journal.load()
        if(a==null) {
            idleTick=true
            autoAnswer.tick(false)
            state(monitoringText())
            if(simulating && !store.monitoringEnabled) { simulating=false; stopSelf() }
            return
        }
        val age=a.age(this)
        if(a.status=="COUNTDOWN") {
            if(age !in 0..AlertPolicy.WINDOW_MS) { a.status="UNRESOLVED"; a.callDetail="Alerta antigua tras interrupción. No se repite automáticamente"; journal.save(a) }
            else {
                a.prepareInitial(); journal.save(a)
            }
        }
        // Reconcile callbacks even when the automatic window has just expired. This never sends
        // a new SMS outside the window, but prevents an in-flight request from staying SUBMITTING forever.
        SmsSender(this).reconcile(a)
        a=journal.load() ?: a
        if(a.status=="OPEN" && !a.tracking(this)) {
            releaseAutomationWake(); releaseSearch(); cascade.stopDialing(a)
            a.status="AUTO_FINISHED"; a.locationDone=true; a.locationWaitingForAvailability=false
            a.callDetail="Seguimiento finalizado automáticamente tras 2 h sin nuevas activaciones"
            a.stopQueued("Alerta finalizada automáticamente tras 2 h sin nuevas activaciones")
            journal.save(a)
            store.log("Alerta finalizada automáticamente: 2 h desde la última activación válida")
        }
        if(a.status=="OPEN") {
            val fullPhase=a.automating(this)
            if(fullPhase) ensureAutomationWake(a) else releaseAutomationWake()
            if(!fullPhase && !a.followUpStarted) {
                a.followUpStarted=true
                a.stopFullPhaseQueued("Fase completa de 30 min terminada; solo continúa la ubicación")
                cascade.stopDialing(a)
                a.callDetail="Fase de llamadas finalizada. Seguimiento de ubicación activo"
                store.log("La alerta entra en seguimiento: llamadas y avisos generales finalizados; ubicación activa hasta 2 h desde la última activación")
                journal.save(a)
            }
            SmsSender(this).dispatch(a)
            // Reload after dispatch, then keep all journal mutations on the main thread.
            a=journal.load() ?: return
            if(!a.feedbackIssued) {
                a.feedbackIssued=true; journal.save(a)
                val sinceTrigger=(age-a.lastTriggerAge).coerceAtLeast(0L)
                if(sinceTrigger < 20_000L) AlertFeedback.play(this,a.test,a.voiceEnabled)
            }
            if(age<a.trackingUntilAge) {
                if(!locationCapabilityAvailable()) {
                    if(searching) releaseSearch()
                    // Keep locationForeground if the service already acquired the LOCATION FGS type.
                    // Switching the provider off/on must not destroy a valid while-in-use session.
                    // Keep the old diagnostic meaning of locationDone (the current attempt ended),
                    // but remember that this is recoverable. When Android location becomes available
                    // later in the same emergency, the flag is reopened automatically.
                    a.locationDone=true
                    a.locationWaitingForAvailability=true
                    store.locationStatus="Ubicación temporalmente desactivada o sin permiso. Se seguirá comprobando durante la alerta"
                } else {
                    if(a.locationWaitingForAvailability) {
                        a.locationDone=false
                        a.locationWaitingForAvailability=false
                        store.log("Ubicación vuelve a estar disponible durante la emergencia")
                    }
                    if(!a.locationDone && !locationForeground) promoteLocationForegroundIfPossible()
                    if(!a.locationDone && locationForeground && (!searching || collectingId!=a.id)) {
                        runCatching { startSearch(a.id) }.onFailure {
                            releaseSearch()
                            store.locationStatus="No se pudo iniciar la ubicación. Se volverá a intentar mientras la alerta siga activa"
                        }
                    }
                }
            } else if(!a.locationDone || a.locationWaitingForAvailability) {
                a.locationDone=true; a.locationWaitingForAvailability=false; releaseSearch()
                store.locationStatus="La ventana de seguimiento de ubicación ya terminó"
            }
            if(searching) collectTick(a)
            // Answer a call back before the cascade decides whether the line is free.
            // Only in the 30 min call phase: afterwards strangers must not be put on speaker for 2 h.
            autoAnswer.tick(a.automating(this))
            cascade.tick(a)
            // v1.6.0: contacts read "Buscando ubicacion"; tell them once when it has not been found.
            if(!a.noLocationSent && a.automating(this) && (a.lastLocationLat!=null || age>=LocationPolicy.FINAL_DEADLINE_MS)) {
                a.noLocationSent=true
                if(a.lastLocationLat==null) {
                    a.enqueue(AlertMessage.noLocation(a.test,a.homeAddress,a.callbackPhone))
                    store.log("Sin ubicación por ahora; se avisa a los contactos")
                }
            }
            // v1.6.0: the person hears that nobody has confirmed yet (1) or that calls have ended (2).
            if(!a.test && a.ackHint && !a.acknowledged && a.callsEnabled && a.callPhase=="EXHAUSTED") {
                val stage=if(a.extraRounds<CallCascade.MAX_EXTRA_ROUNDS) 1 else 2
                if(a.noAnswerStage<stage) {
                    a.noAnswerStage=stage
                    AlertFeedback.play(this,false,a.voiceEnabled,clip=if(stage==1) R.raw.nadie_confirma else R.raw.nadie_final)
                }
            }
            journal.save(a)
            if(!a.escalationShown && age>120_000) {
                a.escalationShown=true; journal.save(a)
                store.log("La alerta de ${a.latestSource} sigue activa. La entrega de SMS no confirma que una persona los haya leído")
            }
            val phaseText=if(a.automating(this)) "fase completa" else "seguimiento de ubicación"
            state("Alerta de ${a.latestSource} activa · $phaseText\n${a.callDetail}\n${smsSummary(a)}")
        } else {
            idleTick=true
            autoAnswer.tick(false)
            releaseAutomationWake(); releaseSearch(); cascade.stopDialing(a)
            val result=when(a.status) {
                "CANCELLED" -> "Alerta cancelada. Los SMS ya enviados no pueden retirarse"
                "AUTO_FINISHED" -> "Alerta finalizada automáticamente tras 2 h sin nuevas activaciones"
                else -> "Alerta finalizada sin comprobación automática de atención"
            }
            state("$result\n${smsSummary(a)}\n${if(a.test) "PRUEBA completa finalizada" else monitoringText()}")
            if(a.test && simulating && !store.monitoringEnabled) {
                simulating=false
                handler.removeCallbacks(tick)
                stopSelf()
            }
        }
    }
    private fun collectTick(a:AlertRecord) {
        val t=timeline ?: return
        val now=SystemClock.elapsedRealtime()
        val age=a.age(this)
        val best=t.policy.best(now)
        store.locationStatus=if(best==null) "Seguimiento activo · esperando una medición reciente…" else
            "Seguimiento activo · radio estimado ${ceil(best.accuracyM.toDouble()).toInt()} m · ${(now-best.elapsedMs)/1000} s de antigüedad"

        val hasPrevious=a.lastLocationLat!=null && a.lastLocationLon!=null
        if(!hasPrevious) {
            // First location: prefer two consistent high-accuracy fixes, but after 30 s accept
            // the best fresh reading. If no fix exists yet, tracking remains active.
            val candidate=t.policy.stable(now) ?: if(now-searchStartedElapsed>=LocationPolicy.FIRST_DEADLINE_MS) best else null
            if(candidate!=null) {
                enqueueLocation(a,candidate,false,age)
                startCollector(LocationPolicy.TRACK_SAMPLE_INTERVAL_MS)
            } else if(now-searchStartedElapsed>=LocationPolicy.FINAL_DEADLINE_MS && collectorIntervalMs!=LocationPolicy.TRACK_SAMPLE_INTERVAL_MS) {
                // After the initial high-accuracy attempt, keep looking at a battery-friendlier cadence.
                startCollector(LocationPolicy.TRACK_SAMPLE_INTERVAL_MS)
            }
        } else {
            if(collectorIntervalMs!=LocationPolicy.TRACK_SAMPLE_INTERVAL_MS) startCollector(LocationPolicy.TRACK_SAMPLE_INTERVAL_MS)
            val candidate=best
            if(candidate!=null) {
                val sinceLast=if(a.lastLocationSentAge<0) Long.MAX_VALUE else age-a.lastLocationSentAge
                val previous=GeoFix(
                    a.lastLocationLat!!, a.lastLocationLon!!, a.lastLocationAccuracyM ?: 100f,
                    System.currentTimeMillis(), now, "última_enviada"
                )
                val accuracyImproved=LocationPolicy.significantAccuracyImprovement(previous.accuracyM,candidate.accuracyM)
                val moved=LocationPolicy.significantMovement(previous,candidate)
                when {
                    accuracyImproved && sinceLast>=LocationPolicy.TRACK_ACCURACY_UPDATE_MIN_MS -> {
                        val old=ceil(previous.accuracyM.toDouble()).toInt(); val fresh=ceil(candidate.accuracyM.toDouble()).toInt()
                        enqueueLocation(a,candidate,true,age)
                        store.log("Ubicación actualizada por mejora de precisión: radio estimado $old m → $fresh m")
                    }
                    moved && sinceLast>=LocationPolicy.TRACK_UPDATE_MIN_MS -> {
                        val metres=LocationPolicy.distance(previous,candidate).toInt()
                        enqueueLocation(a,candidate,true,age)
                        store.log("Ubicación actualizada tras desplazamiento aproximado de $metres m")
                    }
                }
            }
        }
        if(age>=a.trackingUntilAge) { a.locationDone=true; releaseSearch() }
    }
    private fun enqueueLocation(a:AlertRecord,fix:GeoFix,update:Boolean,age:Long) {
        val body=AlertMessage.compose(fix,SystemClock.elapsedRealtime(),System.currentTimeMillis(),update,a.test,a.latestSource,a.callbackPhone)
        a.enqueue(body, trackingOnly=true); a.locationMessages++
        a.lastLocationLat=fix.latitude; a.lastLocationLon=fix.longitude
        a.lastLocationAccuracyM=fix.accuracyM; a.lastLocationSentAge=age
        store.preview=body
        if(!update) store.log("Primera ubicación de la alerta preparada para todos los contactos")
    }
    private fun smsSummary(a:AlertRecord):String {
        val initial=a.sms.take(a.contacts.size)
        return "SMS iniciales · ${initial.count { it.state=="DELIVERED" }}/${a.contacts.size} entregas confirmadas · ${initial.count { it.state in setOf("FAILED","UNKNOWN") }} fallidos o sin resultado"
    }
    private fun monitoringText():String {
        if(!store.monitoringEnabled) return "Vigilancia desactivada"
        val base=when {
            store.activeDeviceIds().isEmpty() -> "Vigilancia activa para pantalla. Falta un botón autorizado y activo"
            BleScanner.redundantReady -> "Escucha BLE redundante registrada para ${store.activeDeviceIds().size} botón/es"
            BleScanner.registeredInProcess -> "Vigilancia parcial · PendingIntent activo, escucha directa pendiente"
            BleScanner.liveRegisteredInProcess -> "Vigilancia parcial · escucha directa activa, PendingIntent pendiente"
            else -> "Vigilancia degradada · ${store.scanIssue}"
        }
        val now=SystemClock.elapsedRealtime(); val boot=AlertRecord.bootCount(this)
        val verified=ButtonHealthPolicy.healthVerifiedThisBoot(store.healthLastCheckedElapsed,store.healthLastCheckedBoot,now,boot)
        return when {
            !verified -> "$base · supervisión pendiente de comprobar"
            else -> "$base · ${store.healthStatus}"
        }
    }
    private fun cancel() {
        AlertStore(this).update { if(it.status in setOf("COUNTDOWN","OPEN","UNRESOLVED")) { it.status="CANCELLED"; it.stopQueued("Alerta cancelada por el usuario") } }
        releaseAutomationWake(); releaseSearch(); cascade.stopDialing(); simulating=false; AlertFeedback.stop()
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(EMERGENCY_NOTIFICATION_ID) }
        store.log("Alerta cancelada por el usuario")
    }
    private fun releaseSearch() {
        collector?.stop(); collector=null; collectorIntervalMs=0L; timeline=null; searching=false; searchStartedElapsed=0L
        wakeLock?.let { if(it.isHeld) it.release() }; wakeLock=null
    }
    private fun state(text:String) {
        if(store.status!=text) store.status=text
        val nm=getSystemService(NotificationManager::class.java)
        refreshMonitoringNotificationIfChanged(nm,text)
        val currentAlert=runCatching { AlertStore(this).load() }.getOrNull()
        val realActive=currentAlert!=null && !currentAlert.test && currentAlert.status in setOf("COUNTDOWN","OPEN","UNRESOLVED")
        if(realActive) {
            runCatching { nm?.notify(EMERGENCY_NOTIFICATION_ID,emergencyNotification(currentAlert!!,text)) }
        } else {
            runCatching { nm?.cancel(EMERGENCY_NOTIFICATION_ID) }
        }
    }
    private enum class SurveillanceGrade { VERIFYING, VERIFIED, DEGRADED, COMPROMISED }

    private data class SurveillanceSnapshot(
        val grade: SurveillanceGrade,
        val title: String,
        val body: String,
        val detail: String,
        val colorRes: Int,
        val iconRes: Int
    )

    /**
     * The foreground card is a health indicator, not merely proof that the service object exists.
     * Green is deliberately strict: a recent health cycle, both BLE paths, no critical/advisory
     * findings, and a fresh heartbeat from every heartbeat-capable active button are required.
     */
    private fun surveillanceSnapshot(): SurveillanceSnapshot {
        if(simulating && !store.monitoringEnabled) return SurveillanceSnapshot(
            SurveillanceGrade.VERIFYING,
            "AlertaBLE · prueba activa",
            "Prueba completa en curso",
            store.status,
            R.color.panic_neutral,
            R.drawable.ic_status_shield
        )
        if(!store.monitoringEnabled) return SurveillanceSnapshot(
            SurveillanceGrade.COMPROMISED,
            "AlertaBLE · vigilancia desactivada",
            "La vigilancia real no está activa",
            "Abre AlertaBLE para activarla",
            R.color.status_problem,
            R.drawable.ic_status_shield_alert
        )

        val now=SystemClock.elapsedRealtime()
        val nowWall=System.currentTimeMillis()
        val boot=AlertRecord.bootCount(this)
        val active=store.activeDeviceIds()
        val checkedAge=if(store.healthLastCheckedElapsed>=0L && store.healthLastCheckedBoot==boot)
            (now-store.healthLastCheckedElapsed).coerceAtLeast(0L) else Long.MAX_VALUE
        val healthFresh=checkedAge<=STATUS_HEALTH_FRESH_MS
        val bluetoothOn=runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled==true }.getOrDefault(false)

        var runtimeCritical=!bluetoothOn || active.isEmpty() || (!BleScanner.registeredInProcess && !BleScanner.liveRegisteredInProcess)
        var runtimeDegraded=!BleScanner.redundantReady
        active.forEach { id ->
            if(PanicDeviceRegistry.heartbeatExpected(store.deviceProtocol(id))) {
                val monitoringAge=ButtonHealthPolicy.ageMs(
                    store.lastSeen(id),store.lastSeenElapsed(id),store.lastSeenBoot(id),
                    store.monitoringStartedWall,store.monitoringStartedElapsed,store.monitoringStartedBoot,
                    nowWall,now,boot
                )
                val signalAge=ButtonHealthPolicy.signalAgeMs(
                    store.lastSeen(id),store.lastSeenElapsed(id),store.lastSeenBoot(id),
                    nowWall,now,boot
                )
                val seenThisBoot=ButtonHealthPolicy.seenThisBoot(store.lastSeenElapsed(id),store.lastSeenBoot(id),boot)
                if(!seenThisBoot) {
                    if(monitoringAge!=null && monitoringAge>=ButtonHealthPolicy.STALE_AFTER_MS) runtimeCritical=true
                    else runtimeDegraded=true
                } else if(signalAge!=null) {
                    if(signalAge>=ButtonHealthPolicy.STALE_AFTER_MS) runtimeCritical=true
                    else if(signalAge>ButtonHealthPolicy.SIGNAL_RECENT_MS) runtimeDegraded=true
                }
            } else {
                // Event-only protocols cannot prove continuous physical presence. Never label that
                // condition as fully verified.
                runtimeDegraded=true
            }
        }

        val critical=store.healthIssueSignature.isNotBlank() || runtimeCritical
        val degraded=store.healthAdvisorySignature.isNotBlank() || runtimeDegraded
        val countText=when(active.size) { 1 -> "1 botón"; else -> "${active.size} botones" }
        val checkedAt=store.healthLastCheckedWall.takeIf { it>0L }?.let {
            android.text.format.DateFormat.format("HH:mm", it).toString()
        }

        return when {
            !healthFresh -> SurveillanceSnapshot(
                SurveillanceGrade.VERIFYING,
                "AlertaBLE · comprobando vigilancia",
                "$countText · verificación en curso",
                "El escudo no se mostrará como verificado hasta completar una comprobación reciente",
                R.color.panic_neutral,
                R.drawable.ic_status_shield
            )
            critical -> SurveillanceSnapshot(
                SurveillanceGrade.COMPROMISED,
                "AlertaBLE · VIGILANCIA COMPROMETIDA",
                "No se garantiza la vigilancia · toca para corregir",
                store.healthStatus,
                R.color.status_problem,
                R.drawable.ic_status_shield_alert
            )
            degraded -> SurveillanceSnapshot(
                SurveillanceGrade.DEGRADED,
                "AlertaBLE · vigilancia degradada",
                "$countText · operativa con avisos · toca para revisar",
                store.healthStatus,
                R.color.status_warning,
                R.drawable.ic_status_shield_alert
            )
            else -> SurveillanceSnapshot(
                SurveillanceGrade.VERIFIED,
                "AlertaBLE · vigilancia verificada",
                "$countText supervisado${if(active.size==1) "" else "s"} · verificado ${checkedAt ?: "ahora"}",
                "Bluetooth, rutas BLE, botón, permisos, SIM y destinatarios sin incidencias detectables",
                R.color.status_ready,
                R.drawable.ic_status_shield_ok
            )
        }
    }

    /**
     * Refresh only when the visible health state changes, or once per minute while verified.
     * The minute stamp is intentional: it acts as a visible liveness timestamp without the
     * one-second notification churn that existed before v1.1.4.
     */
    private fun monitoringNotificationSignature():String {
        val snapshot=surveillanceSnapshot()
        val healthMinute=if(store.healthLastCheckedWall>0L) store.healthLastCheckedWall/60_000L else -1L
        return "${store.monitoringEnabled}|$simulating|${store.activeDeviceIds().size}|${snapshot.grade}|${store.healthIssueSignature.hashCode()}|${store.healthAdvisorySignature.hashCode()}|$healthMinute"
    }

    private fun refreshMonitoringNotificationIfChanged(nm:NotificationManager?,text:String) {
        val signature=monitoringNotificationSignature()
        if(signature==lastMonitoringNotificationSignature) return
        lastMonitoringNotificationSignature=signature
        runCatching { nm?.notify(SERVICE_NOTIFICATION_ID,notification(text)) }
    }

    /** Quiet foreground-service card whose wording/color follows the current verified health. */
    private fun notification(text:String):Notification {
        val open=PendingIntent.getActivity(this,5,Intent(this,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val restore=PendingIntent.getBroadcast(
            this,108,
            Intent(this,ControlReceiver::class.java).setAction(RESTORE_STATUS_NOTIFICATION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snapshot=surveillanceSnapshot()
        val builder=NotificationCompat.Builder(this,CHANNEL)
            .setSmallIcon(snapshot.iconRes)
            .setColor(ContextCompat.getColor(this,snapshot.colorRes))
            .setContentTitle(snapshot.title).setContentText(snapshot.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${snapshot.body}\n${snapshot.detail}"))
            .setContentIntent(open).setDeleteIntent(restore)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_SERVICE).setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if(simulating) {
            val activeTest=runCatching { AlertStore(this).load() }.getOrNull()
                ?.takeIf { it.test && it.status in setOf("COUNTDOWN","OPEN","UNRESOLVED") }
            if(activeTest!=null) {
                val confirm=Intent(this,MainActivity::class.java)
                    .setAction(CONFIRM_CANCEL)
                    .setData(Uri.parse("alertable://cancel-test/${Uri.encode(activeTest.id)}"))
                    .putExtra(EXTRA_ALERT_ID,activeTest.id)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                val cancel=PendingIntent.getActivity(this,107,confirm,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                builder.addAction(0,"Cancelar prueba",cancel)
            }
            builder.setStyle(NotificationCompat.BigTextStyle().bigText("${snapshot.body}\n$text"))
        }
        return builder.build()
    }
    /** A real alert gets its own high-priority notification so normal surveillance never looks alarming. */
    private fun emergencyNotification(alert:AlertRecord,text:String):Notification {
        val open=PendingIntent.getActivity(this,105,Intent(this,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val confirm=Intent(this,MainActivity::class.java)
            .setAction(CONFIRM_CANCEL)
            .setData(Uri.parse("alertable://cancel/${Uri.encode(alert.id)}"))
            .putExtra(EXTRA_ALERT_ID,alert.id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val cancel=PendingIntent.getActivity(this,106,confirm,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val body="Alerta de ${alert.latestSource} · avisos y seguimiento en curso"
        return NotificationCompat.Builder(this,EMERGENCY_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setColor(ContextCompat.getColor(this,R.color.panic_red))
            .setContentTitle("AlertaBLE · EMERGENCIA ACTIVA")
            .setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText("$body\n$text"))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0,"Cancelar alerta",cancel)
            .build()
    }

    override fun onDestroy() {
        // The IdleWatchdog alarm is deliberately NOT cancelled here: it is what restores the service.
        handler.removeCallbacksAndMessages(null); releaseAutomationWake(); releaseIdleWatchdogWake(); releaseSearch(); AlertFeedback.stop()
        if(bluetoothReceiverRegistered) runCatching { unregisterReceiver(bluetoothReceiver) }
        if(instance===this) instance=null
        super.onDestroy()
    }
    override fun onBind(intent:Intent?)=null
}

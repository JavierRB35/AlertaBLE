package com.julian.panicbutton.setup

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.*
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.julian.panicbutton.ble.BleScanner
import com.julian.panicbutton.ble.PanicDeviceRegistry
import com.julian.panicbutton.ble.PanicGesture
import com.julian.panicbutton.ble.ButtonHealthPolicy
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.companion.CompanionSupport
import com.julian.panicbutton.service.PanicService
import com.julian.panicbutton.sms.AlertMessage
import com.julian.panicbutton.telecom.CallCascade

// UNKNOWN is never shown as a green check. GRANTED means a current check, not a reliability guarantee.
data class SetupCheck(val id:String,val title:String,val ok:Boolean?,val detail:String,val action:String="",val button:String="Configurar")
data class CriticalSetupStatus(val ready:Boolean,val missing:List<String>)
object SetupChecks {
    fun has(c:Context,p:String)=ContextCompat.checkSelfPermission(c,p)==PackageManager.PERMISSION_GRANTED
    fun bluetoothPermissions(c:Context)=Build.VERSION.SDK_INT<31 || (has(c,Manifest.permission.BLUETOOTH_SCAN) && has(c,Manifest.permission.BLUETOOTH_CONNECT))
    fun bluetoothOn(c:Context):Boolean?=runCatching { c.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled }.getOrNull()

    /** Essentials needed for AlertaBLE to perform its core job; physical tests are intentionally excluded. */
    fun criticalStatus(c: Context): CriticalSetupStatus {
        val s = SettingsStore(c)
        val missing = mutableListOf<String>()
        if (!c.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) missing += "Bluetooth LE"
        if (!bluetoothPermissions(c)) missing += "Dispositivos cercanos"
        if (bluetoothOn(c) != true) missing += "Bluetooth encendido"
        if (!has(c, Manifest.permission.ACCESS_FINE_LOCATION)) missing += "Ubicación precisa"
        if (Build.VERSION.SDK_INT >= 29 && !has(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION)) missing += "Ubicación en segundo plano"
        val location = c.getSystemService(LocationManager::class.java)
        if (location == null || !LocationManagerCompat.isLocationEnabled(location)) missing += "Ubicación del teléfono"
        if (!has(c, Manifest.permission.SEND_SMS)) missing += "Enviar SMS"
        if (!has(c, Manifest.permission.READ_PHONE_STATE)) missing += "Estado del teléfono/SIM"
        val sub = SimSelection.sms(c)
        val smsSimOk = SubscriptionManager.isValidSubscriptionId(sub) && sub != SubscriptionManager.DEFAULT_SUBSCRIPTION_ID &&
            (!has(c, Manifest.permission.READ_PHONE_STATE) || runCatching { c.getSystemService(SubscriptionManager::class.java)?.getActiveSubscriptionInfo(sub) }.getOrNull() != null)
        if (!smsSimOk) missing += "SIM para SMS"
        if (s.callsEnabled) {
            if (!has(c, Manifest.permission.CALL_PHONE)) missing += "Realizar llamadas"
            if (has(c, Manifest.permission.READ_PHONE_STATE) && runCatching { SimSelection.call(c) }.getOrNull() == null) missing += "SIM para llamadas"
        }
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled()) missing += "Notificaciones"
        val power = c.getSystemService(PowerManager::class.java)
        if (power?.isIgnoringBatteryOptimizations(c.packageName) != true) missing += "Actividad sin optimización de batería"
        return CriticalSetupStatus(missing.isEmpty(), missing.distinct())
    }

    fun checks(c:Context):List<SetupCheck> {
        val s=SettingsStore(c); val rows=mutableListOf<SetupCheck>()
        fun permission(id:String,title:String,p:String,needed:Boolean=true) {
            val ok=has(c,p)
            rows.add(SetupCheck(id,title,if(!needed) null else ok,if(!needed) "Función desactivada. No es necesario para los SMS básicos" else if(ok) "Concedido" else "Pendiente de conceder",id,if(ok) "Revisar" else "Dar permiso"))
        }
        val hardware=c.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        rows.add(SetupCheck("hardware","Bluetooth LE del teléfono",hardware,if(hardware) "Disponible" else "Este teléfono no dispone de Bluetooth LE"))
        if(Build.VERSION.SDK_INT>=31) permission("bluetooth","Dispositivos cercanos",Manifest.permission.BLUETOOTH_SCAN)
        if(Build.VERSION.SDK_INT>=31) permission("connect","Acceso al dispositivo Bluetooth",Manifest.permission.BLUETOOTH_CONNECT)
        val on=bluetoothOn(c)
        rows.add(SetupCheck("bluetooth_on","Bluetooth encendido",on,when(on) { true->"Encendido"; false->"Apagado. Los botones no pueden avisar"; else->"Concede primero Dispositivos cercanos para comprobarlo" },"bluetooth_on","Abrir Bluetooth"))
        permission("fine","Ubicación precisa",Manifest.permission.ACCESS_FINE_LOCATION)
        val location=c.getSystemService(LocationManager::class.java)
        val enabled=location!=null && LocationManagerCompat.isLocationEnabled(location)
        rows.add(SetupCheck("gps","Ubicación del teléfono",enabled,if(enabled) "Activada. La precisión real se comprueba al medir" else "Desactivada. Las alertas saldrán sin coordenadas", "gps","Activar ubicación"))
        if(Build.VERSION.SDK_INT>=29) permission("background","Ubicación con la app cerrada",Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        permission("sms","Enviar SMS",Manifest.permission.SEND_SMS)
        permission("phone_state","Comprobar SIM y estado de llamada",Manifest.permission.READ_PHONE_STATE)
        val sub=SimSelection.sms(c)
        val sim=SubscriptionManager.isValidSubscriptionId(sub) && sub!=SubscriptionManager.DEFAULT_SUBSCRIPTION_ID &&
            (!has(c,Manifest.permission.READ_PHONE_STATE) || runCatching { c.getSystemService(SubscriptionManager::class.java)?.getActiveSubscriptionInfo(sub) }.getOrNull()!=null)
        val display=if(sim && has(c,Manifest.permission.READ_PHONE_STATE)) runCatching {
            c.getSystemService(SubscriptionManager::class.java)?.getActiveSubscriptionInfo(sub)?.displayName?.toString()
        }.getOrNull() else null
        rows.add(SetupCheck("sms_sim","SIM para SMS",if(!has(c,Manifest.permission.READ_PHONE_STATE) && sim) null else sim,
            if(!has(c,Manifest.permission.READ_PHONE_STATE) && sim) "Hay una SIM seleccionada; concede Teléfono para comprobar que sigue activa"
            else if(sim) "Seleccionada${display?.let { " · $it" } ?: ""}. El saldo y la entrega requieren una prueba" else "Elige una SIM fija, sin preguntar en cada envío","sms_sim","Elegir SIM"))
        val airplane=Settings.Global.getInt(c.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)!=0
        val service=if(has(c,Manifest.permission.READ_PHONE_STATE) && sim) runCatching {
            c.getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(sub)?.serviceState?.state
        }.getOrNull() else null
        rows.add(SetupCheck("network","Red móvil",when { airplane->false; service==null->null; else->service==android.telephony.ServiceState.STATE_IN_SERVICE },
            when { airplane->"Modo avión activado"; service==null->"Cobertura no comprobable todavía. Haz una prueba real"; service==android.telephony.ServiceState.STATE_IN_SERVICE->"La SIM informa de servicio. No garantiza la entrega de SMS"; else->"Sin servicio móvil normal" },"network","Abrir red móvil"))
        permission("call","Realizar llamadas",Manifest.permission.CALL_PHONE,s.callsEnabled)
        if(Build.VERSION.SDK_INT>=28) permission("hangup","Colgar llamadas de alerta que superen la duración máxima",
            Manifest.permission.ANSWER_PHONE_CALLS,s.callsEnabled && s.callMaxMinutes>0)
        // v1.2.0 enhancements: shown as pending when enabled but not granted; never part of criticalStatus().
        permission("answer_calls","Contestar llamadas durante una alerta",Manifest.permission.ANSWER_PHONE_CALLS,s.autoAnswerEnabled)
        permission("receive_sms","Leer respuestas VOY de los contactos",Manifest.permission.RECEIVE_SMS,s.smsAckEnabled)
        val guardian=com.julian.panicbutton.guardian.GuardianNotifier.configuredPhones(s)
        rows.add(SetupCheck("guardian","Mensajes para la familia",if(guardian.isNotEmpty()) true else null,
            if(guardian.isNotEmpty()) "${guardian.size} contacto${if(guardian.size==1) "" else "s"} recibirá${if(guardian.size==1) "" else "n"} un SMS si algo falla${if(s.statusPlan.enabled) ", y el mensaje de que todo va bien" else ". Sin mensaje diario ni semanal"}"
            else "Sin configurar. Los problemas de vigilancia solo se avisan en este teléfono","guardian",if(guardian.isNotEmpty()) "Cambiar" else "Elegir"))
        rows.add(SetupCheck("system_phone","Aplicación Teléfono habitual",null,
            if(!s.callsEnabled) "Llamadas desactivadas" else "Android/Samsung gestiona la pantalla, respuesta y finalización. Alerta BLE realizará ${s.callRounds} ronda${if(s.callRounds==1) "" else "s"} y no necesita ser la aplicación Teléfono predeterminada"))
        val canCheckCallSim=has(c,Manifest.permission.READ_PHONE_STATE)
        val callAccount=if(canCheckCallSim) runCatching { SimSelection.call(c) }.getOrNull() else null
        rows.add(SetupCheck("call_sim","SIM para llamadas",if(!s.callsEnabled || !canCheckCallSim) null else callAccount!=null,
            when { !s.callsEnabled->"Cascada desactivada"; !canCheckCallSim->"Concede Teléfono para consultar las SIM"; callAccount==null->"Selecciona una SIM de llamadas en esta app"; else->"SIM saliente seleccionada disponible" },"call_sim","Elegir SIM de llamadas"))
        val callService=if(s.callsEnabled && canCheckCallSim && callAccount!=null)
            CallCascade(c).mobileService(callAccount) else null
        rows.add(SetupCheck("call_network","Red móvil para llamadas",when(callService) {
            CallCascade.MobileService.AVAILABLE -> true
            CallCascade.MobileService.UNAVAILABLE -> false
            else -> null
        },when {
            !s.callsEnabled -> "Cascada desactivada"
            !canCheckCallSim -> "Concede Teléfono para comprobar la cobertura de la SIM de llamadas"
            callAccount==null -> "Selecciona primero una SIM de llamadas"
            callService==CallCascade.MobileService.AVAILABLE -> "La SIM seleccionada para llamadas informa de servicio"
            callService==CallCascade.MobileService.UNAVAILABLE -> "La SIM seleccionada para llamadas está sin servicio móvil normal"
            else -> "No se puede confirmar ahora el estado de red de la SIM de llamadas"
        },"network","Abrir red móvil"))
        val notifications=NotificationManagerCompat.from(c).areNotificationsEnabled()
        rows.add(SetupCheck("notifications","Notificaciones de la aplicación",notifications,if(notifications) "Permitidas" else "Bloqueadas. No verás los problemas de vigilancia","notifications",if(notifications) "Revisar" else "Permitir"))
        val nm=c.getSystemService(NotificationManager::class.java)
        val channels=listOf(
            Triple(PanicService.CHANNEL,"Estado de vigilancia",false),
            Triple(PanicService.PROBLEMS_CHANNEL,"Problemas críticos",true),
            Triple(PanicService.EMERGENCY_CHANNEL,"Emergencias",true)
        )
        for((id,title,audible) in channels) {
            val channel=nm?.getNotificationChannel(id)
            val channelOk=if(channel==null) null else notifications && channel.importance!=NotificationManager.IMPORTANCE_NONE &&
                (!audible || channel.importance>=NotificationManager.IMPORTANCE_DEFAULT && channel.sound!=null)
            rows.add(SetupCheck("channel_$id",title,channelOk,
                when {
                    channel==null->"Canal pendiente de crear"
                    !notifications || channel.importance==NotificationManager.IMPORTANCE_NONE->"Notificación bloqueada"
                    audible && (channel.sound==null || channel.importance<NotificationManager.IMPORTANCE_DEFAULT)->"Sin aviso sonoro suficiente. Activa sonido e importancia normal o alta"
                    !audible->"Canal permitido y silencioso, como corresponde al estado normal de vigilancia"
                    else->"Canal permitido con aviso audible"
                },"channel_$id","Revisar canal"))
        }
        val power=c.getSystemService(PowerManager::class.java)
        val exempt=power?.isIgnoringBatteryOptimizations(c.packageName)
        rows.add(SetupCheck("battery","Batería sin optimización para Alerta BLE",exempt,if(exempt==true) "Excepción concedida. Puede aumentar el consumo" else "Pendiente. Android puede limitar la recuperación en segundo plano","battery",if(exempt==true) "Revisar" else "Permitir actividad"))
        if(Build.VERSION.SDK_INT>=31) {
            val exact=com.julian.panicbutton.service.IdleWatchdog.exactAllowed(c)
            rows.add(SetupCheck("exact_alarm","Alarmas y recordatorios (comprobación en reposo)",exact,
                if(exact) "Permitido. Con el móvil en reposo se comprueba el botón cada 10 min"
                else "Pendiente. Con el móvil en reposo, el aviso de botón no detectado puede retrasarse","exact_alarm",if(exact) "Revisar" else "Permitir"))
        }
        if(Build.VERSION.SDK_INT>=28) {
            val restricted=c.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted
            rows.add(SetupCheck("restricted","Restricción de actividad en segundo plano",restricted?.not(),if(restricted==true) "Android informa de actividad restringida" else if(restricted==false) "Android no informa de esta restricción" else "No se pudo comprobar","app","Abrir ficha de la app"))
        }
        rows.add(SetupCheck("vendor","Suspensión automática del fabricante",null,
            "Android no permite comprobar todos los ajustes del fabricante. En la ficha de la app revisa Batería y permite actividad sin restricciones","app","Abrir Alerta BLE en ajustes"))
        val audio=c.getSystemService(android.media.AudioManager::class.java)
        val ring=audio?.getStreamVolume(android.media.AudioManager.STREAM_RING)
        val alarmVolume=audio?.getStreamVolume(android.media.AudioManager.STREAM_ALARM)
        rows.add(SetupCheck("voice","Confirmación por voz",if(s.voiceEnabled && alarmVolume==0) false else null,
            if(!s.voiceEnabled) "Desactivada; se mantiene la vibración" else "Voz guardada en la app. Usa el volumen de alarmas ($alarmVolume). Prueba que se oye desde donde se usará el botón; cede el audio a las llamadas", "voice","Probar voz sin enviar avisos"))
        val notifyVolume=audio?.getStreamVolume(android.media.AudioManager.STREAM_NOTIFICATION)
        val filter=runCatching { nm?.currentInterruptionFilter }.getOrNull()
        val soundOk=if(ring==null || notifyVolume==null || filter==null || filter==NotificationManager.INTERRUPTION_FILTER_UNKNOWN) null
            else ring>0 && notifyVolume>0 && filter==NotificationManager.INTERRUPTION_FILTER_ALL && audio.ringerMode==android.media.AudioManager.RINGER_MODE_NORMAL
        rows.add(SetupCheck("sound","Sonido y No molestar",soundOk,
            if(soundOk==true) "Volumen y modo de sonido permiten avisos en este teléfono. Comprueba también los teléfonos destinatarios"
            else "Revisa volumen de llamadas/notificaciones y No molestar. El sonido efectivo necesita una prueba", "sound","Revisar sonido"))
        val charge=c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level=charge?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
        val scale=charge?.getIntExtra(BatteryManager.EXTRA_SCALE,100) ?: 100
        val percent=if(level>=0 && scale>0) level*100/scale else -1
        rows.add(SetupCheck("charge","Carga del teléfono",if(percent<0) null else percent>25,if(percent<0) "No disponible" else when {
            percent<=15 -> "$percent% · Nivel crítico: conecta el cargador"
            percent<=25 -> "$percent% · Batería baja: conviene cargar"
            else -> "$percent%"
        }))
        rows.add(SetupCheck("recovery","Recuperación tras reiniciar",null,
            "${s.recoveryStatus}. Se intenta recuperar antes y después del primer desbloqueo. PIN de SIM, permisos y suspensión del fabricante pueden impedir avisos. Forzar detención requiere abrir de nuevo", "main","Volver al inicio"))
        val simState=runCatching { c.getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(sub)?.simState }.getOrNull()
        rows.add(SetupCheck("sim_lock","SIM preparada tras el arranque",when(simState) {
            TelephonyManager.SIM_STATE_READY->true; TelephonyManager.SIM_STATE_PIN_REQUIRED,TelephonyManager.SIM_STATE_PUK_REQUIRED->false; else->null
        },when(simState) {
            TelephonyManager.SIM_STATE_READY->"La SIM informa de estado preparado. Comprueba llamadas y SMS"
            TelephonyManager.SIM_STATE_PIN_REQUIRED->"La SIM necesita su PIN. La app no puede desbloquearla automáticamente"
            TelephonyManager.SIM_STATE_PUK_REQUIRED->"La SIM necesita su PUK"
            else->"No se ha podido confirmar el estado de la SIM"
        },"network","Abrir red móvil"))
        val contacts=s.contacts().filter { it.enabled }
        val valid=contacts.mapNotNull { AlertMessage.normalizePhone(it.phone) }.distinct()
        rows.add(SetupCheck("contacts","Destinatarios",contacts.isNotEmpty() && valid.size==contacts.size,
            "${valid.size} teléfonos válidos y activos. Se intenta SMS y, si están activadas, llamadas a todos; un fijo puede simplemente no recibir el SMS","contacts","Editar destinatarios"))
        val smsOrigin=AlertMessage.normalizePhone(s.smsOriginPhone)
        val callOrigin=AlertMessage.normalizePhone(s.callOriginPhone)
        val originOk=smsOrigin!=null && (!s.callsEnabled || callOrigin!=null)
        rows.add(SetupCheck("contact_origin","Origen comunicado a los contactos",when { contacts.isEmpty()->null; else->originOk },
            when {
                contacts.isEmpty()->"Se configurará cuando añadas destinatarios"
                !originOk->"Pendiente: configura el número de origen de SMS${if(s.callsEnabled) " y llamadas" else ""}. Los SMS informativos nuevos quedarán en cola hasta entonces"
                s.callsEnabled && smsOrigin==callOrigin->"Llamadas y SMS indicados como procedentes de $smsOrigin${s.alertOriginName.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}"
                s.callsEnabled->"SMS: $smsOrigin · llamadas: $callOrigin${s.alertOriginName.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}"
                else->"SMS: $smsOrigin${s.alertOriginName.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}"
            }))
        val ids=s.deviceIds(); val activeIds=s.activeDeviceIds()
        rows.add(SetupCheck("devices","Botones autorizados",activeIds.isNotEmpty(),if(ids.isEmpty()) "Pendiente de recibir y autorizar el Shelly" else "${ids.size} autorizado/s · ${activeIds.size} activo/s","devices","Gestionar botones"))
        val companionSupported=CompanionSupport.supported(c)
        val companionMissing=if(companionSupported) activeIds.filterNot { CompanionSupport.isAssociated(c,it) } else activeIds
        rows.add(SetupCheck("companion","Refuerzo Android del botón",when {
            activeIds.isEmpty() -> null
            !companionSupported -> null
            companionMissing.isEmpty() -> true
            else -> false
        },when {
            activeIds.isEmpty() -> "Añade primero un botón"
            !companionSupported -> "Este Android no ofrece CompanionDeviceManager; se mantiene la escucha BLE normal"
            companionMissing.isEmpty() -> "Todos los botones activos están asociados con Android para reforzar la vigilancia en reposo"
            else -> "${companionMissing.size} botón(es) activo(s) sin asociación Android. Vincúlalos desde Botones vinculados"
        },"devices","Gestionar botones"))
        rows.add(SetupCheck("button_events","Pulsaciones de alarma",null,
            s.triggerEvents.sorted().joinToString(" · ") { PanicGesture.eventName(it) },"devices","Gestionar botón"))
        ids.forEach { id ->
            val nowWall=System.currentTimeMillis(); val nowElapsed=android.os.SystemClock.elapsedRealtime(); val boot=com.julian.panicbutton.alert.AlertRecord.bootCount(c)
            val signalAge=ButtonHealthPolicy.signalAgeMs(
                s.lastSeen(id),s.lastSeenElapsed(id),s.lastSeenBoot(id),nowWall,nowElapsed,boot
            )
            val signalState=ButtonHealthPolicy.signalState(signalAge)
            val signalAgeText=ButtonHealthPolicy.ageShort(signalAge)
            val monitoringAge=ButtonHealthPolicy.ageMs(
                s.lastSeen(id),s.lastSeenElapsed(id),s.lastSeenBoot(id),
                s.monitoringStartedWall,s.monitoringStartedElapsed,s.monitoringStartedBoot,
                nowWall,nowElapsed,boot
            )
            val seenThisBoot=ButtonHealthPolicy.seenThisBoot(s.lastSeenElapsed(id),s.lastSeenBoot(id),boot)
            val battery=s.deviceBattery(id); val encrypted=s.deviceEncrypted(id)
            val batteryAge=ButtonHealthPolicy.readingAgeMs(
                s.deviceBatteryWall(id),s.deviceBatteryElapsed(id),s.deviceBatteryBoot(id),
                nowWall,nowElapsed,boot
            )
            val batteryFresh=ButtonHealthPolicy.batteryFresh(batteryAge)
            val protocolId=s.deviceProtocol(id)
            val protocolLabel=PanicDeviceRegistry.protocolLabel(protocolId)
            val heartbeatExpected=PanicDeviceRegistry.heartbeatExpected(protocolId)
            val modelId=s.deviceModelId(id)
            val model=s.deviceModelName(id) ?: PanicDeviceRegistry.modelName(protocolId,modelId)
            val firmware=s.deviceFirmware(id)
            val modelMismatch=!PanicDeviceRegistry.modelMatches(protocolId,modelId)
            val detail=buildString {
                append(when {
                    signalAge==null -> "Sin beacon/pulsación recibida"
                    !seenThisBoot -> "Última señal anterior al reinicio: hace ${signalAgeText ?: "?"} · esperando señal en este arranque"
                    !heartbeatExpected -> "Última actividad BLE hace ${signalAgeText ?: "?"}"
                    signalState==ButtonHealthPolicy.SignalState.FRESH -> "Botón OK · última señal BLE hace ${signalAgeText ?: "?"}"
                    signalState==ButtonHealthPolicy.SignalState.DELAYED -> "Señal no reciente · hace ${signalAgeText ?: "?"}"
                    signalState==ButtonHealthPolicy.SignalState.DEGRADED -> "Vigilancia degradada · señal hace ${signalAgeText ?: "?"}"
                    else -> "Botón no detectado · señal hace ${signalAgeText ?: "?"}"
                })
                if(battery!=null && batteryFresh) {
                    append(" · batería $battery%")
                    if(ButtonHealthPolicy.criticalBattery(battery)) append(" CRÍTICA")
                    else if(ButtonHealthPolicy.lowBattery(battery)) append(" baja")
                } else append(" · batería desconocida — sin datos recientes")
                append(" · $protocolLabel")
                if(model!=null) append(" · $model${firmware?.let { " · firmware $it" } ?: ""}")
                if(modelMismatch) append(" · MODELO NO ESPERADO")
                if(encrypted==true) append(" · paquete cifrado no compatible: pulsaciones no descifrables")
            }
            val ok=when {
                encrypted==true -> false
                modelMismatch -> false
                heartbeatExpected && ButtonHealthPolicy.degraded(monitoringAge) -> false
                seenThisBoot && signalAge!=null && batteryFresh && !ButtonHealthPolicy.lowBattery(battery) -> true
                else -> null
            }
            rows.add(SetupCheck("seen_$id","Señal de ${s.deviceName(id)}",ok,detail,"devices","Gestionar botón"))
        }
        val nowElapsed=android.os.SystemClock.elapsedRealtime()
        val currentBoot=com.julian.panicbutton.alert.AlertRecord.bootCount(c)
        val healthAge=ButtonHealthPolicy.readingAgeMs(
            s.healthLastCheckedWall,s.healthLastCheckedElapsed,s.healthLastCheckedBoot,
            System.currentTimeMillis(),nowElapsed,currentBoot
        )
        val healthChecked=healthAge?.let { "hace ${it/60_000L} min" } ?: s.healthLastCheckedWall.takeIf { it>0L }?.let {
            java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(java.util.Date(it))
        }
        val healthVerified=ButtonHealthPolicy.healthVerifiedThisBoot(
            s.healthLastCheckedElapsed,s.healthLastCheckedBoot,nowElapsed,currentBoot
        )
        val healthOk=when {
            !s.monitoringEnabled -> null
            s.healthIssueSignature.isNotEmpty() -> false
            !healthVerified -> null
            else -> true
        }
        val healthDetail=when {
            !s.monitoringEnabled -> "Supervisión detenida"
            s.healthLastCheckedWall<=0L && s.healthLastCheckedElapsed<0L -> "Supervisión pendiente: aún no se ha ejecutado una comprobación"
            !healthVerified -> s.healthStatus + (healthChecked?.let { " · última comprobación $it; estado actual pendiente de verificar" } ?: " · comprobación pendiente")
            else -> s.healthStatus + (healthChecked?.let { " · última comprobación $it" } ?: "")
        }
        rows.add(SetupCheck("health","Supervisión automática",healthOk,healthDetail,"main","Volver al inicio"))
        rows.add(SetupCheck("monitor","Vigilancia y escucha",PanicService.running && s.monitoringEnabled && BleScanner.redundantReady,
            when {
                !s.monitoringEnabled->"Desactivada. Actívala desde la pantalla principal"
                !PanicService.running->"El servicio no está ejecutándose. Abre y reactiva"
                !BleScanner.registeredInProcess && !BleScanner.liveRegisteredInProcess->"Las dos rutas BLE están pendientes. ${s.scanIssue}"
                !BleScanner.registeredInProcess->"Escucha directa activa; PendingIntent de respaldo pendiente. ${s.scanIssue}"
                !BleScanner.liveRegisteredInProcess->"PendingIntent activo; escucha directa del servicio pendiente. ${s.scanIssue}"
                else->"Servicio en ejecución con escucha BLE redundante (PendingIntent + directa). La recepción física necesita una prueba"
            },"main","Volver al inicio"))
        return rows
    }
}

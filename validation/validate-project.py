"""Deep structural contract checks for Alerta BLE v1.6.0 release.

This validates the source package and the agreed safety contracts. It is not a
replacement for a full Android build or physical Samsung/SIM/Shelly tests.
"""
from pathlib import Path
import re
import xml.etree.ElementTree as ET
import zipfile
import wave
import array

root = Path(__file__).resolve().parents[1]

# XML/resource sanity.
for path in (root / 'app/src/main').rglob('*.xml'):
    ET.parse(path)
layout = (root / 'app/src/main/res/layout/activity_main.xml').read_text()
activity = (root / 'app/src/main/java/com/julian/panicbutton/MainActivity.kt').read_text()
ids = set(re.findall(r'@\+id/(\w+)', layout))
used = set(re.findall(r'\bbinding\.(\w+)', activity)) - {'root'}
assert used <= ids, f'Missing view ids: {used - ids}'

# Build stack: the known-good AndroidIDE baseline.
app_build = (root/'app/build.gradle').read_text()
root_build = (root/'build.gradle').read_text()
settings = (root/'settings.gradle').read_text()
props = (root/'gradle.properties').read_text()
wrapper = (root/'gradle/wrapper/gradle-wrapper.properties').read_text()
build_script = (root/'build-on-phone.sh').read_text()
assert 'versionCode 160' in app_build
assert 'versionName "1.6.0"' in app_build
assert 'compileSdk 34' in app_build and 'targetSdk 34' in app_build
assert "buildToolsVersion '34.0.4'" in app_build
assert "androidx.core:core-ktx:1.13.1" in app_build
assert "version '8.7.3'" in root_build
assert 'include(":app")' in settings
assert 'org.gradle.jvmargs' not in props
assert 'org.gradle.daemon=false' in props and 'org.gradle.workers.max=1' in props
assert 'gradle-8.9-bin.zip' in wrapper
assert 'APP_NAME="AlertaBLE_v1.6.0"' in build_script
assert 'JAVA_OPTS="-Xmx768m -XX:MaxMetaspaceSize=256m -Dfile.encoding=UTF-8"' in build_script
assert 'sh ./gradlew assembleDebug' in build_script
assert '--no-daemon' in build_script and '--max-workers=1' in build_script
assert 'android.aapt2FromMavenOverride="$HOME/.androidide/aapt2"' in build_script

# v1.1.2+: one actionable red/green shield card replaces the duplicate configuration/status controls.
assert '@drawable/ic_status_shield' in layout
assert '@android:drawable/checkbox_on_background' not in layout
assert '@+id/setupSummary' not in layout
assert '@+id/settingsButton' in layout and 'Configuración crítica pendiente' in layout
assert '@+id/findDeviceButton' in layout and 'BUSCAR BOTÓN' in layout
shield_xml = (root/'app/src/main/res/drawable/ic_status_shield.xml').read_text()
assert '#FFFFFFFF' in shield_xml
assert 'renderCriticalSetupStatus()' in activity
assert 'SetupChecks.criticalStatus(this)' in activity
assert 'locateDeviceFromHome()' in activity
assert 'binding.findDeviceButton.setOnClickListener' in activity
welcome=(root/'app/src/main/java/com/julian/panicbutton/sms/ContactWelcomeSms.kt').read_text()
assert 'Tu número registrado es ${contact.phone}' in welcome
assert 'Buzón de voz' in welcome
assert 'smsOriginPhone' in welcome and 'callOriginPhone' in welcome
assert 'Los SMS de AlertaBLE procederán de' in welcome
assert 'Elegir de Contactos' in activity and 'Introducir manualmente' in activity
assert 'ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE' in activity
assert 'store.queueWelcomeSms(contact)' in activity
assert 'trySendPendingWelcomeSms(showFeedback = true)' in activity
settings_activity=(root/'app/src/main/java/com/julian/panicbutton/setup/SettingsActivity.kt').read_text()
assert 'ContactWelcomeSms.send(this,contact)' in settings_activity or 'ContactWelcomeSms.send(this, contact)' in settings_activity
assert 'override fun onResume()' in settings_activity and 'trySendPendingWelcomeSms()' in settings_activity

# Manifest / boot recovery / no default-dialer regression.
manifest = (root / 'app/src/main/AndroidManifest.xml').read_text()
assert 'android.permission.SEND_SMS' in manifest
# v1.3.0 revises the v0.5.5 decision: RECEIVE_SMS is allowed ONLY for the OK reply of an alert
# contact (see validation/check-improvements-v1.3.0.py). The old command protocol stays removed.
assert 'AcknowledgementReceiver' not in manifest
assert 'android.permission.CALL_PHONE' in manifest
assert 'android.permission.READ_PHONE_STATE' in manifest
assert 'android.permission.WAKE_LOCK' in manifest
# v1.4.0: INTERNET exists ONLY for the official update channel (see validation/check-updates-v1.4.0.py).
assert manifest.count('android.permission.INTERNET') == 1
assert 'android.permission.RECORD_AUDIO' not in manifest
assert 'android.permission.READ_CONTACTS' not in manifest
assert 'android.permission.FOREGROUND_SERVICE_LOCATION' in manifest
assert 'android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE' in manifest
assert 'ACCESS_BACKGROUND_LOCATION' in manifest
assert 'android:allowBackup="false"' in manifest
assert 'android.telecom.InCallService' not in manifest
assert 'android.intent.action.DIAL' not in manifest
assert 'android.permission.USE_FULL_SCREEN_INTENT' not in manifest
assert '.telecom.PanicInCallService' not in manifest
assert 'android.intent.action.BOOT_COMPLETED' in manifest
assert 'android.intent.action.LOCKED_BOOT_COMPLETED' in manifest
assert 'android.intent.action.MY_PACKAGE_REPLACED' in manifest
ns='{http://schemas.android.com/apk/res/android}'
application=ET.fromstring(manifest).find('application')
required=['.service.RecoveryReceiver','.service.PanicService','.ble.BleScanReceiver','.sms.SmsStatusReceiver','.sms.ContactWelcomeSmsReceiver']
for name in required:
    node = next(n for n in application if n.get(ns+'name')==name)
    assert node.get(ns+'directBootAware')=='true', name

# Guided multi-button registration and global trigger policy.
settings_store=(root/'app/src/main/java/com/julian/panicbutton/data/SettingsStore.kt').read_text()
parser=(root/'app/src/main/java/com/julian/panicbutton/ble/BthomeParser.kt').read_text()
receiver=(root/'app/src/main/java/com/julian/panicbutton/ble/BleScanReceiver.kt').read_text()
assert 'startAddButtonSession()' in activity
assert 'showAddButtonNameDialog(address, detected)' in activity
assert 'now - startedAt >= 30_000' in activity
assert 'address in store.deviceIds()' in activity
assert 'android:text="Añadir botón"' in layout
assert 'Autorizar último botón detectado' not in layout
assert 'triggerEvents' in settings_store and 'deviceEnabled' in settings_store and 'activeDeviceIds' in settings_store
for code in ['EVENT_PRESS','EVENT_DOUBLE_PRESS','EVENT_TRIPLE_PRESS','EVENT_LONG_PRESS','EVENT_LONG_DOUBLE_PRESS','EVENT_LONG_TRIPLE_PRESS','EVENT_HOLD']:
    assert code in parser
assert 'eventCode !in store.triggerEvents' in receiver
assert '!store.deviceEnabled(address)' in receiver
assert 'if (!authorised) return' in receiver

# v1.1.x multiprotocol BLE architecture.
protocol=(root/'app/src/main/java/com/julian/panicbutton/ble/PanicButtonProtocol.kt').read_text()
gesture=(root/'app/src/main/java/com/julian/panicbutton/ble/PanicGesture.kt').read_text()
shelly_driver=(root/'app/src/main/java/com/julian/panicbutton/ble/ShellyBthomeDriver.kt').read_text()
scanner=(root/'app/src/main/java/com/julian/panicbutton/ble/BleScanner.kt').read_text()
assert 'interface PanicDeviceDriver' in protocol and 'object PanicDeviceRegistry' in protocol
assert 'data class PanicAdvertisement' in protocol and 'ShellyBthomeDriver' in protocol
assert 'object PanicGesture' in gesture and 'EVENT_LONG_PRESS = 0x04' in gesture
assert 'PROTOCOL_ID = "shelly-bthome-v2"' in shelly_driver and 'BTHOME_UUID' in shelly_driver
assert 'PanicDeviceRegistry.parse(result)' in receiver
assert 'PanicDeviceRegistry.discoveryFilters()' in scanner
assert 'deviceProtocol' in settings_store and 'lastSeenProtocol' in settings_store
assert 'store.addDevice(address, name, store.lastSeenProtocol(address))' in activity
assert 'PanicDeviceRegistry.supportsShellyMaintenance(protocolId)' in activity

# v0.5.12: Shelly Beacon Mode is a contained, explicit maintenance operation.
beacon=(root/'app/src/main/java/com/julian/panicbutton/ble/ShellyBeaconConfigurator.kt').read_text()
assert 'de8a5aac-a99b-c315-0c80-60d4cbb51225' in beacon
assert 'cb9e957e-952d-4761-a7e1-4416494a5bfa' in beacon
assert 'BUZZER_LEVEL_UUID' in beacon and 'Phase.VERIFYING_BEACON' in beacon and 'Phase.VERIFYING_BUZZER' in beacon
assert 'createBond()' in beacon and 'BluetoothDevice.ACTION_BOND_STATE_CHANGED' in beacon
assert 'Comprobar baliza + buzzer Shelly' in activity
assert 'shellyMaintenanceActive' in activity
assert 'runCatching { BleScanner(this).stop() }' in activity
# Beacon configuration must never alter panic-service/SMS/call contracts.
assert 'PanicService.TRIGGER' not in beacon and 'PanicService.SIMULATE' not in beacon


# Critical configuration is committed synchronously before relying on it across reboot/process death.
assert 'No se pudieron guardar los contactos' in settings_store
assert 'No se pudo guardar la SIM de SMS' in settings_store
assert 'No se pudo guardar la SIM de llamadas' in settings_store
assert 'No se pudieron guardar las rondas' in settings_store
assert 'No se pudieron guardar las pulsaciones' in settings_store
assert 'No se pudo autorizar el botón' in settings_store
assert 'No se pudo guardar el estado de avisos reales' in settings_store

# BTHome telemetry: encrypted packets are detected but deliberately not guessed/decrypted yet.
assert 'parseAdvertisement' in parser and 'batteryPercent' in parser and 'encrypted' in parser
assert 'takeIf { it in 0..100 }' in parser
assert 'if (encrypted) return Advertisement(null, null, false, true, version)' in parser
assert 'deviceTelemetry' in settings_store and 'deviceBattery' in settings_store and 'deviceEncrypted' in settings_store
assert 'batteryObserved' in parser and 'batteryObserved: Boolean' in settings_store
assert 'remove("battery_$id")' in settings_store
assert 'deviceBatteryElapsed' in settings_store and 'deviceBatteryBoot' in settings_store
assert 'batteryPercent != null && batteryPercent in 0..100' in settings_store
assert 'DEVICE_TYPE_OBJECT_ID = 0xF0' in parser and 'FIRMWARE_RC_OBJECT_ID = 0xF1' in parser and 'FIRMWARE_MAIN_OBJECT_ID = 0xF2' in parser
assert 'SHELLY_BLU_BUTTON_TOUGH_1_ZB_TYPE = 0x17' in parser
assert 'deviceModelId' in settings_store and 'deviceFirmware' in settings_store
assert 'advertisement.deviceTypeId' in receiver and 'advertisement.firmwareLabel' in receiver
locator=(root/'app/src/main/java/com/julian/panicbutton/ble/ShellyFindMyDevice.kt').read_text()
assert 'FIND_MY_DEVICE_UUID' in locator and '5b026510-4088-c297-46d8-be6c736a087b' in beacon
assert 'Localizar botón (hacer sonar)' in activity
assert 'PanicService.TRIGGER' not in locator and 'PanicService.SIMULATE' not in locator

# Messaging: no OK-CODE/LLAMAME command protocol; all contacts are independently queued.
message=(root/'app/src/main/java/com/julian/panicbutton/sms/AlertMessage.kt').read_text()
journal=(root/'app/src/main/java/com/julian/panicbutton/alert/AlertStore.kt').read_text()
sms_sender=(root/'app/src/main/java/com/julian/panicbutton/sms/SmsSender.kt').read_text()
sms_progress=(root/'app/src/main/java/com/julian/panicbutton/sms/SmsProgress.kt').read_text()
assert 'LLAMAME' not in message and 'responde por SMS OK' not in message and 'Ref $token' not in message
assert not (root/'app/src/main/java/com/julian/panicbutton/sms/AcknowledgementReceiver.kt').exists()
assert 'contacts.forEach { sms.add(SmsJob' in journal
assert 'WAITING_SERVICE' in sms_sender and 'WAITING_SERVICE' in sms_progress
assert 'Servicio móvil recuperado. Reintentando aviso' in sms_sender
assert 'MAX_SMS_ATTEMPTS = 5' in (root/'app/src/main/java/com/julian/panicbutton/alert/AlertPolicy.kt').read_text()
assert 'UNKNOWN_RETRY_DELAY_MS = 75_000L' in (root/'app/src/main/java/com/julian/panicbutton/alert/AlertPolicy.kt').read_text()
assert 'unknownRetries==0' in sms_progress
assert 'Manifest.permission.READ_PHONE_STATE' in sms_sender
assert 'Falta permiso para comprobar la SIM y recuperar SMS' in sms_sender
# If service state is temporarily unknowable we probe in a bounded way rather than deadlocking forever.
assert 'Estado de red temporalmente no comprobable. Reintento controlado' in sms_sender

# Same-journal reiterated alert: preserve call position and append rounds/SMS/history.
service=(root/'app/src/main/java/com/julian/panicbutton/service/PanicService.kt').read_text()
policy=(root/'app/src/main/java/com/julian/panicbutton/alert/AlertPolicy.kt').read_text()
assert 'RETRIGGER_COOLDOWN_MS = 60_000L' in policy
assert 'current.latestSource=source' in service
assert 'current.triggerHistory.add' in service
assert 'current.plannedCallRounds += current.callRounds' in service
assert 'current.enqueue(AlertMessage.initial' in service
assert 'current.automationUntilAge=maxOf' in service
assert 'current.trackingUntilAge=maxOf(current.trackingUntilAge, age+AlertPolicy.TRACKING_WINDOW_MS)' in service
assert 'current.followUpStarted=false' in service
assert '(current.status=="OPEN" && current.tracking(context))' in service
assert 'current.callIndex=0' not in service
assert 'latestSource' in journal and 'triggerHistory' in journal
assert 'put("latestSource", a.latestSource)' in journal and 'put("triggerHistory", JSONArray(a.triggerHistory.toList()))' in journal

# Call cascade remains normal Android/Samsung dialer, sequential, speaker requested.
cascade=(root/'app/src/main/java/com/julian/panicbutton/telecom/CallCascade.kt').read_text()
assert 'a.plannedCallRounds' in cascade
assert 'telecom.placeCall' in cascade
assert 'TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE' in cascade
assert 'telecom.isInCall' in cascade
assert 'START_CONFIRM_MS = 20_000L' in cascade
assert 'CALL_GAP_MS = 5_000L' in policy

# Two-phase emergency: 30-minute full automation + location follow-up to 2 h from latest trigger.
location=(root/'app/src/main/java/com/julian/panicbutton/location/LocationPolicy.kt').read_text()
assert 'WINDOW_MS = 30 * 60_000L' in policy
assert 'TRACKING_WINDOW_MS = 2 * 60 * 60_000L' in policy
assert 'fun mayTrack' in policy and 'fun mayRetrySms' in policy
assert 'trackingUntilAge' in journal and 'followUpStarted' in journal
assert 'trackingOnly' in (root/'app/src/main/java/com/julian/panicbutton/alert/SmsJob.kt').read_text()
assert 'stopFullPhaseQueued' in journal
assert 'a.status="AUTO_FINISHED"' in service
assert 'Alerta finalizada automáticamente: 2 h desde la última activación válida' in service
assert 'a.enqueue(body, trackingOnly=true)' in service
assert 'a.smsMayRetry(context,job)' in sms_sender
assert 'a.smsMayRetry(context,j)' in (root/'app/src/main/java/com/julian/panicbutton/sms/SmsStatusReceiver.kt').read_text()
assert 'alert?.status in setOf("COUNTDOWN", "OPEN", "UNRESOLVED")' in activity
assert 'a.status=="AUTO_FINISHED" -> "finalizada automáticamente"' in activity
assert 'automationWakeLock' in service and 'PowerManager.PARTIAL_WAKE_LOCK' in service
assert 'acquire(remaining+60_000L)' in service
assert 'releaseAutomationWake()' in service
assert 'TRACK_SAMPLE_INTERVAL_MS = 30_000L' in location
assert 'TRACK_UPDATE_MIN_MS = 5 * 60_000L' in location
assert 'TRACK_ACCURACY_UPDATE_MIN_MS = 5 * 60_000L' in location
assert 'TRACK_MOVEMENT_METRES = 150.0' in location
assert 'significantMovement(previous,candidate)' in service
assert 'significantAccuracyImprovement(previous.accuracyM,candidate.accuracyM)' in service
assert 'lastLocationSentAge' in journal and 'lastLocationLat' in journal and 'lastLocationLon' in journal
assert 'a.latestSource' in service
assert 'val sinceTrigger=(age-a.lastTriggerAge).coerceAtLeast(0L)' in service
assert 'if(sinceTrigger < 20_000L) AlertFeedback.play' in service

# Separate simulation state from real-location tracking: screen retrigger must not be blocked by GPS tracking.
assert 'val tracking get()=instance?.searching==true' in service
assert 'val simulatingNow get()=instance?.simulating==true' in service
assert '!PanicService.simulatingNow' in activity
assert 'if (PanicService.simulatingNow && action !in setOf' in activity
# Old bug used busy (tracking || simulating) to block the big screen trigger.
assert 'if (!PanicService.busy)' not in activity
assert 'PanicService.busy &&' not in activity

# Health supervision: monotonic freshness, valid battery, phone battery, notification channel quality.
health=(root/'app/src/main/java/com/julian/panicbutton/ble/ButtonHealthPolicy.kt').read_text()
assert 'BEACON_EXPECTED_MS = 12_000L' in health and 'DEGRADED_AFTER_MS = 3 * 60_000L' in health and 'STALE_AFTER_MS = 5 * 60_000L' in health
assert 'LOW_BATTERY_PERCENT = 20' in health and 'CRITICAL_BATTERY_PERCENT = 10' in health and 'BATTERY_FRESH_MS = 5 * 60_000L' in health
assert 'healthLastCheckedElapsed' in settings_store and 'healthLastCheckedBoot' in settings_store
assert 'readingAgeMs' in health
assert 'healthCheck()' in service and 'healthIssueSignature' in service
assert 'phoneBattery in 0..15' in service and 'phoneBattery in 16..25' in service
assert 'areNotificationsEnabled' in service
assert 'problemChannel.importance<NotificationManager.IMPORTANCE_DEFAULT || problemChannel.sound==null' in service
assert 'hace ${it/60_000L} min' in (root/'app/src/main/java/com/julian/panicbutton/setup/SetupChecks.kt').read_text()
assert 'store.deviceBatteryElapsed(id),store.deviceBatteryBoot(id)' in activity

# v1.1.5 notifications: health-bound foreground shield + separate emergency/critical channels.
assert 'const val PROBLEMS_CHANNEL="critical_problems_v1"' in service
assert 'const val EMERGENCY_CHANNEL="emergency_v1"' in service
assert 'NotificationChannel(CHANNEL,"Vigilancia",NotificationManager.IMPORTANCE_LOW)' in service
assert 'setSound(null,null); enableVibration(false)' in service
assert '.setSmallIcon(snapshot.iconRes)' in service
assert 'refreshMonitoringNotificationIfChanged(nm,text)' in service
assert 'if(signature==lastMonitoringNotificationSignature) return' in service
assert 'lastMonitoringNotificationSignature=monitoringNotificationSignature()' in service
assert '.setSilent(true)' in service
assert 'enum class SurveillanceGrade { VERIFYING, VERIFIED, DEGRADED, COMPROMISED }' in service
assert 'STATUS_HEALTH_FRESH_MS = 75_000L' in service
assert 'healthAdvisorySignature' in settings_store and 'healthAdvisorySignature' in service
assert 'AlertaBLE · vigilancia verificada' in service
assert 'AlertaBLE · vigilancia degradada' in service
assert 'AlertaBLE · VIGILANCIA COMPROMETIDA' in service
assert 'ButtonHealthPolicy.SIGNAL_RECENT_MS' in service
assert 'seenThisBoot' in service
assert 'verificado ${checkedAt ?: "ahora"}' in service
assert 'R.color.status_warning' in service
assert 'RESTORE_STATUS_NOTIFICATION="restore_status_notification"' in service
assert '.setDeleteIntent(restore)' in service
assert '.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)' in service
assert 'fun restoreStatusNotification(context:Context)' in service
assert 'val service=instance ?: return' in service
assert 'instance!==service' in service
assert 'PanicService.RESTORE_STATUS_NOTIFICATION' in (root/'app/src/main/java/com/julian/panicbutton/service/ControlReceiver.kt').read_text()
assert 'R.drawable.ic_status_shield_ok' in service and 'R.drawable.ic_status_shield_alert' in service
assert (root/'app/src/main/res/drawable/ic_status_shield_ok.xml').exists()
assert (root/'app/src/main/res/drawable/ic_status_shield_alert.xml').exists()
assert 'NotificationCompat.Builder(this,EMERGENCY_CHANNEL)' in service
assert '.setContentTitle("AlertaBLE · EMERGENCIA ACTIVA")' in service
assert 'PendingIntent.getActivity(this,106,confirm' in service
assert '.putExtra(EXTRA_ALERT_ID,alert.id)' in service
assert '.addAction(0,"Cancelar alerta",cancel)' in service
assert 'NotificationCompat.Builder(context,PROBLEMS_CHANNEL)' in service
assert 'val critical=mutableListOf<String>()' in service and 'val advisory=mutableListOf<String>()' in service
assert '!pending && !live -> critical.add("las dos rutas de escucha BLE están detenidas")' in service
assert '!pending -> advisory.add("la escucha BLE PendingIntent de respaldo está pendiente")' in service
assert 'phoneBattery in 16..25) advisory.add' in service
assert 'ButtonHealthPolicy.lowBattery(battery)) advisory.add' in service
assert 'nm?.cancel(PROBLEM_NOTIFICATION_ID)' in service
assert 'nm?.cancel(EMERGENCY_NOTIFICATION_ID)' in service
assert 'La alerta de ${a.latestSource} sigue activa. La entrega de SMS no confirma' in service
assert 'PanicService.issue(context, store.scanIssue)' not in receiver
assert 'Cancelación directa ignorada' in (root/'app/src/main/java/com/julian/panicbutton/service/ControlReceiver.kt').read_text()

# Auditor F01-F06 regression contracts (v0.5.6).
sms_job=(root/'app/src/main/java/com/julian/panicbutton/alert/SmsJob.kt').read_text()
sms_sender=(root/'app/src/main/java/com/julian/panicbutton/sms/SmsSender.kt').read_text()
assert 'serviceLossObserved' in sms_job and 'AlertPolicy.serviceRetryReady(age,job.dueAge,job.serviceLossObserved,true)' in sms_sender and 'serviceRetryReady' in policy
assert 'job.serviceLossObserved = true' in sms_sender
assert 'MobileService.UNAVAILABLE' in cascade and 'se conserva el contacto pendiente' in cascade and 'SERVICE_PROBE_MS = 60_000L' in cascade
assert 'signalAgeMs' in health and 'healthVerifiedThisBoot' in health
assert 'seenThisBoot && signalAge!=null' in (root/'app/src/main/java/com/julian/panicbutton/setup/SetupChecks.kt').read_text()
assert 'promoteLocationForegroundIfPossible' in service
assert 'Ubicación temporalmente desactivada o sin permiso. Se seguirá comprobando durante la alerta' in service
assert 'if(!locationForeground) a.locationDone=true' not in service
assert 'SmsSender(this).reconcile(a)' in service
assert 'Resultado de envío desconocido; terminó la ventana antes de poder confirmarlo' in (root/'app/src/main/java/com/julian/panicbutton/sms/SmsProgress.kt').read_text()

# Auditor v0.5.6 follow-up R02-R05 contracts (v0.5.7).
assert 'locationProviderAndPermissionAvailable' in service
assert 'return locationForeground || Build.VERSION.SDK_INT<29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)' in service
assert 'if(locationForeground && locationProviderAndPermissionAvailable()) return true' in service
assert 'if(searching) releaseSearch()\n                    locationForeground=false' not in service
assert 'if(!job.serviceLossObserved)' in sms_sender and 'if(changed) journal.save(a)' in sms_sender
assert 'createForPhoneAccountHandle(account)' in cascade
assert 'else -> active.map { it.subscriptionId }' not in cascade
assert '.setData(Uri.parse("alertable://cancel/${Uri.encode(alert.id)}"))' in service

# UI + operating-mode contract: test/real selection is automatic, never a manual SMS-label switch.
colors=(root/'app/src/main/res/values/colors.xml').read_text()
assert 'android:text="CANCELAR ALERTA ACTIVA"' in layout
assert 'android:textColor="@android:color/white"' in layout
assert 'ACTIVAR VIGILANCIA REAL' in layout
assert '@+id/modeText' in layout
assert 'testLabelSwitch' not in layout and 'scanButton' not in layout and 'buttonTestText' not in layout
assert 'Registro de actividad' in layout and 'Registro de prueba' not in layout
assert '· Prototipo' not in activity
assert 'binding.testLabelSwitch' not in activity and 'binding.scanButton' not in activity
assert 'MANTENER PARA PRUEBA COMPLETA' in activity
assert 'startFullTest()' in activity
assert 'INICIAR PRUEBA' in activity
assert 'createAlert(this,source,true)' in service
assert 'createAlert(this,intent.getStringExtra(EXTRA_SOURCE) ?: "Pantalla",false)' in service
assert 'settings.testLabel, settings.callsEnabled' not in service
assert 'PRUEBA completa iniciada por $source' in service
assert 'SIMULACIÓN · no se envían SMS ni se realizan llamadas' not in service
assert 'simulationStep()' not in service
assert 'PanicService.triggerFromBle(context, store.deviceName(address))' in receiver
assert 'if(store.monitoringEnabled)' in service and '.setAction(SIMULATE).putExtra(EXTRA_SOURCE,source)' in service
assert 'styleCancelButton(true)' in activity
assert 'binding.cancelButton.backgroundTintList = ColorStateList.valueOf(color)' in activity
assert 'binding.cancelButton.setTextColor(Color.WHITE)' in activity
assert '¿Cancelar la alerta activa?' in activity
assert 'alert != null && alert.status in setOf("COUNTDOWN", "OPEN", "UNRESOLVED")' in activity
assert '.setPositiveButton("ACTIVAR VIGILANCIA Y AVISOS")' in activity
assert 'Activar para probar' not in activity
assert 'ACTIVAR PARA PROBAR' not in activity
assert 'Advertencias pendientes (la activación sigue siendo REAL)' in activity

# v1.0.3: idle BLE resilience uses two independent scan paths plus heartbeat repair.
ble_scanner=(root/'app/src/main/java/com/julian/panicbutton/ble/BleScanner.kt').read_text()
companion_service=(root/'app/src/main/java/com/julian/panicbutton/companion/AlertaCompanionService.kt').read_text()
setup_checks=(root/'app/src/main/java/com/julian/panicbutton/setup/SetupChecks.kt').read_text()
assert 'fun startLive' in ble_scanner and 'ScanCallback()' in ble_scanner
assert 'fun repair' in ble_scanner and 'start(monitor, force = true)' in ble_scanner and 'startLive(monitor, force = true)' in ble_scanner
assert 'ids.map { ScanFilter.Builder().setDeviceAddress(it).build() }' in ble_scanner
assert 'CALLBACK_TYPE_ALL_MATCHES' in ble_scanner
assert 'redundantReady' in ble_scanner
assert '@Synchronized' in receiver and 'processResult(context: Context, result: ScanResult, path: String)' in receiver
assert 'BLE_WATCHDOG_STALE_MS = 60_000L' in service
assert 'BLE_PROACTIVE_REFRESH_MS = 10 * 60_000L' in service
assert 'scanner.repair(true,reason)' in service
assert 'BleScanner.liveRegisteredInProcess' in service
assert 'handleDisappeared' in companion_service and 'scanner.start(true, force = true)' in companion_service
assert 'PanicService.wake(this)' in companion_service
assert 'BleScanner.redundantReady' in setup_checks
assert 'lastBleRepairWall' in settings_store and 'bleRepairCount' in settings_store

# Audio assets are non-empty mono PCM waves.
for name in ['alerta_recibida','alerta_prueba','nadie_confirma','nadie_final']:
    with wave.open(str(root/f'app/src/main/res/raw/{name}.wav'),'rb') as w:
        assert w.getnchannels()==1 and w.getsampwidth()==2 and 1<w.getnframes()/w.getframerate()<7
        assert max(map(abs,array.array('h',w.readframes(w.getnframes()))))>1000

# Complete wrapper jar.
with zipfile.ZipFile(root/'gradle/wrapper/gradle-wrapper.jar') as jar:
    assert jar.testzip() is None
    assert 'org/gradle/wrapper/GradleWrapperMain.class' in jar.namelist()

print(
    f'OK: v1.6.0 structural contract passed: XML + {len(used)} ViewBinding refs, AndroidIDE stack, boot recovery, '
    'multi-button policy, same-journal retrigger, modem-safe SMS recovery, call-outage preservation, bounded wake lock, recoverable location tracking, '
    'BTHome health telemetry, tiered quiet/critical/emergency notifications, screen retrigger separation and enforced green cancel/real-activation UI.'
)

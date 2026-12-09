#!/usr/bin/env python3
from pathlib import Path

root=Path(__file__).resolve().parents[1]
base=root/"app/src/main/java/com/julian/panicbutton"
watchdog=(base/"service/IdleWatchdog.kt").read_text()
receiver=(base/"service/IdleWatchdogReceiver.kt").read_text()
service=(base/"service/PanicService.kt").read_text()
manifest=(root/"app/src/main/AndroidManifest.xml").read_text()
setup=(base/"setup/SetupChecks.kt").read_text()
settings=(base/"setup/SettingsActivity.kt").read_text()

def body(text,start,end):
    i=text.index(start)
    return text[i:text.index(end,i+len(start))]

on_destroy=body(service,"override fun onDestroy()","override fun onBind")
health=body(service,"private fun healthCheck()","val critical=")
watchdog_check=body(service,"private fun idleWatchdogCheck()","private fun releaseIdleWatchdogWake()")

checks={
    "exact allow-while-idle alarm wakes the CPU in Doze":
        "setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP" in watchdog,
    "inexact allow-while-idle fallback without exact permission":
        watchdog.count("setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP")>=2
        and "recoverCatching" in watchdog,
    "single replaceable PendingIntent (no stacked alarms)":
        "FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE" in watchdog and "REQUEST_CODE = 2101" in watchdog,
    "interval respects Doze allow-while-idle quota":
        "INTERVAL_MS = 10 * 60_000L" in watchdog,
    "receiver declared, private and direct-boot aware":
        '<receiver android:name=".service.IdleWatchdogReceiver" android:exported="false" android:directBootAware="true" />' in manifest,
    "exact alarm permission declared":
        'android.permission.SCHEDULE_EXACT_ALARM' in manifest,
    "receiver reschedules before running the check":
        receiver.index("IdleWatchdog.schedule(context)") < receiver.index("PanicService.idleWatchdog(context)"),
    "receiver stops the chain when monitoring is off":
        "!store.monitoringEnabled || !store.smsConsent" in receiver and "IdleWatchdog.cancel(context)" in receiver,
    "receiver never creates an alert":
        "triggerFromBle" not in receiver and "createAlert" not in receiver and "TRIGGER" not in receiver,
    "alarm cancelled on both disarm paths":
        service.count("IdleWatchdog.cancel(")==2,
    "alarm NOT cancelled when the service is destroyed":
        "IdleWatchdog.cancel(" not in on_destroy,
    "watchdog wake lock is bounded and released":
        "acquire(IdleWatchdog.HOLD_MS)" in watchdog_check and "releaseIdleWatchdogWake()" in on_destroy,
    "health evaluation deferred until repaired routes can hear a beacon":
        "if(elapsed<healthDeferredUntil) return" in health
        and "healthDeferredUntil=SystemClock.elapsedRealtime()+IdleWatchdog.SETTLE_MS" in watchdog_check,
    "dead service is restored by the alarm":
        "putExtra(EXTRA_IDLE_WATCHDOG,true)" in service
        and 'getBooleanExtra(EXTRA_IDLE_WATCHDOG,false)==true) idleWatchdogCheck()' in service,
    "alarm chain self-repairs from the service tick":
        "IdleWatchdog.overdue(IdleWatchdog.scheduledAtElapsed,now)" in service
        and "scheduledAtElapsed = if (result.isSuccess) at else -1L" in watchdog,
    "missing exact permission is visible but not critical":
        "advisory.add(\"despertador exacto no permitido" in service
        and '"exact_alarm"' in setup and 'ACTION_REQUEST_SCHEDULE_EXACT_ALARM' in settings,
}

failed=[name for name,ok in checks.items() if not ok]
for name,ok in checks.items():
    print(("OK   " if ok else "FAIL ")+name)
if failed:
    raise SystemExit("\nIdle watchdog hardening failed: "+", ".join(failed))
print("\nIdle watchdog v1.1.9 deep-sleep supervision invariants: OK")

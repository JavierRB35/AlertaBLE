#!/usr/bin/env python3
from pathlib import Path

root=Path(__file__).resolve().parents[1]
panic=(root/"app/src/main/java/com/julian/panicbutton/service/PanicService.kt").read_text()
welcome=(root/"app/src/main/java/com/julian/panicbutton/sms/ContactWelcomeSms.kt").read_text()
receiver=(root/"app/src/main/java/com/julian/panicbutton/sms/ContactWelcomeSmsReceiver.kt").read_text()
settings=(root/"app/src/main/java/com/julian/panicbutton/data/SettingsStore.kt").read_text()
main=(root/"app/src/main/java/com/julian/panicbutton/MainActivity.kt").read_text()
setup=(root/"app/src/main/java/com/julian/panicbutton/setup/SetupChecks.kt").read_text()
calls=(root/"app/src/main/java/com/julian/panicbutton/telecom/CallCascade.kt").read_text()

checks = {
    "R1 uses explicit test/real transition policy":
        "AlertModePolicy.transition(current.test,testMode)" in panic,
    "R1 closes persisted test on ARM":
        'a.test && a.status in setOf("COUNTDOWN","OPEN","UNRESOLVED")' in panic
        and 'a.stopQueued("Prueba cerrada al activar vigilancia real")' in panic,
    "R2 test notification opens confirmation activity":
        'setAction(CONFIRM_CANCEL)' in panic
        and 'PendingIntent.getActivity(this,107,confirm' in panic,
    "R2 cancellation is bound to alert id":
        'putExtra(EXTRA_ALERT_ID,activeTest.id)' in panic
        and 'alert.id!=expectedId' in main,
    "R3 welcome SMS registers sent callbacks":
        'ContactWelcomeSmsReceiver::class.java' in welcome
        and '"sent"' in welcome and '"delivered"' in welcome,
    "R3 request is persisted before modem submission":
        ('store.beginWelcomeSms(safeContact,token,parts.size)' in welcome or 'store.beginWelcomeSms(safeContact,token,parts.size,attempt)' in welcome),
    "R3 pending welcome is removed only after confirmed sent":
        'if(updated.state=="SENT")' in receiver
        and 'store.removePendingWelcomeSms(phone)' in receiver,
    "R3 tracks requested/sent/delivered":
        '"REQUESTED"' in settings and '"SENT"' in settings and '"DELIVERED"' in settings,
    "R4 health checks selected call SIM service":
        'cascade.mobileService(callAccount)' in panic,
    "R4 setup displays call network separately":
        '"call_network"' in setup and 'CallCascade(c).mobileService(callAccount)' in setup,
    "R4 call cascade exposes shared account-specific probe":
        'fun mobileService(account: PhoneAccountHandle?): MobileService' in calls,
}

failed=[name for name,ok in checks.items() if not ok]
for name,ok in checks.items():
    print(("OK   " if ok else "FAIL ")+name)
if failed:
    raise SystemExit("\nHardening regression check failed: "+", ".join(failed))
print("\nHardening v1.1.7 invariants: OK")

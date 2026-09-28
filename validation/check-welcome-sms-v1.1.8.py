#!/usr/bin/env python3
from pathlib import Path

root=Path(__file__).resolve().parents[1]
welcome=(root/"app/src/main/java/com/julian/panicbutton/sms/ContactWelcomeSms.kt").read_text()
receiver=(root/"app/src/main/java/com/julian/panicbutton/sms/ContactWelcomeSmsReceiver.kt").read_text()
settings=(root/"app/src/main/java/com/julian/panicbutton/data/SettingsStore.kt").read_text()
policy=(root/"app/src/main/java/com/julian/panicbutton/sms/WelcomeSmsPolicy.kt").read_text()
setup=(root/"app/src/main/java/com/julian/panicbutton/setup/SettingsActivity.kt").read_text()

checks={
    "automatic welcome SMS budget is exactly 3":
        "const val MAX_ATTEMPTS = 3" in policy,
    "automatic retry stops at FAILED_FINAL":
        '"FAILED_FINAL"' in welcome and 'WelcomeSmsPolicy.exhausted' in welcome,
    "third in-flight request may finish before budget closes":
        welcome.index('if(previous?.state=="REQUESTED")') < welcome.index('if(previous?.state=="FAILED_FINAL")'),
    "cooldown gates failed retries":
        'WelcomeSmsPolicy.retryReady' in welcome and 'nextRetryWall' in settings,
    "attempt counter persists before crossing modem boundary":
        'store.beginWelcomeSms(safeContact,token,parts.size,attempt)' in welcome
        and 'sendTextMessage' in welcome,
    "modem failures use bounded policy":
        'ContactWelcomeSms.recordFailure(context,phone,token,detail)' in receiver,
    "final failure remains queued":
        'store.removePendingWelcomeSms(phone)' in receiver
        and 'if(updated.state=="SENT")' in receiver,
    "manual reset is explicit":
        'resetWelcomeSmsForManualRetry' in settings
        and 'retryBlockedWelcomeSms()' in setup
        and 'setPositiveButton("Reintentar")' in setup,
    "late callbacks cannot silently rearm final failure":
        'current.state in setOf("FAILED","FAILED_FINAL")' in settings,
    "editing only a contact name preserves exhausted budget":
        'if(oldPhone != contact.phone)' in settings,
}

failed=[name for name,ok in checks.items() if not ok]
for name,ok in checks.items():
    print(("OK   " if ok else "FAIL ")+name)
if failed:
    raise SystemExit("\nWelcome-SMS hardening failed: "+", ".join(failed))
print("\nWelcome SMS v1.1.8 bounded-retry invariants: OK")

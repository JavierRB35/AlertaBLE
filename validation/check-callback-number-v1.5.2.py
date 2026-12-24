#!/usr/bin/env python3
"""v1.5.2: alert SMS write the number to call back instead of only "este telefono"."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/julian/panicbutton'
msg = (src / 'sms/AlertMessage.kt').read_text(encoding='utf-8')
store = (src / 'alert/AlertStore.kt').read_text(encoding='utf-8')
service = (src / 'service/PanicService.kt').read_text(encoding='utf-8')

checks = {
    'number written when valid': '"Llama al $phone"' in msg and 'val phone = normalizePhone(callbackPhone)' in msg,
    'old wording only as fallback': msg.count('"Llama a este telefono"') == 1 and 'Llama a este telefono.' not in msg,
    'first SMS uses it': '${callLine(callbackPhone)}; si comunica, insiste.' in msg,
    'location SMS use it': msg.count('${callLine(callbackPhone)}.') == 3,
    'call origin preferred over SMS origin': 'normalizePhone(callOrigin) ?: normalizePhone(smsOrigin)' in msg,
    'captured at alert creation': 'callbackPhone=AlertMessage.callbackPhone(settings.callOriginPhone,settings.smsOriginPhone)' in service,
    'persisted and migrated': 'put("callbackPhone", a.callbackPhone)' in store and 'o.optString("callbackPhone", "")' in store,
    'repeat press and location use the record': 'current.emergencyText,true,current.callbackPhone' in service and 'a.latestSource,a.callbackPhone' in service,
}
failed = [n for n, ok in checks.items() if not ok]
for n, ok in checks.items():
    print(('OK   ' if ok else 'FAIL ') + n)
if failed:
    raise SystemExit('\nv1.5.2 callback number check failed: ' + ', '.join(failed))
print('\nCallback number v1.5.2 invariants: OK')

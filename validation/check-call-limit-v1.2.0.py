#!/usr/bin/env python3
from pathlib import Path

root=Path(__file__).resolve().parents[1]
src=root/"app/src/main/java/com/julian/panicbutton"
cascade=(src/"telecom/CallCascade.kt").read_text(encoding="utf-8")
policy=(src/"telecom/CallLimitPolicy.kt").read_text(encoding="utf-8")
record=(src/"alert/AlertStore.kt").read_text(encoding="utf-8")
service=(src/"service/PanicService.kt").read_text(encoding="utf-8")
settings=(src/"data/SettingsStore.kt").read_text(encoding="utf-8")
activity=(src/"setup/SettingsActivity.kt").read_text(encoding="utf-8")
checks_src=(src/"setup/SetupChecks.kt").read_text(encoding="utf-8")
manifest=(root/"app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")

checks={
    "ANSWER_PHONE_CALLS declared":
        'android.permission.ANSWER_PHONE_CALLS' in manifest,
    "cap options include no-limit and default is 5 min":
        'listOf(NO_LIMIT, 3, 5, 8, 12)' in policy and 'DEFAULT_MINUTES = 5' in policy,
    "policy refuses repeat, foreign call, ringing":
        '!alreadyRequested && !foreignCallSeen && offHook' in policy,
    "cap enforced only in IN_CALL of our token":
        'enforceCallLimit(a, telecom, age, journal)' in cascade
        and cascade.index('"IN_CALL" -> when (inCall)') < cascade.index('enforceCallLimit(a, telecom, age, journal)'),
    "ringing marks foreign call and never hangs up":
        'CALL_STATE_RINGING' in cascade and 'a.callForeignSeen = true' in cascade,
    "hang-up attempted once and persisted before result":
        'a.callHangupRequested = true' in cascade
        and cascade.index('a.callHangupRequested = true') < cascade.index('telecom.endCall()'),
    "endCall requires permission and API 28":
        'Manifest.permission.ANSWER_PHONE_CALLS' in cascade and 'SDK_INT >= 28' in cascade,
    "alert stop still does not hang up":
        'fun stopDialing' in cascade and 'endCall' not in cascade[cascade.index('fun stopDialing'):],
    "flags reset on every new call":
        cascade.count('a.callForeignSeen = false')>=1 and 'callForeignSeen = false' in record[record.index('fun finishCall'):record.index('companion object')],
    "cap captured at alert creation":
        'callMaxMs=com.julian.panicbutton.telecom.CallLimitPolicy.limitMs(settings.callMaxMinutes)' in service,
    "old journals keep no-limit behaviour":
        'o.optLong("callMaxMs", 0L)' in record,
    "flags persisted":
        'put("callHangupRequested"' in record and 'put("callForeignSeen"' in record,
    "setting persisted and normalized":
        'call_max_minutes_v1' in settings and 'CallLimitPolicy.normalize' in settings,
    "setting editable only with monitoring off":
        'fun chooseCallLimit' in activity and 'Desactiva la vigilancia antes de cambiar la duración' in activity,
    "permission card and health advisory":
        '"hangup"' in checks_src and '"hangup" ->' in activity
        and 'sin permiso para colgar llamadas largas' in service,
}

failed=[name for name,ok in checks.items() if not ok]
for name,ok in checks.items():
    print(("OK   " if ok else "FAIL ")+name)
if failed:
    raise SystemExit("\nCall-limit checks failed: "+", ".join(failed))
print("\nCall duration cap v1.2.0 invariants: OK")

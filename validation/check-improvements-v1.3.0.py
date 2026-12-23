#!/usr/bin/env python3
"""v1.3.0 contracts: functional improvements for an elderly user, without touching v1.1.x settings.

Records the deliberate revision of the v0.5.5/v0.5.6 decision (auto-answer and OK reply) and the
limits that keep it safe. Not a substitute for the physical tests listed in RELEASE_v1.3.0.md.
"""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/julian/panicbutton'
read = lambda rel: (src / rel).read_text()

manifest = (root / 'app/src/main/AndroidManifest.xml').read_text()
service = read('service/PanicService.kt')
cascade = read('telecom/CallCascade.kt')
auto = read('telecom/AutoAnswer.kt')
reply = read('sms/SmsReplyReceiver.kt')
ack = read('alert/AcknowledgementPolicy.kt')
journal = read('alert/AlertStore.kt')
message = read('sms/AlertMessage.kt')
store = read('data/SettingsStore.kt')
guardian = read('guardian/GuardianNotifier.kt')
guardian_policy = read('guardian/GuardianPolicy.kt')
notice = read('sms/NoticeSms.kt')
main = read('MainActivity.kt')
settings_ui = read('setup/SettingsActivity.kt')
setup = read('setup/SetupChecks.kt')
build_script = (root / 'build-on-phone.sh').read_text()

ns = '{http://schemas.android.com/apk/res/android}'
app = ET.fromstring(manifest).find('application')
receiver = next((n for n in app if n.get(ns + 'name') == '.sms.SmsReplyReceiver'), None)

v11_keys = ['"contacts"', '"approved_devices_v2"', '"call_rounds_v5"', '"trigger_events_v5"', '"voice_v4"',
            '"emergency_text_v4"', '"sms_consent"', '"alert_origin_name_v1"', '"sms_origin_phone_v1"', '"call_origin_phone_v1"']

checks = {
    # --- Settings compatibility: in-place update keeps v1.1.x configuration. ---
    'all v1.1.x preference keys unchanged': all(k in store for k in v11_keys),
    'storage file names unchanged': 'RuntimeStorage.preferences(context, "panic_settings")' in store
        and 'RuntimeStorage.preferences(context, "alert_journal_v3")' in journal,
    'new settings use new keys with defaults': all(k in store for k in
        ['"auto_answer_v1", true', '"sms_ack_v1", true', '"cancel_notice_v1", true', '"guardian_phone_v1", ""', '"status_frequency_v1", "OFF"']),
    'old journals decode without new fields': 'o.optBoolean("ackHint", false)' in journal
        and 'o.optString("acknowledgedBy", "")' in journal,
    'new toggles do not reset consent': not re.search(r'(autoAnswerEnabled|smsAckEnabled|cancelNoticeEnabled)=v;[^\n]*smsConsent', settings_ui),

    # --- 1. Auto-answer only during an active alert, never hangs up, no dialer role. ---
    'ANSWER_PHONE_CALLS declared': 'android.permission.ANSWER_PHONE_CALLS' in manifest,
    'auto-answer gated by active alert + setting': 'if (!alertActive || !store.autoAnswerEnabled' in auto,
    'auto-answer only in the OPEN call phase': service.count('autoAnswer.tick(a.automating(this))') == 1 and 'autoAnswer.tick(true)' not in service
        and service.count('autoAnswer.tick(false)') == 2,
    'auto-answer lets it ring first': 'RING_BEFORE_ANSWER_MS = 3_000L' in auto,
    'auto-answer never hangs up': 'endCall' not in auto,
    # v1.2.0 cap: endCall only inside enforceCallLimit, and never after an auto-answer.
    'cascade hangs up only via the duration cap': cascade.count('.endCall(') >= 1
        and cascade.count('.endCall(') == cascade.split('private fun enforceCallLimit')[1].split('private fun callState')[0].count('.endCall('),
    'auto-answered call blocks the duration cap': 'AutoAnswer.answeredWithin(callAge)' in cascade
        and cascade.index('AutoAnswer.answeredWithin(callAge)') < cascade.index('CallLimitPolicy.shouldHangUp(')
        and 'lastAnswerAttemptElapsed = now' in auto
        and auto.index('lastAnswerAttemptElapsed = now') < auto.index('acceptRingingCall()'),
    'still no InCallService / dialer role': 'InCallService' not in manifest and 'ROLE_DIALER' not in service + auto,

    # --- 5. OK reply: only from a contact of the OPEN alert; protected receiver. ---
    'RECEIVE_SMS declared': 'android.permission.RECEIVE_SMS' in manifest,
    'reply receiver protected by BROADCAST_SMS': receiver is not None
        and receiver.get(ns + 'permission') == 'android.permission.BROADCAST_SMS'
        and receiver.get(ns + 'directBootAware') == 'true',
    'reply needs OPEN alert and a contact of it': 'a.status != "OPEN"' in reply
        and 'AcknowledgementPolicy.matchContact(sender, a.contacts)' in reply,
    'reply respects the setting': 'if (!settings.smsAckEnabled) return' in reply,
    'no command protocol besides VOY/OK': 'LLAMAME' not in reply + ack and 'CODIGO' not in reply + ack,
    'OK stops only NEW calls': 'if (a.acknowledged) {' in cascade and 'a.callPhase = "ACKNOWLEDGED"' in cascade,
    'OK check runs after open-call bookkeeping': cascade.index('if (a.acknowledged) {') > cascade.index('val busy = runCatching { telecom.isInCall }'),
    'other contacts informed': 'a.enqueueExcept(AlertMessage.acknowledged(contact.name, a.test), contact.phone)' in reply,
    'new press clears OK': 'current.clearAcknowledgement()' in service,
    'OK hint only when replies readable': 'ackHint=settings.smsAckEnabled && ContextCompat.checkSelfPermission(context,Manifest.permission.RECEIVE_SMS)' in service,

    # --- SMS text. ---
    'first SMS asks to insist when busy': 'si comunica, insiste' in message,

    # --- 3. Responsible contact. ---
    'guardian disabled by default and must be a contact': 'store.contacts().any { c -> AcknowledgementPolicy.samePhone(c.phone, phone) }' in guardian and 'if (phones.isEmpty()) return' in guardian,
    'guardian evaluated from health check': 'GuardianNotifier.onHealth(this,critical.sorted())' in service,
    'guardian waits 15 min and reminds every 12 h': 'PROBLEM_AFTER_MS = 15 * 60_000L' in guardian_policy
        and 'REMINDER_AFTER_MS = 12 * 60 * 60_000L' in guardian_policy,
    'guardian told on disarm/arm': 'GuardianNotifier.onDisarmed(context)' in service and 'GuardianNotifier.onArmed(this)' in service,
    'notices refuse to send without service': 'error("Sin servicio móvil")' in notice,

    # --- 4. Disarm needs confirmation; cancellation is reported. ---
    'disarm asks for confirmation': 'if (store.monitoringEnabled) confirmDisarm()' in main
        and '.setPositiveButton("Sí, desactivar")' in main,
    'cancellation notice to contacts already warned': 'cancelledAlert?.let { notifyCancellation(context,it) }' in service
        and 'it.attempts>0' in service,

    # --- Enhancements never block the core alert. ---
    'missing new permissions are advisory only': 'advisory.add("falta permiso para contestar llamadas durante una alerta")' in service
        and 'ANSWER_PHONE_CALLS' not in setup.split('fun checks(')[0],
    'permissions requested once': 'requestEnhancementPermissionsOnce()' in main,

    # --- Signing guard. ---
    'build script compares certificate': 'EXPECTED_CERT_SHA256=' in build_script
        and 'verify --print-certs' in build_script and 'NO desinstales' in build_script,
}

failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(('OK   ' if ok else 'FAIL ') + name)
if failed:
    raise SystemExit('\nv1.3.0 improvement check failed: ' + ', '.join(failed))
print('\nImprovements v1.3.0 invariants: OK')

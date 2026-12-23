#!/usr/bin/env python3
"""v1.6.0: family messages, strict VOY reply, extra rounds and pinned CI actions."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/julian/panicbutton'
read = lambda rel: (src / rel).read_text(encoding='utf-8')
service, notifier, policy = read('service/PanicService.kt'), read('guardian/GuardianNotifier.kt'), read('guardian/GuardianPolicy.kt')
ack, reply, cascade = read('alert/AcknowledgementPolicy.kt'), read('sms/SmsReplyReceiver.kt'), read('telecom/CallCascade.kt')
plain = read('guardian/PlainStatus.kt')
workflows = '\n'.join(p.read_text(encoding='utf-8') for p in (root / '.github/workflows').glob('*.yml'))
health = notifier.split('fun onHealth(')[1].split('/** Tries what is waiting')[0]

# Every fixed critical text of the health check must have a plain explanation (never the generic one).
fixed = re.findall(r'critical\.add\("([^"$]+)"?', service)
prefixes = re.findall(r'startsWith\("([^"]+)"\)', plain)
unmapped = [t for t in fixed if not any(t.startswith(p) for p in prefixes)]

checks = {
    'every fixed problem has a plain text': len(fixed) >= 15 and not unmapped,
    'whole message must be an accepted word': 'words.all { it in accepted }' in ack,
    'unclear replies answered once and never stop calls': 'a.clarifiedPhones.add(contact.phone)' in reply
        and 'acknowledgedBy' not in reply.split('private fun handleOther')[1].split('private fun handleOk')[0],
    'extra rounds bounded, real alerts only, stoppable': '!a.test && a.ackHint && a.extraRounds < MAX_EXTRA_ROUNDS' in cascade
        and 'MAX_EXTRA_ROUNDS = 2' in cascade,
    'state saved before sending': health.index('store.guardianOutbox = box') < health.index('flush(context, nowWall)'),
    'no all-is-well during an alert or without signal': '!alertOpen(context)' in health and 'everyButtonHeard(context, store)' in health,
    'phone battery told at once': 'if (kind == ProblemKind.PHONE_BATTERY) 0L' in policy,
    'a different problem is heard': 'sound=previous.isNotEmpty()' in service and '.setOnlyAlertOnce(!sound)' in service,
    'CI actions pinned by commit': all(re.fullmatch(r'[\w-]+/[\w-]+@[0-9a-f]{40} # v[\d.]+', u.strip()) for u in re.findall(r'uses:\s*(.+)', workflows)),
}
failed = [n for n, ok in checks.items() if not ok]
for n, ok in checks.items():
    print(('OK   ' if ok else 'FAIL ') + n)
if failed:
    raise SystemExit('\nv1.6.0 check failed: ' + ', '.join(failed) + (f' {unmapped}' if unmapped else ''))
print('\nStatus messages v1.6.0 invariants: OK')

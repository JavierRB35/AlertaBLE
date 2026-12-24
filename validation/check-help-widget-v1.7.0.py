#!/usr/bin/env python3
"""v1.7.0: home-screen help button. Three taps, real alerts only, not reachable by other apps."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/julian/panicbutton'
widget = (src / 'widget/HelpWidget.kt').read_text(encoding='utf-8')
policy = (src / 'widget/TapPolicy.kt').read_text(encoding='utf-8')
store = (src / 'data/SettingsStore.kt').read_text(encoding='utf-8')
manifest = (root / 'app/src/main/AndroidManifest.xml').read_text(encoding='utf-8')
info = (root / 'app/src/main/res/xml/help_widget_info.xml').read_text(encoding='utf-8')
receive = widget.split('override fun onReceive')[1].split('private fun resetLater')[0]

service = (src / 'service/PanicService.kt').read_text(encoding='utf-8')

checks = {
    'person hears when calls end': 'a.callPhase=="EXHAUSTED" && !a.callsEndedSaid' in service and 'current.callsEndedSaid=false' in service,
    'three taps': 'TAPS_NEEDED = 3' in policy and 'TapPolicy.complete(taps)' in receive,
    'taps are not held back': 'goAsync()' not in widget.replace('Never goAsync()', ''),
    'receiver not exported': re.search(r'\.widget\.HelpWidget" android:exported="false"', manifest) is not None,
    'never triggers with surveillance off': receive.index('!store.monitoringEnabled || !store.smsConsent') < receive.index('triggerFromBle')
        and 'SIMULATE' not in widget,
    'success is only shown for a stored real alert': 'it.status == "OPEN" && !it.test' in receive,
    'state follows surveillance': 'HelpWidget.refresh(context)' in store.split('var monitoringEnabled')[1][:400],
    'immutable intents': widget.count('PendingIntent.FLAG_IMMUTABLE') == 2,
    'home screen only': 'android:widgetCategory="home_screen"' in info,
}
failed = [n for n, ok in checks.items() if not ok]
for n, ok in checks.items():
    print(('OK   ' if ok else 'FAIL ') + n)
if failed:
    raise SystemExit('\nv1.7.0 check failed: ' + ', '.join(failed))
print('\nHelp widget v1.7.0 invariants: OK')

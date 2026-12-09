#!/usr/bin/env python3
"""v1.3.1 contracts: monthly PRUEBA reminder (advisory only) and lighter idle loop."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/julian/panicbutton'
service = (src / 'service/PanicService.kt').read_text(encoding='utf-8')
policy = (src / 'service/TestReminderPolicy.kt').read_text(encoding='utf-8')
store = (src / 'data/SettingsStore.kt').read_text(encoding='utf-8')
checks = {
    'reminder after 30 days': 'DUE_AFTER_MS = 30L * 24 * 60 * 60_000L' in policy,
    'reminder is advisory, never critical': 'TestReminderPolicy.daysSince' in service
        and 'critical.add("aún no consta' not in service and 'critical.add("hace $days' not in service,
    'test start recorded': 'store.lastFullTestWall=System.currentTimeMillis()' in service,
    'new keys only': '"last_full_test_wall_v1"' in store and '"test_reminder_baseline_wall_v1"' in store,
    'idle loop 5 s, active 1 s': 'IDLE_TICK_MS = 5_000L' in service and 'ACTIVE_TICK_MS = 1_000L' in service,
    'idle only without active alert': service.count('idleTick=true') == 2 and 'private fun doStep() {\n        idleTick=false' in service,
    'service start still runs a step immediately': 'handler.removeCallbacks(tick); handler.post(tick)' in service,
}
for k, ok in checks.items(): print(('OK   ' if ok else 'FAIL ') + k)
if not all(checks.values()): raise SystemExit('v1.3.1 check failed')
print('\nTest reminder v1.3.1 invariants: OK')

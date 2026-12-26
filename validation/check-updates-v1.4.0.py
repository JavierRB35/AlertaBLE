#!/usr/bin/env python3
"""v1.4.0 contracts: in-app updates from the public channel, same model as Nexo Android.

Internet is used ONLY for the update channel; installation is always verified; nothing
happens during an alert; publishing only from validated main with the phone signing key.
"""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/julian/panicbutton'
read = lambda p: p.read_text(encoding='utf-8')

manifest = read(root / 'app/src/main/AndroidManifest.xml')
policy = read(src / 'update/UpdatePolicy.kt')
checker = read(src / 'update/UpdateChecker.kt')
installer = read(src / 'update/UpdateInstaller.kt')
ui = read(src / 'update/UpdateUi.kt')
auto = read(src / 'update/AutoUpdate.kt')
watchdog = read(src / 'service/IdleWatchdogReceiver.kt')
paths = read(root / 'app/src/main/res/xml/update_paths.xml')
publish = read(root / '.github/workflows/publish-updates.yml')
notes = read(root / '.github/update-notes.json')
gradle = read(root / 'app/build.gradle')
main_ui = read(src / 'MainActivity.kt')
settings_ui = read(src / 'setup/SettingsActivity.kt')

others = [p for p in src.rglob('*.kt') if 'update' not in p.parts]
urls_elsewhere = [str(p.relative_to(src)) for p in others if re.search(r'https?://(?!maps\.google\.com/\?q=)', read(p))]

checks = {
    # --- Internet only for the update channel. ---
    'INTERNET declared once': manifest.count('android.permission.INTERNET') == 1,
    'no URLs outside update/ (except the SMS map link)': not urls_elsewhere,
    'no network client outside the update package': not any(
        re.search(r'HttpsURLConnection|HttpURLConnection|openConnection\(', read(p)) for p in others),
    'manifest URL is the public channel': 'raw.githubusercontent.com/$OWNER/$CHANNEL_REPO/main/latest.json' in policy
        and 'CHANNEL_REPO = "alertable-updates"' in policy,
    'no new library dependencies': 'okhttp' not in gradle.lower() and 'work-runtime' not in gradle,

    # --- Verification before the installer. ---
    'only the exact official APK URL': 'apkUrl != officialApkUrl(versionName) -> "enlace no oficial"' in policy,
    'redirects limited to GitHub over HTTPS': 'u.protocol != "https" || !UpdatePolicy.allowedDownloadHost(u.host)' in installer,
    'SHA-256 checked': 'sha256(part) != info.sha256' in installer,
    'size bounded': 'total > expected || total > UpdatePolicy.MAX_APK_BYTES' in installer,
    'same package and announced version': 'archive.packageName != context.packageName' in installer
        and 'code != info.versionCode.toLong()' in installer,
    'never a downgrade': 'UpdatePolicy.isNewer(info.versionCode, UpdateChecker.installedCode(context))' in installer,
    'same signing certificate': '!UpdatePolicy.signerAccepted(' in installer
        and 'installed.current.isNotEmpty() && candidate.history.containsAll(installed.current)' in policy,
    'manual updates use Android own installer': 'Intent.ACTION_VIEW' in installer and 'PackageInstaller' not in installer
        and 'android.permission.INSTALL_PACKAGES' not in manifest,
    'FileProvider exposes only cache/updates': '<cache-path name="updates" path="updates/" />' in paths
        and paths.count('-path') == 1 and 'android:exported="false"' in manifest.split('FileProvider')[1][:200],

    # --- Never interferes with an alert. ---
    'no check during an alert': 'if (alertOpen(app) || running)' in checker,
    'no install during an alert': 'if (UpdateChecker.alertOpen(app))' in ui,
    'alert states covered': 'setOf("COUNTDOWN", "OPEN", "UNRESOLVED")' in checker,
    'check runs on its own thread': '"alertable-update-check"' in checker and '"alertable-update-download"' in ui,
    'watchdog check is rare and guarded': 'UpdatePolicy.BACKGROUND_INTERVAL_MS' in watchdog and 'runCatching' in watchdog
        and watchdog.index('IdleWatchdog.schedule(context)') < watchdog.index('UpdateChecker.checkIfDue'),

    # --- v1.7.1: automatic installation keeps every check and never touches an alert. ---
    'automatic install uses the same verification': 'UpdateInstaller.downloadAndVerify(app, info)' in auto and 'openConnection' not in auto,
    'automatic install only when idle, before and after downloading': auto.count('idle(app)') == 2
        and 'UpdateChecker.alertOpen(context) || PanicService.busy' in auto and '!alert && !call && !screenOn' in policy,
    'automatic install falls back to asking': 'STATUS_PENDING_USER_ACTION' in auto and 'UpdateChecker.notifyOnce(context, info)' in auto,
    'automatic install result is not exported': '.update.AutoUpdateReceiver" android:exported="false"' in manifest,

    'main screen offers updates': 'UpdateUi.maybeOffer(this' in main_ui,
    'settings has manual check': 'button("Buscar actualizaciones")' in settings_ui and 'UpdateUi.checkNow(this)' in settings_ui,

    # --- Publishing. ---
    'publishes only after CI success on main push': "github.event.workflow_run.conclusion == 'success'" in publish
        and "github.event.workflow_run.event == 'push'" in publish and 'branches: [main]' in publish,
    'publishes only the current HEAD of main': 'git rev-parse origin/main' in publish,
    'only strictly higher versionCode': '[ "$CODE" -gt "$PREV" ]' in publish,
    'never overwrites a release tag': 'La etiqueta v$NAME ya existe' in publish and '--clobber' not in publish,
    'signature checked against official certificate': 'apksigner" verify --print-certs' in publish
        and 'Firma no oficial' in publish and 'vars.ALERTABLE_CERT_SHA256' in publish,
    'keystore removed after build': "trap 'rm -f \"$ALERTABLE_RELEASE_STORE\"' EXIT" in publish,
    'release build, not debuggable': 'assembleRelease' in publish and 'app-release.apk' in publish
        and 'debuggable true' not in gradle,
    'signing only from environment, never in repo': "System.getenv('ALERTABLE_RELEASE_STORE')" in gradle
        and 'storePassword System.getenv' in gradle and not list(root.rglob('*.p12')) and not list(root.rglob('*.jks')),
    'notes match the app version': re.search(r'versionName "([^"]+)"', gradle).group(1) == __import__('json').loads(notes)['versionName'],
    'pull requests never publish': 'pull_request' not in publish,
}

failed = [n for n, ok in checks.items() if not ok]
for n, ok in checks.items():
    print(('OK   ' if ok else 'FAIL ') + n)
if urls_elsewhere:
    print('URLs fuera de update/:', urls_elsewhere)
if failed:
    raise SystemExit('\nv1.4.0 update check failed: ' + ', '.join(failed))
print('\nUpdates v1.4.0 invariants: OK')

package com.julian.panicbutton.update

/**
 * v1.4.0: pure rules of the in-app update channel (same model as Nexo Android).
 *
 * The source repository stays private. A separate PUBLIC repository holds only the signed APKs
 * and a small latest.json manifest. The app reads that manifest over HTTPS, and only ever
 * downloads an APK from the exact official release URL built here.
 */
object UpdatePolicy {
    const val OWNER = "JavierRB35"
    const val CHANNEL_REPO = "alertable-updates"
    const val PACKAGE = "com.julian.panicbutton"
    const val MANIFEST_URL = "https://raw.githubusercontent.com/$OWNER/$CHANNEL_REPO/main/latest.json"

    /** Background checks at most every 6 h; opening the app checks at most every 30 min. */
    const val BACKGROUND_INTERVAL_MS = 6 * 60 * 60_000L
    const val FOREGROUND_INTERVAL_MS = 30 * 60_000L
    /** v1.7.1: failed automatic installs are retried hourly; after these many, the person is asked. */
    const val AUTO_RETRY_MS = 60 * 60_000L
    const val AUTO_MAX_FAILURES = 3
    const val MAX_MANIFEST_BYTES = 16 * 1024
    const val MAX_APK_BYTES = 80L * 1024 * 1024
    const val MAX_NOTES_CHARS = 400

    private val VERSION = Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")

    fun validVersionName(name: String): Boolean = VERSION.matches(name)

    fun validSha256(hex: String): Boolean = SHA256.matches(hex)

    fun apkFileName(versionName: String): String = "AlertaBLE-v$versionName.apk"

    /** The only download URL accepted for a given version. Anything else is rejected. */
    fun officialApkUrl(versionName: String): String =
        "https://github.com/$OWNER/$CHANNEL_REPO/releases/download/v$versionName/${apkFileName(versionName)}"

    /** Redirects are only followed to GitHub's own release storage, over HTTPS. */
    fun allowedDownloadHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "github.com" || h == "objects.githubusercontent.com" ||
            h == "release-assets.githubusercontent.com" || h.endsWith(".githubusercontent.com")
    }

    fun isNewer(remoteCode: Int, installedCode: Long): Boolean = remoteCode.toLong() > installedCode

    /**
     * Same rule Android applies: the update must carry the certificate the installed app uses now.
     * v1.7.1: a key the installed app has already rotated away from is not required; asking for it
     * would leave a phone moved from the AndroidIDE key to the official one without updates.
     */
    fun signerAccepted(installed: SignerCerts, candidate: SignerCerts): Boolean =
        installed.current.isNotEmpty() && candidate.history.containsAll(installed.current)

    /**
     * v1.7.1: Android 12+ lets an app update itself without asking, once the person has allowed it to
     * install apps. If Android asks anyway for a version ([refusedCode]), that one is offered by hand.
     */
    fun autoInstallPossible(sdk: Int, canInstall: Boolean, code: Int, refusedCode: Int): Boolean =
        sdk >= 31 && canInstall && code != refusedCode

    /** Installing restarts the app for a few seconds: never during an alert, a call or while the phone is used. */
    fun idleForInstall(alert: Boolean, call: Boolean, screenOn: Boolean): Boolean =
        !alert && !call && !screenOn

    fun due(lastCheckWallMs: Long, nowWallMs: Long, intervalMs: Long): Boolean =
        lastCheckWallMs <= 0L || nowWallMs < lastCheckWallMs || nowWallMs - lastCheckWallMs >= intervalMs

    /** Plain one-line text for the user: no control characters, bounded length. */
    fun cleanNotes(raw: String): String =
        raw.replace(Regex("[\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(MAX_NOTES_CHARS)

    /**
     * Validates the manifest fields. Returns null when they describe an acceptable official update,
     * or a short Spanish reason otherwise. [apkUrl] must equal [officialApkUrl].
     */
    fun rejectReason(packageName: String, versionName: String, versionCode: Int, apkUrl: String,
                     sha256: String, size: Long): String? = when {
        packageName != PACKAGE -> "paquete distinto"
        !validVersionName(versionName) -> "versión no válida"
        versionCode <= 0 -> "código de versión no válido"
        apkUrl != officialApkUrl(versionName) -> "enlace no oficial"
        !validSha256(sha256) -> "huella SHA-256 no válida"
        size <= 0L || size > MAX_APK_BYTES -> "tamaño no válido"
        else -> null
    }
}

/** SHA-256 of an APK's signing certificates: those in use now, and those plus any rotated-out ones. */
data class SignerCerts(val current: Set<String>, val history: Set<String>)

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val sha256: String,
    val size: Long,
    val notes: String
)

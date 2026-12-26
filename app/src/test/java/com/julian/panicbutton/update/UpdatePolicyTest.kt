package com.julian.panicbutton.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private val sha = "a".repeat(64)
    private fun reason(pkg: String = UpdatePolicy.PACKAGE, name: String = "1.4.0", code: Int = 140,
                       url: String = UpdatePolicy.officialApkUrl("1.4.0"), hash: String = sha, size: Long = 5_000_000L) =
        UpdatePolicy.rejectReason(pkg, name, code, url, hash, size)

    @Test fun officialUrlIsExact() {
        assertEquals("https://github.com/JavierRB35/alertable-updates/releases/download/v1.4.0/AlertaBLE-v1.4.0.apk",
            UpdatePolicy.officialApkUrl("1.4.0"))
    }

    @Test fun acceptsWellFormedOfficialUpdate() = assertNull(reason())

    @Test fun rejectsForeignPackageUrlHashAndSize() {
        assertEquals("paquete distinto", reason(pkg = "com.evil.app"))
        assertEquals("enlace no oficial", reason(url = "https://example.com/AlertaBLE-v1.4.0.apk"))
        assertEquals("enlace no oficial", reason(url = UpdatePolicy.officialApkUrl("1.3.0")))
        assertEquals("huella SHA-256 no válida", reason(hash = "A".repeat(64)))
        assertEquals("huella SHA-256 no válida", reason(hash = "abc"))
        assertEquals("tamaño no válido", reason(size = 0L))
        assertEquals("tamaño no válido", reason(size = UpdatePolicy.MAX_APK_BYTES + 1))
        assertEquals("versión no válida", reason(name = "1.4.0-beta"))
        assertEquals("código de versión no válido", reason(code = 0))
    }

    @Test fun onlyStrictlyNewerCodesAreOffered() {
        assertTrue(UpdatePolicy.isNewer(140, 130L))
        assertFalse(UpdatePolicy.isNewer(130, 130L))
        assertFalse(UpdatePolicy.isNewer(120, 130L))
    }

    // v1.7.1: a phone moved from the AndroidIDE key to the official one keeps the old key only as history.
    private val old = "0".repeat(64)
    private val official = "f".repeat(64)

    @Test fun officialUpdateIsAcceptedAfterKeyTransition() {
        val installed = SignerCerts(current = setOf(official), history = setOf(old, official))
        assertTrue(UpdatePolicy.signerAccepted(installed, SignerCerts(setOf(official), setOf(official))))
    }

    @Test fun transitionApkIsAcceptedOverTheOldKey() {
        val installed = SignerCerts(setOf(old), setOf(old))
        assertTrue(UpdatePolicy.signerAccepted(installed, SignerCerts(setOf(official), setOf(old, official))))
    }

    @Test fun foreignOrMissingSignersAreRejected() {
        val officialOnly = SignerCerts(setOf(official), setOf(official))
        val oldOnly = SignerCerts(setOf(old), setOf(old))
        val moved = SignerCerts(setOf(official), setOf(old, official))
        assertFalse(UpdatePolicy.signerAccepted(officialOnly, oldOnly))
        assertFalse(UpdatePolicy.signerAccepted(oldOnly, officialOnly))
        assertFalse(UpdatePolicy.signerAccepted(moved, oldOnly)) // no way back to the old key
        assertFalse(UpdatePolicy.signerAccepted(SignerCerts(emptySet(), emptySet()), officialOnly))
        assertFalse(UpdatePolicy.signerAccepted(officialOnly, SignerCerts(emptySet(), emptySet())))
    }

    // v1.7.1: automatic installation.
    @Test fun automaticInstallNeedsAndroid12AndThePermission() {
        assertTrue(UpdatePolicy.autoInstallPossible(sdk = 31, canInstall = true, code = 171, refusedCode = 0))
        assertFalse(UpdatePolicy.autoInstallPossible(sdk = 30, canInstall = true, code = 171, refusedCode = 0))
        assertFalse(UpdatePolicy.autoInstallPossible(sdk = 35, canInstall = false, code = 171, refusedCode = 0))
    }

    @Test fun aVersionAndroidRefusedIsOfferedByHandUntilTheNextOne() {
        assertFalse(UpdatePolicy.autoInstallPossible(sdk = 35, canInstall = true, code = 171, refusedCode = 171))
        assertTrue(UpdatePolicy.autoInstallPossible(sdk = 35, canInstall = true, code = 172, refusedCode = 171))
    }

    @Test fun automaticInstallWaitsForAnIdlePhone() {
        assertTrue(UpdatePolicy.idleForInstall(alert = false, call = false, screenOn = false))
        assertFalse(UpdatePolicy.idleForInstall(alert = true, call = false, screenOn = false))
        assertFalse(UpdatePolicy.idleForInstall(alert = false, call = true, screenOn = false))
        assertFalse(UpdatePolicy.idleForInstall(alert = false, call = false, screenOn = true))
    }

    @Test fun dueRespectsIntervalAndClockChanges() {
        val h = 60 * 60_000L
        assertTrue(UpdatePolicy.due(0L, 10L, h))
        assertFalse(UpdatePolicy.due(1_000_000L, 1_000_000L + h - 1, h))
        assertTrue(UpdatePolicy.due(1_000_000L, 1_000_000L + h, h))
        assertTrue(UpdatePolicy.due(1_000_000L, 500_000L, h)) // clock moved back
    }

    @Test fun downloadHostsAreGithubOnly() {
        assertTrue(UpdatePolicy.allowedDownloadHost("github.com"))
        assertTrue(UpdatePolicy.allowedDownloadHost("objects.githubusercontent.com"))
        assertFalse(UpdatePolicy.allowedDownloadHost("githubusercontent.com.evil.net"))
        assertFalse(UpdatePolicy.allowedDownloadHost("example.com"))
        assertFalse(UpdatePolicy.allowedDownloadHost(null))
    }

    @Test fun notesAreOneBoundedLine() {
        assertEquals("a b c", UpdatePolicy.cleanNotes(" a\nb\t\tc "))
        assertEquals(UpdatePolicy.MAX_NOTES_CHARS, UpdatePolicy.cleanNotes("x".repeat(1000)).length)
    }
}

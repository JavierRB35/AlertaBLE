package com.julian.panicbutton.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/**
 * v1.4.0: downloads the official APK to cache/updates and verifies it BEFORE opening Android's
 * own installer: SHA-256 from the manifest, same package, higher versionCode and the very same
 * signing certificate as the installed app. Here the user confirms it; see AutoUpdate for v1.7.1.
 */
object UpdateInstaller {
    const val AUTHORITY_SUFFIX = ".updates"

    class Failure(message: String) : Exception(message)

    private fun dir(context: Context) = File(context.cacheDir, "updates").apply { mkdirs() }

    /** True when Android lets this app open the installer; otherwise send the user to the setting. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /** Blocking: call from a worker thread. [progress] receives 0..100. Returns the verified file. */
    fun downloadAndVerify(context: Context, info: UpdateInfo, progress: (Int) -> Unit): File {
        UpdatePolicy.rejectReason(UpdatePolicy.PACKAGE, info.versionName, info.versionCode, info.apkUrl, info.sha256, info.size)
            ?.let { throw Failure("Actualización no válida: $it") }
        val target = File(dir(context), UpdatePolicy.apkFileName(info.versionName))
        dir(context).listFiles()?.filter { it.name != target.name }?.forEach { it.delete() }
        if (target.isFile && target.length() == info.size && sha256(target) == info.sha256) {
            verifyPackage(context, target, info); progress(100); return target
        }
        val part = File(target.path + ".part")
        try {
            fetch(info.apkUrl, part, info.size, progress)
            if (part.length() != info.size) throw Failure("Descarga incompleta")
            if (sha256(part) != info.sha256) throw Failure("La huella SHA-256 no coincide")
            target.delete()
            if (!part.renameTo(target)) throw Failure("No se pudo guardar la descarga")
            verifyPackage(context, target, info)
            return target
        } catch (e: Exception) {
            part.delete(); target.delete()
            throw if (e is Failure) e else Failure("Error de descarga (${e.javaClass.simpleName})")
        }
    }

    private fun fetch(start: String, out: File, expected: Long, progress: (Int) -> Unit) {
        var url = start
        repeat(5) {
            val u = URL(url)
            if (u.protocol != "https" || !UpdatePolicy.allowedDownloadHost(u.host)) throw Failure("Redirección no permitida")
            val c = u.openConnection() as HttpsURLConnection
            try {
                c.connectTimeout = 20_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
                val code = c.responseCode
                if (code in 300..399) { url = c.getHeaderField("Location") ?: throw Failure("Redirección vacía"); return@repeat }
                if (code != 200) throw Failure("HTTP $code")
                var total = 0L; var last = -1
                c.inputStream.use { input -> out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        total += n
                        if (total > expected || total > UpdatePolicy.MAX_APK_BYTES) throw Failure("La descarga supera el tamaño anunciado")
                        o.write(buf, 0, n)
                        val pct = (total * 100 / expected).toInt()
                        if (pct != last) { last = pct; progress(pct) }
                    }
                } }
                return
            } finally { c.disconnect() }
        }
        throw Failure("Demasiadas redirecciones")
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun certs(info: PackageInfo?): SignerCerts {
        if (Build.VERSION.SDK_INT < 28) return fingerprints(info?.signatures).let { SignerCerts(it, it) }
        val signing = info?.signingInfo ?: return SignerCerts(emptySet(), emptySet())
        val current = fingerprints(signing.apkContentsSigners)
        return SignerCerts(current, if (signing.hasMultipleSigners()) current else fingerprints(signing.signingCertificateHistory))
    }

    private fun fingerprints(signatures: Array<Signature>?): Set<String> =
        signatures?.map { sig -> MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }
            ?.toSet() ?: emptySet()

    @Suppress("DEPRECATION")
    private fun verifyPackage(context: Context, apk: File, info: UpdateInfo) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(apk.path, flags) ?: throw Failure("El fichero no es una APK válida")
        if (archive.packageName != context.packageName) throw Failure("La APK es de otra aplicación")
        val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
        if (code != info.versionCode.toLong()) throw Failure("La versión de la APK no coincide con la anunciada")
        if (!UpdatePolicy.isNewer(info.versionCode, UpdateChecker.installedCode(context))) throw Failure("Ya tienes esta versión o una más nueva")
        if (Build.VERSION.SDK_INT >= 28) archive.applicationInfo?.let { it.sourceDir = apk.path; it.publicSourceDir = apk.path }
        if (!UpdatePolicy.signerAccepted(certs(pm.getPackageInfo(context.packageName, flags)), certs(archive)))
            throw Failure("La APK está firmada con otra clave. No se instalará")
    }

    /** Opens Android's installer for an already verified file. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

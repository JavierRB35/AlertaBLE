package com.julian.panicbutton.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.julian.panicbutton.data.SettingsStore

/**
 * v1.2.0 (decision change vs v0.5.6): while an alert is OPEN, an incoming call is answered on
 * speaker after a short ring, so a contact calling back can talk to someone who cannot reach
 * the phone. Outside an active alert nothing is ever answered.
 *
 * Scope is intentionally small: no default-dialer role, no InCallService, never hangs up; an answered
 * call also disables the v1.2.0 duration cap for the open cascade call (see [answeredWithin]). Android
 * reports a call waiting behind an active one as RINGING too; accepting it lets Android hold the
 * outgoing cascade call, which is preferable to leaving the person who calls back unanswered.
 * Speaker routing for a cellular call is best effort and must be checked on the real phone.
 */
class AutoAnswer(private val context: Context) {
    companion object {
        const val RING_BEFORE_ANSWER_MS = 3_000L
        private const val RETRY_GAP_MS = 6_000L
        private const val SPEAKER_DELAY_MS = 1_500L

        /** elapsedRealtime of the last auto-answer attempt; -1 = none in this process. */
        @Volatile private var lastAnswerAttemptElapsed = -1L

        /**
         * v1.3.0: true when an incoming call was (or may have been) answered within the last [windowMs].
         * The v1.2.0 duration cap must then never hang up: the active call may be the contact calling back.
         */
        fun answeredWithin(windowMs: Long): Boolean {
            val last = lastAnswerAttemptElapsed
            return last >= 0L && windowMs >= 0L && SystemClock.elapsedRealtime() - last <= windowMs
        }
    }

    private var ringingSince = -1L
    private var lastAnswerAttempt = -RETRY_GAP_MS
    private var speakerPendingAt = -1L
    private var speakerRequested = false

    private fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    fun permissionGranted(): Boolean = has(Manifest.permission.ANSWER_PHONE_CALLS) && has(Manifest.permission.READ_PHONE_STATE)

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun callState(): Int? = runCatching { context.getSystemService(TelephonyManager::class.java)?.callState }.getOrNull()

    /** Call once per service tick. [alertActive] = an alert (real or PRUEBA) is OPEN and in its call phase (30 min after the last press). */
    @SuppressLint("MissingPermission")
    fun tick(alertActive: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val state = if (permissionGranted()) callState() else null

        if (speakerRequested && state == TelephonyManager.CALL_STATE_IDLE) releaseSpeaker()
        if (speakerPendingAt >= 0L && state == TelephonyManager.CALL_STATE_IDLE && now - speakerPendingAt > 10_000L) speakerPendingAt = -1L
        if (speakerPendingAt in 0..now && state == TelephonyManager.CALL_STATE_OFFHOOK) {
            speakerPendingAt = -1L
            routeToSpeaker()
        }

        val store = SettingsStore(context)
        if (!alertActive || !store.autoAnswerEnabled || state != TelephonyManager.CALL_STATE_RINGING) {
            ringingSince = -1L
            return
        }
        if (ringingSince < 0L) { ringingSince = now; return }
        if (now - ringingSince < RING_BEFORE_ANSWER_MS || now - lastAnswerAttempt < RETRY_GAP_MS) return
        lastAnswerAttempt = now
        lastAnswerAttemptElapsed = now // Recorded before trying, so a partial success still blocks the hang-up.
        runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(TelecomManager::class.java)?.acceptRingingCall() ?: error("Telecom no disponible")
            speakerPendingAt = now + SPEAKER_DELAY_MS
            store.log("Llamada entrante contestada automáticamente durante la alerta")
        }.onFailure {
            store.log("No se pudo contestar automáticamente (${it.javaClass.simpleName})")
        }
    }

    @Suppress("DEPRECATION")
    private fun routeToSpeaker() {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val speaker = audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (speaker == null || !audio.setCommunicationDevice(speaker)) audio.isSpeakerphoneOn = true
            } else audio.isSpeakerphoneOn = true
            speakerRequested = true
        }.onFailure { SettingsStore(context).log("No se pudo activar el altavoz de la llamada contestada") }
    }

    @Suppress("DEPRECATION")
    private fun releaseSpeaker() {
        speakerRequested = false
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
            audio.isSpeakerphoneOn = false
        }
    }
}

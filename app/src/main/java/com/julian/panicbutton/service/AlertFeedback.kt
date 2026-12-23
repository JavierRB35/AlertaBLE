package com.julian.panicbutton.service

import android.content.Context
import android.media.*
import android.os.*
import android.telecom.TelecomManager
import com.julian.panicbutton.R
import com.julian.panicbutton.data.SettingsStore

/** A bundled spoken clip. No microphone, speech engine, Internet or changes to call routing. */
object AlertFeedback {
    private var player: MediaPlayer? = null
    private var manager: AudioManager? = null
    private var focus: AudioFocusRequest? = null
    private var previewActive = false
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop() }

    fun play(context: Context, test: Boolean, voice: Boolean = true, preview: Boolean = false, clip: Int? = null) {
        stop()
        previewActive = preview
        runCatching {
            @Suppress("DEPRECATION") val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 100, 250), -1))
        }
        if (!voice) return
        runCatching {
            if (context.getSystemService(TelecomManager::class.java)?.isInCall != false) {
                SettingsStore(context).log("Confirmación por vibración; telefonía ocupada o sin comprobar")
                return
            }
            val audio = context.getSystemService(AudioManager::class.java) ?: return
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener({ change -> if (change <= AudioManager.AUDIOFOCUS_LOSS) stop() }, handler).build()
            manager = audio; focus = request
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                SettingsStore(context).log("Voz no disponible; se mantiene la alerta y la vibración")
                stop(); return
            }
            val p = MediaPlayer()
            player = p
            p.setAudioAttributes(attributes)
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?.let { p.setPreferredDevice(it) }
            context.resources.openRawResourceFd(clip ?: if (test) R.raw.alerta_prueba else R.raw.alerta_recibida).use { fd ->
                p.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            p.setOnPreparedListener { if (player === it) runCatching { it.start() }.onFailure { stop() } }
            p.setOnCompletionListener { if (player === it) stop() }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepareAsync()
            handler.postDelayed(timeout, 10_000)
        }.onFailure {
            stop()
            SettingsStore(context).log("No se pudo reproducir la voz. Los avisos continúan")
        }
    }
    fun stop() {
        previewActive = false
        handler.removeCallbacks(timeout)
        val p = player; player = null
        runCatching { p?.release() }
        val request = focus; focus = null
        runCatching { request?.let { manager?.abandonAudioFocusRequest(it) } }
        manager = null
    }
    fun stopPreview() { if (previewActive) stop() }
}

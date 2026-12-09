package com.julian.panicbutton.sms

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.ServiceState
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.setup.SimSelection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.2.0: best-effort informational SMS (cancellation, responsible-contact notices).
 *
 * Emergency SMS keep using [SmsSender] and its persisted state machine. These notices are
 * deliberately simpler: one submission, no retries here. Callers that need a retry (the
 * responsible-contact policy) schedule it themselves. A known lack of service is reported as a
 * failure instead of handing the message to a modem that cannot send it.
 */
object NoticeSms {
    fun localTime(wall: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(wall))

    @SuppressLint("MissingPermission")
    fun send(context: Context, phone: String, body: String): Result<Unit> = runCatching {
        val sub = SimSelection.sms(context)
        SmsSender.problem(context, sub)?.let { error(it) }
        val number = AlertMessage.normalizePhone(phone) ?: error("Número inválido")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            val state = runCatching {
                context.getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(sub)?.serviceState?.state
            }.getOrNull()
            if (state != null && state != ServiceState.STATE_IN_SERVICE) error("Sin servicio móvil")
        }
        @Suppress("DEPRECATION")
        val manager = if (Build.VERSION.SDK_INT >= 31)
            (context.getSystemService(SmsManager::class.java) ?: error("SMS no disponible")).createForSubscriptionId(sub)
        else SmsManager.getSmsManagerForSubscriptionId(sub)
        val parts = manager.divideMessage(body)
        check(parts.size in 1..10) { "Mensaje demasiado largo" }
        if (parts.size == 1) manager.sendTextMessage(number, null, parts[0], null, null)
        else manager.sendMultipartTextMessage(number, null, parts, null, null)
        SettingsStore(context).log("Aviso informativo solicitado a …${number.takeLast(4)}")
    }.onFailure {
        SettingsStore(context).log("Aviso informativo no enviado a …${phone.takeLast(4)}: ${it.message ?: it.javaClass.simpleName}")
    }
}

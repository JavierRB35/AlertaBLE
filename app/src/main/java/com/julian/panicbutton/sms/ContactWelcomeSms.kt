package com.julian.panicbutton.sms

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.SmsManager
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.model.PanicContact
import com.julian.panicbutton.setup.SimSelection

/** One-time information sent automatically when a new emergency contact is added. */
object ContactWelcomeSms {
    fun body(context: Context, contact: PanicContact): String {
        val store = SettingsStore(context)
        val smsOrigin = AlertMessage.normalizePhone(store.smsOriginPhone)
            ?: error("Configura el número de origen de los SMS")
        val callOrigin = if (store.callsEnabled) {
            AlertMessage.normalizePhone(store.callOriginPhone)
                ?: error("Configura el número de origen de las llamadas")
        } else null
        val owner = store.alertOriginName.trim().takeIf { it.isNotBlank() }
        val originText = when {
            callOrigin == null -> "Los SMS de AlertaBLE procederán de $smsOrigin."
            callOrigin == smsOrigin -> "Las llamadas y SMS de AlertaBLE procederán de $smsOrigin."
            else -> "Los SMS de AlertaBLE procederán de $smsOrigin y las llamadas de $callOrigin."
        }
        val heading = owner?.let { "AlertaBLE de $it:" } ?: "AlertaBLE:"
        return "$heading has sido incluido como contacto de ayuda. Tu número registrado es ${contact.phone}. " +
            "$originText Si recibes una alerta, contesta o devuelve la llamada cuanto antes y revisa el SMS con la ubicación. " +
            "Si no hay respuesta, actúa y pide ayuda si es necesario; no presupongas falsa alarma. " +
            "Buzón de voz: puede retrasar el aviso al siguiente contacto; mejor desactivarlo en no atendidas o retrasar su respuesta. " +
            "Guarda este mensaje y los números de origen."
    }

    @SuppressLint("MissingPermission")
    fun send(context: Context, contact: PanicContact): Result<Int> = runCatching {
        SmsSender.problem(context)?.let { error(it) }
        val sub = SimSelection.sms(context)
        @Suppress("DEPRECATION")
        val manager = if (Build.VERSION.SDK_INT >= 31)
            (context.getSystemService(SmsManager::class.java) ?: error("SMS no disponible")).createForSubscriptionId(sub)
        else SmsManager.getSmsManagerForSubscriptionId(sub)
        val parts = manager.divideMessage(body(context, contact))
        check(parts.isNotEmpty() && parts.size <= 10) { "El SMS informativo es demasiado largo" }
        if (parts.size == 1) manager.sendTextMessage(contact.phone, null, parts[0], null, null)
        else manager.sendMultipartTextMessage(contact.phone, null, parts, null, null)
        SettingsStore(context).log("${contact.name} · SMS informativo de alta solicitado (${parts.size} segmento/s)")
        parts.size
    }
}

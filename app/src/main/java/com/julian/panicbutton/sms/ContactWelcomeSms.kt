package com.julian.panicbutton.sms

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.model.PanicContact
import com.julian.panicbutton.setup.SimSelection
import java.util.UUID

data class WelcomeSmsSubmission(
    val parts:Int,
    val newlyRequested:Boolean,
    val state:String
)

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
    fun send(context: Context, contact: PanicContact): Result<WelcomeSmsSubmission> = runCatching {
        val phone=AlertMessage.normalizePhone(contact.phone) ?: error("Número de contacto inválido")
        val safeContact=contact.copy(phone=phone)
        val store=SettingsStore(context)
        val now=System.currentTimeMillis()
        var previous=store.welcomeSmsTracking(phone)

        if(previous?.state=="SENT" || previous?.state=="DELIVERED") {
            store.removePendingWelcomeSms(phone)
            return@runCatching WelcomeSmsSubmission(previous.parts,false,previous.state)
        }
        // An in-flight third request is still allowed to finish. The budget is evaluated
        // only when deciding whether another request may be emitted.
        if(previous?.state=="REQUESTED") {
            val age=now-previous.requestedWall
            if(age in 0 until WelcomeSmsPolicy.CALLBACK_TIMEOUT_MS) {
                return@runCatching WelcomeSmsSubmission(previous.parts,false,"REQUESTED")
            }
            previous=recordFailure(
                context,phone,previous.token,
                "Sin confirmación del módem tras ${WelcomeSmsPolicy.CALLBACK_TIMEOUT_MS/60_000L} min"
            ) ?: previous
            return@runCatching WelcomeSmsSubmission(previous.parts,false,previous.state)
        }
        if(previous?.state=="FAILED_FINAL") {
            return@runCatching WelcomeSmsSubmission(previous.parts,false,"FAILED_FINAL")
        }
        if(previous!=null && WelcomeSmsPolicy.exhausted(previous.attempts)) {
            previous=store.markWelcomeSmsFailed(
                phone,previous.token,
                "Máximo de ${WelcomeSmsPolicy.MAX_ATTEMPTS} intentos alcanzado; requiere reintento manual",
                true,0L
            ) ?: previous
            return@runCatching WelcomeSmsSubmission(previous.parts,false,"FAILED_FINAL")
        }
        if(previous?.state=="FAILED" && !WelcomeSmsPolicy.retryReady(
                previous.state,previous.attempts,now,previous.nextRetryWall
            )) {
            return@runCatching WelcomeSmsSubmission(previous.parts,false,"FAILED")
        }

        SmsSender.problem(context)?.let { error(it) }
        val sub = SimSelection.sms(context)
        @Suppress("DEPRECATION")
        val manager = if (Build.VERSION.SDK_INT >= 31)
            (context.getSystemService(SmsManager::class.java) ?: error("SMS no disponible")).createForSubscriptionId(sub)
        else SmsManager.getSmsManagerForSubscriptionId(sub)
        val parts = manager.divideMessage(body(context, safeContact))
        check(parts.isNotEmpty() && parts.size <= 10) { "El SMS informativo es demasiado largo" }

        val attempt=(previous?.attempts ?: 0)+1
        check(attempt<=WelcomeSmsPolicy.MAX_ATTEMPTS) { "Presupuesto de SMS informativo agotado" }
        val token=UUID.randomUUID().toString()
        store.beginWelcomeSms(safeContact,token,parts.size,attempt)
        try {
            val sent=ArrayList(parts.indices.map { statusIntent(context,safeContact,token,"sent",it) })
            val delivered=ArrayList(parts.indices.map { statusIntent(context,safeContact,token,"delivered",it) })
            if(parts.size==1) manager.sendTextMessage(phone,null,parts[0],sent[0],delivered[0])
            else manager.sendMultipartTextMessage(phone,null,parts,sent,delivered)
        } catch(e:Exception) {
            recordFailure(context,phone,token,"No se pudo solicitar el SMS (${e.javaClass.simpleName})")
            throw e
        }
        store.log("${safeContact.name} · SMS informativo solicitado · intento $attempt/${WelcomeSmsPolicy.MAX_ATTEMPTS} (${parts.size} segmento/s)")
        WelcomeSmsSubmission(parts.size,true,"REQUESTED")
    }

    fun recordFailure(context:Context,phone:String,token:String,reason:String) =
        SettingsStore(context).let { store ->
            val current=store.welcomeSmsTracking(phone) ?: return@let null
            if(current.token!=token) return@let null
            val delay=WelcomeSmsPolicy.retryDelayAfterFailure(current.attempts)
            val terminal=delay==null || WelcomeSmsPolicy.exhausted(current.attempts)
            val detail=if(terminal)
                "$reason. Máximo de ${WelcomeSmsPolicy.MAX_ATTEMPTS} intentos alcanzado; requiere reintento manual"
            else
                "$reason. Reintento automático no antes de ${delay/60_000L} min"
            store.markWelcomeSmsFailed(
                phone,token,detail,terminal,
                if(terminal) 0L else System.currentTimeMillis()+delay
            )
        }
    private fun statusIntent(
        context:Context,
        contact:PanicContact,
        token:String,
        phase:String,
        part:Int
    ):PendingIntent {
        val intent=Intent(context,ContactWelcomeSmsReceiver::class.java)
            .setData(Uri.parse("alertable://welcome/${Uri.encode(token)}/$phase/$part"))
            .putExtra("phone",contact.phone)
            .putExtra("name",contact.name)
            .putExtra("token",token)
            .putExtra("phase",phase)
            .putExtra("part",part)
        return PendingIntent.getBroadcast(
            context,0,intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
    }
}

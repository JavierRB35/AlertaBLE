package com.julian.panicbutton.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.telephony.TelephonyManager
import com.julian.panicbutton.alert.*
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.service.PanicService

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching {
            AlertStore(context).update { a ->
                if (a.id != intent.getStringExtra("alert")) return@update
                val j = a.sms.firstOrNull { it.id == intent.getStringExtra("job") } ?: return@update
                if (j.attempts != intent.getIntExtra("attempt", -1)) return@update
                val part = intent.getIntExtra("part", -1)
                if (part !in 0 until j.parts) return@update
                when (intent.getStringExtra("phase")) {
                    "sent" -> {
                        val blocked=setOf(SmsManager.RESULT_RIL_SIMULTANEOUS_SMS_AND_CALL_NOT_ALLOWED,SmsManager.RESULT_RIL_BLOCKED_DUE_TO_CALL)
                        val serviceErrors=setOf(SmsManager.RESULT_ERROR_NO_SERVICE,SmsManager.RESULT_ERROR_RADIO_OFF)
                        SmsProgress.sent(j,part,resultCode,Activity.RESULT_OK,
                            serviceErrors+blocked,a.age(context),a.smsMayRetry(context,j),blocked,serviceErrors)
                    }
                    "delivered" -> {
                        val pdu = intent.getByteArrayExtra("pdu") ?: return@update
                        val format = intent.getStringExtra("format") ?: if (
                            context.getSystemService(TelephonyManager::class.java)?.phoneType == TelephonyManager.PHONE_TYPE_CDMA
                        ) "3gpp2" else "3gpp"
                        val report = runCatching { SmsMessage.createFromPdu(pdu, format) }.getOrNull() ?: return@update
                        val delivered = if (format == "3gpp") report.status in 0..0x1f else report.status == 0
                        if (!delivered) {
                            j.detail = "La red no confirma entrega completa"; return@update
                        }
                        SmsProgress.delivered(j,part)
                    }
                    else -> return@update
                }
                SettingsStore(context).log("${j.name} · ${j.detail}")
            }
            PanicService.wake(context)
        }.onFailure { SettingsStore(context).status = "Error al registrar un SMS. Revisa el registro y contacta por teléfono" }
    }
}

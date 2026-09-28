package com.julian.panicbutton.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.telephony.TelephonyManager
import com.julian.panicbutton.data.SettingsStore

class ContactWelcomeSmsReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        runCatching {
            val phone=intent.getStringExtra("phone") ?: return
            val name=intent.getStringExtra("name").orEmpty().ifBlank { phone }
            val token=intent.getStringExtra("token") ?: return
            val phase=intent.getStringExtra("phase") ?: return
            val part=intent.getIntExtra("part",-1)
            val store=SettingsStore(context)
            val current=store.welcomeSmsTracking(phone) ?: return
            if(current.token!=token || part !in 0 until current.parts) return

            when(phase) {
                "sent" -> {
                    if(resultCode==Activity.RESULT_OK) {
                        val updated=store.markWelcomeSmsSentPart(phone,token,part) ?: return
                        if(updated.state=="SENT") {
                            store.removePendingWelcomeSms(phone)
                            store.log("$name · SMS informativo ENVIADO; esperando confirmación de entrega")
                        } else {
                            store.log("$name · SMS informativo: envío confirmado ${updated.sent.size}/${updated.parts}")
                        }
                    } else {
                        val detail=when(resultCode) {
                            SmsManager.RESULT_ERROR_NO_SERVICE -> "Sin servicio móvil; SMS informativo pendiente de reintento"
                            SmsManager.RESULT_ERROR_RADIO_OFF -> "Radio móvil apagada; SMS informativo pendiente de reintento"
                            SmsManager.RESULT_ERROR_NULL_PDU -> "La red rechazó el SMS informativo; pendiente de reintento"
                            else -> "Fallo de envío del SMS informativo (código $resultCode); pendiente de reintento"
                        }
                        val updated=ContactWelcomeSms.recordFailure(context,phone,token,detail)
                        store.log("$name · ${updated?.detail ?: detail}")
                    }
                }
                "delivered" -> {
                    val pdu=intent.getByteArrayExtra("pdu")
                    val format=intent.getStringExtra("format") ?: if(
                        context.getSystemService(TelephonyManager::class.java)?.phoneType==TelephonyManager.PHONE_TYPE_CDMA
                    ) "3gpp2" else "3gpp"
                    val report=pdu?.let { runCatching { SmsMessage.createFromPdu(it,format) }.getOrNull() }
                    val delivered=report?.let {
                        if(format=="3gpp") it.status in 0..0x1f else it.status==0
                    } ?: false
                    if(delivered) {
                        val updated=store.markWelcomeSmsDeliveredPart(phone,token,part) ?: return
                        if(updated.state=="DELIVERED")
                            store.log("$name · SMS informativo ENTREGADO al destinatario")
                    } else {
                        store.markWelcomeSmsDeliveryUnconfirmed(
                            phone,token,"SMS enviado, pero la red no confirma la entrega completa"
                        )
                        store.log("$name · SMS informativo enviado; entrega no confirmada por la red")
                    }
                }
            }
        }.onFailure {
            SettingsStore(context).log("No se pudo registrar el resultado del SMS informativo (${it.javaClass.simpleName})")
        }
    }
}

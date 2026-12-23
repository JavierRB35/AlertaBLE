package com.julian.panicbutton.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.julian.panicbutton.alert.AcknowledgementPolicy
import com.julian.panicbutton.alert.AlertStore
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.service.PanicService

/**
 * v1.2.0 (decision change vs v0.5.5): an alert contact may reply "VOY" (or OK/VALE) to say they are going.
 *
 * Effects, only while an alert is OPEN and only for a sender that is a contact of that alert:
 * - no new cascade calls are placed (a call already open is never hung up);
 * - the other contacts are told who is handling it;
 * - SMS delivery and location follow-up continue unchanged.
 * v1.6.0: any other text from an alert contact is answered once, so nobody believes the calls stopped.
 * Unknown senders and texts without an active alert are ignored. The receiver is
 * protected by BROADCAST_SMS, so only the telephony stack can deliver to it.
 */
class SmsReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        runCatching {
            val settings = SettingsStore(context)
            if (!settings.smsAckEnabled) return
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
            val bySender = messages.filterNotNull().groupBy { it.displayOriginatingAddress ?: it.originatingAddress ?: "" }
            for ((sender, parts) in bySender) {
                if (sender.isBlank()) continue
                val body = parts.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
                if (AcknowledgementPolicy.isAcknowledgement(body)) handleOk(context, settings, sender)
                else if (body.isNotBlank()) handleOther(context, settings, sender)
            }
        }.onFailure { SettingsStore(context).log("No se pudo procesar un SMS recibido (${it.javaClass.simpleName})") }
    }

    private fun handleOther(context: Context, settings: SettingsStore, sender: String) {
        var answered: String? = null
        AlertStore(context).update { a ->
            // Once per contact and alert: an automatic reply on the other side can never start a loop.
            if (a.status != "OPEN" || !a.automating(context) || a.acknowledged || !a.ackHint) return@update
            val contact = AcknowledgementPolicy.matchContact(sender, a.contacts) { it.phone } ?: return@update
            if (!a.clarifiedPhones.add(contact.phone)) return@update
            a.enqueueOnly(AlertMessage.replyNotUnderstood(a.test), contact)
            answered = contact.name
        }
        answered?.let {
            settings.log("$it respondió otra cosa · se sigue llamando y se le explica cómo confirmar")
            PanicService.wake(context)
        }
    }

    private fun handleOk(context: Context, settings: SettingsStore, sender: String) {
        var accepted: String? = null
        var later: String? = null
        AlertStore(context).update { a ->
            if (a.status != "OPEN" || !a.tracking(context)) return@update
            val contact = AcknowledgementPolicy.matchContact(sender, a.contacts) { it.phone } ?: return@update
            if (a.acknowledged) { later = contact.name; return@update }
            a.acknowledgedBy = contact.name
            a.acknowledgedPhone = contact.phone
            a.acknowledgedAge = a.age(context)
            a.callDetail = "${contact.name} ha dicho que va. No se harán más llamadas automáticas"
            a.enqueueExcept(AlertMessage.acknowledged(contact.name, a.test), contact.phone)
            accepted = contact.name
        }
        accepted?.let {
            settings.status = "$it ha dicho que va. Se detienen las llamadas automáticas"
            settings.log("$it respondió VOY · se detienen las llamadas y se avisa al resto de contactos")
            PanicService.wake(context)
        }
        later?.let { settings.log("$it también respondió VOY") }
    }
}

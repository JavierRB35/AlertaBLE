package com.julian.panicbutton.guardian

import android.content.Context
import com.julian.panicbutton.alert.AcknowledgementPolicy
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.sms.AlertMessage
import com.julian.panicbutton.sms.NoticeSms

/**
 * v1.2.0: SMS to the responsible contact when surveillance stays compromised, and when it is
 * switched off/on. Nothing is sent while no responsible contact is configured (default).
 */
object GuardianNotifier {
    /** The responsible contact must still be one of the configured contacts; otherwise nothing is sent. */
    fun configuredPhone(store: SettingsStore): String? {
        val phone = AlertMessage.normalizePhone(store.guardianPhone) ?: return null
        return phone.takeIf { store.contacts().any { c -> AcknowledgementPolicy.samePhone(c.phone, phone) } }
    }

    /** Called from every health check while surveillance is enabled. */
    fun onHealth(context: Context, critical: List<String>, nowWall: Long = System.currentTimeMillis()) {
        val store = SettingsStore(context)
        val phone = configuredPhone(store) ?: return
        val decision = GuardianPolicy.evaluate(store.guardianState, critical.isNotEmpty(), nowWall)
        val body = when (decision.notice) {
            GuardianNotice.NONE -> null
            GuardianNotice.PROBLEM -> GuardianPolicy.problemText(store.alertOriginName, critical, nowWall - decision.state.problemSinceWall)
            GuardianNotice.REMINDER -> GuardianPolicy.reminderText(store.alertOriginName, critical)
            GuardianNotice.RESOLVED -> GuardianPolicy.resolvedText(store.alertOriginName)
        }
        if (body == null) {
            if (decision.state != store.guardianState) store.guardianState = decision.state
            return
        }
        // Persist the attempt before crossing the modem boundary, then record the outcome.
        store.guardianState = decision.state.copy(nextAttemptWall = nowWall + GuardianPolicy.RETRY_AFTER_FAILURE_MS)
        val submitted = NoticeSms.send(context, phone, body).isSuccess
        store.guardianState = GuardianPolicy.afterSend(decision, submitted, nowWall)
        store.log(if (submitted) "Contacto responsable avisado: ${decision.notice.name.lowercase()}" else "Aviso al contacto responsable pendiente de reintento")
    }

    fun onDisarmed(context: Context) {
        val store = SettingsStore(context)
        // A problem episode ends with the surveillance; do not send a later "resolved".
        store.guardianState = GuardianState()
        val phone = configuredPhone(store) ?: return
        val ok = NoticeSms.send(context, phone, GuardianPolicy.disarmedText(store.alertOriginName, NoticeSms.localTime())).isSuccess
        store.guardianDisarmNotified = ok
    }

    fun onArmed(context: Context) {
        val store = SettingsStore(context)
        store.guardianState = GuardianState()
        if (!store.guardianDisarmNotified) return
        val phone = configuredPhone(store)
        if (phone == null) { store.guardianDisarmNotified = false; return }
        if (NoticeSms.send(context, phone, GuardianPolicy.rearmedText(store.alertOriginName, NoticeSms.localTime())).isSuccess)
            store.guardianDisarmNotified = false
    }
}

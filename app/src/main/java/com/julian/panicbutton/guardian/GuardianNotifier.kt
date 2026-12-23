package com.julian.panicbutton.guardian

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import com.julian.panicbutton.alert.AcknowledgementPolicy
import com.julian.panicbutton.alert.AlertRecord
import com.julian.panicbutton.alert.AlertStore
import com.julian.panicbutton.ble.ButtonHealthPolicy
import com.julian.panicbutton.ble.PanicDeviceRegistry
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.sms.AlertMessage
import com.julian.panicbutton.sms.NoticeSms

/**
 * SMS to the contacts chosen by the user about the button itself: problems, switching off/on and,
 * since v1.6.0, a daily or weekly "all is well". Nothing is sent while nobody is chosen (default).
 */
object GuardianNotifier {
    /** Chosen contacts must still be configured contacts; otherwise nothing is sent to them. */
    fun configuredPhones(store: SettingsStore): List<String> =
        store.guardianPhones.mapNotNull { AlertMessage.normalizePhone(it) }
            .filter { phone -> store.contacts().any { c -> AcknowledgementPolicy.samePhone(c.phone, phone) } }.distinct()

    fun facts(context: Context, problems: Set<ProblemKind>): StatusFacts {
        val store = SettingsStore(context)
        val wall = System.currentTimeMillis(); val elapsed = SystemClock.elapsedRealtime(); val boot = AlertRecord.bootCount(context)
        val buttons = store.activeDeviceIds().map { id ->
            val age = ButtonHealthPolicy.readingAgeMs(store.deviceBatteryWall(id), store.deviceBatteryElapsed(id), store.deviceBatteryBoot(id), wall, elapsed, boot)
            ButtonBattery(store.deviceName(id), store.deviceBattery(id)?.takeIf { ButtonHealthPolicy.batteryFresh(age) })
        }
        val phone = runCatching { context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
            .getOrNull()?.takeIf { it in 0..100 }
        return StatusFacts(store.alertOriginName, problems, buttons, phone)
    }

    /** "All is well" needs a signal received from every active button since the phone started. */
    private fun everyButtonHeard(context: Context, store: SettingsStore): Boolean {
        val boot = AlertRecord.bootCount(context)
        return store.activeDeviceIds().filter { PanicDeviceRegistry.heartbeatExpected(store.deviceProtocol(it)) }
            .all { ButtonHealthPolicy.seenThisBoot(store.lastSeenElapsed(it), store.lastSeenBoot(it), boot) }
    }

    private fun alertOpen(context: Context): Boolean =
        runCatching { AlertStore(context).load()?.let { it.status == "OPEN" && it.tracking(context) } }.getOrNull() == true

    /** Called from every health check while surveillance is enabled. */
    fun onHealth(context: Context, critical: List<String>, nowWall: Long = System.currentTimeMillis()) {
        val store = SettingsStore(context)
        val phones = configuredPhones(store)
        if (phones.isEmpty()) return
        val person = store.alertOriginName
        val d = GuardianPolicy.evaluate(store.guardianState, PlainStatus.kinds(critical), nowWall)
        val before = store.guardianOutbox
        var box = before
        when (d.notice) {
            GuardianNotice.NONE -> Unit
            GuardianNotice.PROBLEM -> box = GuardianOutbox.add(box, PendingNotice.Kind.HEALTH, phones, PlainStatus.problem(facts(context, d.confirmed)), nowWall)
            GuardianNotice.REMINDER -> box = GuardianOutbox.add(box, PendingNotice.Kind.HEALTH, phones, PlainStatus.reminder(facts(context, d.confirmed)), nowWall)
            GuardianNotice.RESOLVED -> box = GuardianOutbox.resolved(box, phones, PlainStatus.resolved(person), nowWall)
        }
        if (d.notice != GuardianNotice.NONE) store.log("Aviso a la familia preparado: ${d.notice.name.lowercase()}")

        val plan = store.statusPlan
        var next = store.statusNextWall
        if (plan.stale(next, nowWall)) next = plan.nextAfter(nowWall)
        if (plan.due(next, nowWall) && !GuardianPolicy.unsettled(d) && !alertOpen(context) &&
            (d.confirmed.isNotEmpty() || everyButtonHeard(context, store))) {
            box = GuardianOutbox.add(box, PendingNotice.Kind.STATUS, phones, PlainStatus.status(facts(context, d.confirmed)), nowWall)
            next = plan.nextAfter(nowWall)
            store.log("Mensaje de estado preparado para ${phones.size} contacto${if (phones.size == 1) "" else "s"}")
        }
        // Persist everything before crossing the modem boundary, so a crash cannot repeat a message.
        if (d.state != store.guardianState) store.guardianState = d.state
        if (next != store.statusNextWall) store.statusNextWall = next
        if (box != before) store.guardianOutbox = box
        flush(context, nowWall)
    }

    /** Tries what is waiting. Also called from the settings screen. */
    fun flush(context: Context, nowWall: Long = System.currentTimeMillis()) {
        val store = SettingsStore(context)
        val box = store.guardianOutbox
        if (box.isEmpty()) return
        val allowed = store.contacts().map { it.phone }
        val rest = GuardianOutbox.flush(box, nowWall) { n ->
            // A contact deleted meanwhile gets nothing more.
            allowed.none { AcknowledgementPolicy.samePhone(it, n.phone) } || NoticeSms.send(context, n.phone, n.body).isSuccess
        }
        if (rest != box) store.guardianOutbox = rest
    }

    /** Saves who is told and how often, and explains the change by SMS to the people affected. */
    fun configure(context: Context, phones: List<String>, plan: StatusPlan) {
        val store = SettingsStore(context)
        val now = System.currentTimeMillis()
        val oldPhones = if (store.statusPlan.enabled) configuredPhones(store) else emptyList()
        val planChanged = plan != store.statusPlan
        store.guardianPhones = phones
        store.statusPlan = plan
        val newPhones = if (plan.enabled) configuredPhones(store) else emptyList()
        if (planChanged || store.statusNextWall <= 0L) store.statusNextWall = plan.nextAfter(now)
        val selected = configuredPhones(store)
        var box = store.guardianOutbox.filter { it.phone in selected || it.kind == PendingNotice.Kind.PLAN }
        if (!plan.enabled) box = box.filterNot { it.kind == PendingNotice.Kind.STATUS }
        box = GuardianOutbox.add(box, PendingNotice.Kind.PLAN, oldPhones - newPhones.toSet(), PlainStatus.goodbye(store.alertOriginName), now)
        val toExplain = if (planChanged) newPhones else newPhones - oldPhones.toSet()
        box = GuardianOutbox.add(box, PendingNotice.Kind.PLAN, toExplain, PlainStatus.intro(store.alertOriginName, plan), now)
        store.guardianOutbox = box
        if (selected.isEmpty()) store.guardianState = GuardianState()
        flush(context, now)
    }

    fun onDisarmed(context: Context) {
        val store = SettingsStore(context)
        // A problem episode ends with the surveillance; do not send a later "resolved".
        store.guardianState = GuardianState()
        store.guardianOutbox = store.guardianOutbox.filter { it.kind == PendingNotice.Kind.PLAN }
        val body = PlainStatus.disarmed(store.alertOriginName, NoticeSms.localTime(), store.statusPlan.enabled)
        store.guardianDisarmNotified = configuredPhones(store).count { NoticeSms.send(context, it, body).isSuccess } > 0
    }

    fun onArmed(context: Context) {
        val store = SettingsStore(context)
        store.guardianState = GuardianState()
        // Switched off for a while: the next message is the next planned one, not a late one.
        store.statusNextWall = store.statusPlan.nextAfter(System.currentTimeMillis())
        if (!store.guardianDisarmNotified) return
        store.guardianDisarmNotified = false
        store.guardianOutbox = GuardianOutbox.add(store.guardianOutbox, PendingNotice.Kind.HEALTH, configuredPhones(store),
            PlainStatus.rearmed(store.alertOriginName, NoticeSms.localTime()), System.currentTimeMillis())
        flush(context)
    }
}

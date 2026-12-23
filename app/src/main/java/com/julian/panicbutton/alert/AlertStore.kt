package com.julian.panicbutton.alert

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.julian.panicbutton.data.RuntimeStorage
import com.julian.panicbutton.model.PanicContact
import com.julian.panicbutton.sms.AlertMessage
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class AlertRecord(
    val id: String,
    val source: String,
    val createdWall: Long,
    val createdElapsed: Long,
    val boot: Int,
    val contacts: List<PanicContact>,
    val test: Boolean,
    val callsEnabled: Boolean,
    val callRounds: Int,
    var smsSubscription: Int = -1,
    var callAccount: String = "",
    var status: String = "OPEN",
    var sms: MutableList<SmsJob> = mutableListOf(),
    var locationMessages: Int = 0,
    var locationDone: Boolean = false,
    var locationWaitingForAvailability: Boolean = false,
    var lastLocationLat: Double? = null,
    var lastLocationLon: Double? = null,
    var lastLocationAccuracyM: Float? = null,
    var lastLocationSentAge: Long = -1L,
    var callIndex: Int = 0,
    var callPhase: String = "READY",
    var callSinceAge: Long = 0,
    var callToken: String = "",
    var callDetail: String = "Pendiente",
    var escalationShown: Boolean = false,
    val voiceEnabled: Boolean = true,
    val emergencyText: String = "",
    var feedbackIssued: Boolean = false,
    var initialQueued: Boolean = false,
    var retriggered: Boolean = false,
    var retriggerCount: Int = 0,
    var lastTriggerAge: Long = 0L,
    /** End of the 30-minute full emergency phase, expressed as age since first activation. */
    var automationUntilAge: Long = AlertPolicy.WINDOW_MS,
    /** End of location follow-up, always based on the latest valid activation. */
    var trackingUntilAge: Long = AlertPolicy.TRACKING_WINDOW_MS,
    var followUpStarted: Boolean = false,
    var plannedCallRounds: Int = callRounds,
    var latestSource: String = source,
    var triggerHistory: MutableList<String> = mutableListOf(),
    /** Per-call duration cap captured when the alert is created; 0 = no cap. */
    val callMaxMs: Long = 0L,
    /** A hang-up was already attempted for the current call token. */
    var callHangupRequested: Boolean = false,
    /** An incoming call rang while our call was open; never auto-hang-up this token. */
    var callForeignSeen: Boolean = false,
    /** v1.3.0: the first SMS invited contacts to reply OK (only when replies can be read). */
    val ackHint: Boolean = false,
    /** v1.5.2: number written in the SMS for contacts to call back; "" = "este telefono". */
    val callbackPhone: String = "",
    /** v1.2.0: contact that replied OK. Non-empty stops new cascade calls; SMS/location continue. */
    var acknowledgedBy: String = "",
    var acknowledgedPhone: String = "",
    var acknowledgedAge: Long = -1L,
    /** v1.6.0: contacts already told that their reply was not a clear VOY (one answer each). */
    val clarifiedPhones: MutableSet<String> = mutableSetOf(),
    /** v1.6.0: rounds added because nobody confirmed; see CallCascade. */
    var extraRounds: Int = 0,
    /** v1.6.0: last "nobody has confirmed" voice notice given: 0 none, 1 still calling, 2 finished. */
    var noAnswerStage: Int = 0,
    val homeAddress: String = "",
    var noLocationSent: Boolean = false
) {
    val acknowledged: Boolean get() = acknowledgedBy.isNotEmpty()

    fun clearAcknowledgement() { acknowledgedBy = ""; acknowledgedPhone = ""; acknowledgedAge = -1L }
    fun age(context: Context): Long = AlertPolicy.age(
        createdWall, createdElapsed, boot,
        System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount(context)
    )

    fun automating(context: Context) = AlertPolicy.mayAutomate(age(context), status, automationUntilAge)
    fun tracking(context: Context) = AlertPolicy.mayTrack(age(context), status, trackingUntilAge)
    fun smsMayRetry(context: Context, job: SmsJob): Boolean {
        val currentAge=age(context)
        return AlertPolicy.mayRetrySms(currentAge,status,automationUntilAge,trackingUntilAge,job.trackingOnly)
    }

    fun stopQueued(reason: String) {
        sms.filter { it.state in setOf("QUEUED","WAITING_SERVICE") }.forEach { it.state = "STOPPED"; it.waitingForService=false; it.serviceLossObserved=false; it.detail = reason }
    }

    fun stopFullPhaseQueued(reason: String) {
        sms.filter { !it.trackingOnly && it.state in setOf("QUEUED","WAITING_SERVICE") }.forEach {
            it.state = "STOPPED"; it.waitingForService=false; it.serviceLossObserved=false; it.detail = reason
        }
    }

    fun enqueue(body: String, trackingOnly: Boolean = false) {
        contacts.forEach { sms.add(SmsJob(UUID.randomUUID().toString(), it.name, it.phone, body, trackingOnly=trackingOnly)) }
    }

    /** Queue [body] for every alert contact except [excludedPhone]; follow-up messages may be sent during the 2 h phase. */
    fun enqueueExcept(body: String, excludedPhone: String) {
        contacts.filterNot { AcknowledgementPolicy.samePhone(it.phone, excludedPhone) }
            .forEach { sms.add(SmsJob(UUID.randomUUID().toString(), it.name, it.phone, body, trackingOnly = true)) }
    }

    fun enqueueOnly(body: String, contact: PanicContact) {
        sms.add(SmsJob(UUID.randomUUID().toString(), contact.name, contact.phone, body))
    }

    fun prepareInitial() {
        if (initialQueued || status !in setOf("OPEN", "COUNTDOWN")) return
        status = "OPEN"
        enqueue(AlertMessage.initial(source, test, emergencyText, retriggered, ackHint, callbackPhone))
        initialQueued = true
    }

    fun currentContactIndex(): Int = if (contacts.isNotEmpty()) callIndex % contacts.size else -1

    fun finishCall(age: Long) {
        callIndex++
        callToken = ""
        callPhase = "READY"
        callSinceAge = age + AlertPolicy.CALL_GAP_MS
        callHangupRequested = false
        callForeignSeen = false
    }

    companion object {
        fun bootCount(context: Context): Int = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
        }.getOrDefault(-1)
    }
}

/** One committed current-alert journal, shared by service and receivers in the same process. */
class AlertStore(context: Context) {
    private val prefs = RuntimeStorage.preferences(context, "alert_journal_v3")
    companion object { private val lock = Any() }

    fun load(): AlertRecord? = synchronized(lock) {
        prefs.getString("current", null)?.let { decode(JSONObject(it)) }
    }

    fun save(record: AlertRecord) = synchronized(lock) {
        check(prefs.edit().putString("current", encode(record).toString()).commit()) { "No se pudo guardar la alerta" }
    }

    fun update(block: (AlertRecord) -> Unit) = synchronized(lock) {
        load()?.let { block(it); save(it) }
    }

    private fun encode(a: AlertRecord) = JSONObject().apply {
        put("id", a.id); put("source", a.source)
        put("wall", a.createdWall); put("elapsed", a.createdElapsed); put("boot", a.boot)
        put("smsSubscription", a.smsSubscription); put("callAccount", a.callAccount)
        put("test", a.test); put("calls", a.callsEnabled); put("callRounds", a.callRounds)
        put("status", a.status)
        put("locationMessages", a.locationMessages); put("locationDone", a.locationDone); put("locationWaitingForAvailability", a.locationWaitingForAvailability)
        a.lastLocationLat?.let { put("lastLocationLat", it) }
        a.lastLocationLon?.let { put("lastLocationLon", it) }
        a.lastLocationAccuracyM?.let { put("lastLocationAccuracyM", it.toDouble()) }
        put("lastLocationSentAge", a.lastLocationSentAge)
        put("callIndex", a.callIndex); put("callPhase", a.callPhase); put("callSince", a.callSinceAge)
        put("callToken", a.callToken); put("callDetail", a.callDetail); put("escalation", a.escalationShown)
        put("callMaxMs", a.callMaxMs); put("callHangupRequested", a.callHangupRequested); put("callForeignSeen", a.callForeignSeen)
        put("voiceEnabled", a.voiceEnabled); put("emergencyText", a.emergencyText)
        put("feedbackIssued", a.feedbackIssued); put("initialQueued", a.initialQueued); put("retriggered", a.retriggered)
        put("retriggerCount", a.retriggerCount); put("lastTriggerAge", a.lastTriggerAge)
        put("automationUntilAge", a.automationUntilAge); put("trackingUntilAge", a.trackingUntilAge)
        put("followUpStarted", a.followUpStarted); put("plannedCallRounds", a.plannedCallRounds)
        put("latestSource", a.latestSource)
        put("triggerHistory", JSONArray(a.triggerHistory.toList()))
        put("ackHint", a.ackHint); put("callbackPhone", a.callbackPhone); put("acknowledgedBy", a.acknowledgedBy)
        put("acknowledgedPhone", a.acknowledgedPhone); put("acknowledgedAge", a.acknowledgedAge)
        put("clarified", JSONArray(a.clarifiedPhones.toList())); put("extraRounds", a.extraRounds); put("noAnswerStage", a.noAnswerStage)
        put("homeAddress", a.homeAddress); put("noLocationSent", a.noLocationSent)
        put("contacts", JSONArray().apply { a.contacts.forEach { put(JSONObject().put("name", it.name).put("phone", it.phone)) } })
        put("sms", JSONArray().apply { a.sms.forEach { j -> put(JSONObject().apply {
            put("id", j.id); put("name", j.name); put("phone", j.phone); put("body", j.body)
            put("state", j.state); put("attempts", j.attempts); put("due", j.dueAge); put("submitted", j.submittedAge)
            put("parts", j.parts); put("detail", j.detail); put("retryable", j.retryable)
            put("waitForCallEnd", j.waitForCallEnd); put("unknownRetries", j.unknownRetries); put("waitingForService", j.waitingForService); put("serviceLossObserved", j.serviceLossObserved)
            put("trackingOnly", j.trackingOnly)
            put("sent", JSONObject().apply { j.sent.forEach { (key, value) -> put(key.toString(), value) } })
            put("delivered", JSONArray(j.delivered.toList()))
        }) } })
    }

    private fun decode(o: JSONObject): AlertRecord {
        val c = o.getJSONArray("contacts")
        val contacts = List(c.length()) { PanicContact(c.getJSONObject(it).getString("name"), c.getJSONObject(it).getString("phone")) }
        val a = AlertRecord(
            id = o.optString("id", UUID.randomUUID().toString()),
            source = o.optString("source", "Alerta"),
            createdWall = o.optLong("wall"),
            createdElapsed = o.optLong("elapsed"),
            boot = o.optInt("boot", -1),
            contacts = contacts,
            test = o.optBoolean("test", true),
            callsEnabled = o.optBoolean("calls", true),
            callRounds = o.optInt("callRounds", 2).coerceIn(1, 5),
            smsSubscription = o.optInt("smsSubscription", -1),
            callAccount = o.optString("callAccount"),
            voiceEnabled = o.optBoolean("voiceEnabled", true),
            emergencyText = o.optString("emergencyText"),
            retriggered = o.optBoolean("retriggered", false),
            // Alerts persisted by v1.1.9 or earlier had no cap: keep that behaviour on upgrade.
            callMaxMs = o.optLong("callMaxMs", 0L).coerceAtLeast(0L),
            // Journals written by v1.1.x have none of these keys: no OK hint, not acknowledged.
            ackHint = o.optBoolean("ackHint", false),
            // Alerts saved before v1.5.2 have no number: keep the old "este telefono" wording.
            callbackPhone = o.optString("callbackPhone", ""),
            homeAddress = o.optString("homeAddress", "")
        )
        val clarified = o.optJSONArray("clarified") ?: JSONArray()
        for (n in 0 until clarified.length()) a.clarifiedPhones.add(clarified.getString(n))
        a.extraRounds = o.optInt("extraRounds", 0); a.noAnswerStage = o.optInt("noAnswerStage", 0)
        // An alert already open during the update must not get a late "no location" SMS.
        a.noLocationSent = o.optBoolean("noLocationSent", true)
        a.callHangupRequested = o.optBoolean("callHangupRequested", false)
        a.callForeignSeen = o.optBoolean("callForeignSeen", false)
        a.acknowledgedBy = o.optString("acknowledgedBy", "")
        a.acknowledgedPhone = o.optString("acknowledgedPhone", "")
        a.acknowledgedAge = o.optLong("acknowledgedAge", -1L)
        a.status = o.optString("status", "OPEN")
        if (a.status == "ACKNOWLEDGED") a.status = "CANCELLED" // Migration from the old SMS-acknowledgement model.
        a.locationMessages = o.optInt("locationMessages"); a.locationDone = o.optBoolean("locationDone")
        a.locationWaitingForAvailability = o.optBoolean("locationWaitingForAvailability", false)
        if (o.has("lastLocationLat") && !o.isNull("lastLocationLat")) a.lastLocationLat = o.optDouble("lastLocationLat")
        if (o.has("lastLocationLon") && !o.isNull("lastLocationLon")) a.lastLocationLon = o.optDouble("lastLocationLon")
        if (o.has("lastLocationAccuracyM") && !o.isNull("lastLocationAccuracyM")) a.lastLocationAccuracyM = o.optDouble("lastLocationAccuracyM").toFloat()
        a.lastLocationSentAge = o.optLong("lastLocationSentAge", -1L)
        a.callIndex = o.optInt("callIndex"); a.callPhase = o.optString("callPhase", "READY")
        a.callSinceAge = o.optLong("callSince"); a.callToken = o.optString("callToken")
        a.callDetail = o.optString("callDetail"); a.escalationShown = o.optBoolean("escalation")
        a.feedbackIssued = o.optBoolean("feedbackIssued", true)
        a.initialQueued = o.optBoolean("initialQueued", (o.optJSONArray("sms")?.length() ?: 0) > 0)
        a.retriggerCount = o.optInt("retriggerCount", if (a.retriggered) 1 else 0)
        a.lastTriggerAge = o.optLong("lastTriggerAge", 0L)
        a.automationUntilAge = o.optLong("automationUntilAge", AlertPolicy.WINDOW_MS).coerceAtLeast(AlertPolicy.WINDOW_MS)
        // v1.0.1 had only the 30-minute horizon. During an in-place upgrade, preserve that
        // full-phase deadline and derive the new 2-hour follow-up from the latest activation.
        a.trackingUntilAge = if (o.has("trackingUntilAge")) o.optLong("trackingUntilAge", AlertPolicy.TRACKING_WINDOW_MS)
            else a.lastTriggerAge + AlertPolicy.TRACKING_WINDOW_MS
        a.trackingUntilAge = a.trackingUntilAge.coerceAtLeast(a.automationUntilAge)
        a.followUpStarted = o.optBoolean("followUpStarted", false)
        a.plannedCallRounds = o.optInt("plannedCallRounds", a.callRounds).coerceAtLeast(a.callRounds)
        a.latestSource = o.optString("latestSource", a.source).ifBlank { a.source }
        val history = o.optJSONArray("triggerHistory") ?: JSONArray()
        for (n in 0 until history.length()) a.triggerHistory.add(history.optString(n))
        if (a.triggerHistory.isEmpty()) a.triggerHistory.add("0|${a.source}")
        val jobs = o.optJSONArray("sms") ?: JSONArray()
        a.sms = MutableList(jobs.length()) { i ->
            val j = jobs.getJSONObject(i)
            val body = j.getString("body")
            val migratedLocation = body.contains("https://maps.google.com/?q=") ||
                body.contains("Ubicacion actualizada.") || body.contains("Sin ubicacion reciente disponible.")
            SmsJob(j.getString("id"), j.getString("name"), j.getString("phone"), body,
                trackingOnly = j.optBoolean("trackingOnly", migratedLocation)).apply {
                state = j.optString("state", "QUEUED"); attempts = j.optInt("attempts"); dueAge = j.optLong("due")
                submittedAge = j.optLong("submitted"); parts = j.optInt("parts"); detail = j.optString("detail")
                retryable = j.optBoolean("retryable"); waitForCallEnd = j.optBoolean("waitForCallEnd")
                unknownRetries = j.optInt("unknownRetries", 0); waitingForService = j.optBoolean("waitingForService", false); serviceLossObserved = j.optBoolean("serviceLossObserved", false)
                val s = j.optJSONObject("sent") ?: JSONObject(); s.keys().forEach { sent[it.toInt()] = s.getInt(it) }
                val d = j.optJSONArray("delivered") ?: JSONArray(); for (n in 0 until d.length()) delivered.add(d.getInt(n))
            }
        }
        return a
    }
}

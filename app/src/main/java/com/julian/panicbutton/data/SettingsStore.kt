package com.julian.panicbutton.data

import android.content.Context
import com.julian.panicbutton.ble.PanicGesture
import com.julian.panicbutton.model.PanicContact
import org.json.JSONArray
import org.json.JSONObject

data class WelcomeSmsTracking(
    val state:String,
    val token:String,
    val parts:Int,
    val requestedWall:Long,
    val attempts:Int,
    val nextRetryWall:Long,
    val detail:String,
    val sent:Set<Int>,
    val delivered:Set<Int>
)

class SettingsStore(private val context: Context) {
    private val prefs = RuntimeStorage.preferences(context, "panic_settings")
    private val history get() = if (RuntimeStorage.unlocked(context))
        context.getSharedPreferences("panic_settings", Context.MODE_PRIVATE) else null

    var voiceEnabled: Boolean
        get() = prefs.getBoolean("voice_v4", true)
        set(value) { prefs.edit().putBoolean("voice_v4", value).apply() }

    var emergencyText: String
        get() = prefs.getString("emergency_text_v4", "") ?: ""
        set(value) { prefs.edit().putString("emergency_text_v4", value.trim().take(160)).apply() }

    /** Identity shown to newly-added emergency contacts. Numbers are user-confirmed because Android/carriers may not expose them reliably. */
    var alertOriginName: String
        get() = prefs.getString("alert_origin_name_v1", "") ?: ""
        set(value) { prefs.edit().putString("alert_origin_name_v1", value.trim().take(60)).apply() }

    var smsOriginPhone: String
        get() = prefs.getString("sms_origin_phone_v1", "") ?: ""
        set(value) { prefs.edit().putString("sms_origin_phone_v1", value.trim().take(24)).apply() }

    var callOriginPhone: String
        get() = prefs.getString("call_origin_phone_v1", "") ?: ""
        set(value) { prefs.edit().putString("call_origin_phone_v1", value.trim().take(24)).apply() }

    var recoveryStatus: String
        get() = prefs.getString("recovery_status_v4", "Pendiente de comprobar un reinicio real") ?: ""
        set(value) { prefs.edit().putString("recovery_status_v4", value).apply() }

    var recoveredBoot: Int
        get() = prefs.getInt("recovered_boot_v4", -1)
        set(value) { check(prefs.edit().putInt("recovered_boot_v4", value).commit()) }

    fun contacts(): MutableList<PanicContact> {
        val raw = prefs.getString("contacts", null) ?: return mutableListOf()
        return runCatching {
            val array = JSONArray(raw)
            MutableList(array.length()) { i ->
                val item = array.getJSONObject(i)
                PanicContact(item.getString("name"), item.getString("phone"), item.optBoolean("enabled", true))
            }.filterNot { it.name.startsWith("Contacto de prueba") && it.phone in setOf("600000001", "600000002") }.toMutableList()
        }.getOrElse { mutableListOf() }
    }

    fun saveContacts(contacts: List<PanicContact>) {
        val array = JSONArray()
        contacts.forEach { contact ->
            array.put(JSONObject().apply {
                put("name", contact.name)
                put("phone", contact.phone)
                put("enabled", contact.enabled)
            })
        }
        check(prefs.edit().putString("contacts", array.toString()).commit()) { "No se pudieron guardar los contactos" }
    }

    /** SMS informativos pendientes: se conservan hasta que permisos y SIM permitan enviarlos. */
    fun pendingWelcomeContacts(): MutableList<PanicContact> {
        val raw = prefs.getString("pending_welcome_sms_v1", null) ?: return mutableListOf()
        return runCatching {
            val array = JSONArray(raw)
            MutableList(array.length()) { i ->
                val item = array.getJSONObject(i)
                PanicContact(item.getString("name"), item.getString("phone"), true)
            }
        }.getOrElse { mutableListOf() }
    }

    fun queueWelcomeSms(contact: PanicContact) {
        val pending = pendingWelcomeContacts().filterNot { it.phone == contact.phone }.toMutableList()
        pending.add(contact.copy(enabled = true))
        clearWelcomeSmsTracking(contact.phone)
        savePendingWelcomeSms(pending)
    }

    fun hasPendingWelcomeSms(phone: String): Boolean = pendingWelcomeContacts().any { it.phone == phone }

    fun replacePendingWelcomeSms(oldPhone: String, contact: PanicContact) {
        val pending = pendingWelcomeContacts()
        if (pending.none { it.phone == oldPhone }) return
        val updated = pending.filterNot { it.phone == oldPhone || it.phone == contact.phone }.toMutableList()
        updated.add(contact.copy(enabled = true))
        if(oldPhone != contact.phone) {
            clearWelcomeSmsTracking(oldPhone)
            clearWelcomeSmsTracking(contact.phone)
        }
        savePendingWelcomeSms(updated)
    }

    fun removePendingWelcomeSms(phone: String) {
        savePendingWelcomeSms(pendingWelcomeContacts().filterNot { it.phone == phone })
    }

    private fun savePendingWelcomeSms(contacts: List<PanicContact>) {
        val array = JSONArray()
        contacts.forEach { contact ->
            array.put(JSONObject().apply {
                put("name", contact.name)
                put("phone", contact.phone)
            })
        }
        check(prefs.edit().putString("pending_welcome_sms_v1", array.toString()).commit()) { "No se pudo guardar el SMS informativo pendiente" }
    }

    private fun welcomeTrackingKey(phone:String)="welcome_sms_tracking_v2_${phone.trim()}"

    fun welcomeSmsTracking(phone:String): WelcomeSmsTracking? {
        val raw=prefs.getString(welcomeTrackingKey(phone),null) ?: return null
        return runCatching {
            val o=JSONObject(raw)
            val sent=o.optJSONArray("sent") ?: JSONArray()
            val delivered=o.optJSONArray("delivered") ?: JSONArray()
            val token=o.optString("token","")
            WelcomeSmsTracking(
                o.optString("state",""),
                token,
                o.optInt("parts",0),
                o.optLong("requestedWall",0L),
                if(o.has("attempts")) o.optInt("attempts",0) else if(token.isNotBlank()) 1 else 0,
                o.optLong("nextRetryWall",0L),
                o.optString("detail",""),
                (0 until sent.length()).map { sent.getInt(it) }.toSet(),
                (0 until delivered.length()).map { delivered.getInt(it) }.toSet()
            )
        }.getOrNull()
    }

    private fun saveWelcomeSmsTracking(phone:String,state:WelcomeSmsTracking) {
        val o=JSONObject().apply {
            put("state",state.state)
            put("token",state.token)
            put("parts",state.parts)
            put("requestedWall",state.requestedWall)
            put("attempts",state.attempts)
            put("nextRetryWall",state.nextRetryWall)
            put("detail",state.detail)
            put("sent",JSONArray(state.sent.sorted()))
            put("delivered",JSONArray(state.delivered.sorted()))
        }
        check(prefs.edit().putString(welcomeTrackingKey(phone),o.toString()).commit()) {
            "No se pudo guardar el estado del SMS informativo"
        }
    }

    fun beginWelcomeSms(contact:PanicContact,token:String,parts:Int,attempts:Int) {
        saveWelcomeSmsTracking(contact.phone,WelcomeSmsTracking(
            "REQUESTED",token,parts,System.currentTimeMillis(),attempts,0L,
            "Solicitud $attempts registrada; esperando confirmación del módem",emptySet(),emptySet()
        ))
    }

    fun markWelcomeSmsSentPart(phone:String,token:String,part:Int): WelcomeSmsTracking? {
        val current=welcomeSmsTracking(phone) ?: return null
        if(current.token!=token || part !in 0 until current.parts) return null
        val sent=current.sent+part
        val complete=sent.size>=current.parts
        val nextState=when {
            complete -> "SENT"
            current.state in setOf("FAILED","FAILED_FINAL") -> current.state
            else -> "REQUESTED"
        }
        val updated=current.copy(
            state=nextState,
            sent=sent,
            detail=when {
                complete -> "SMS enviado; esperando confirmación de entrega"
                current.state in setOf("FAILED","FAILED_FINAL") -> current.detail
                else -> "Envío confirmado para ${sent.size}/${current.parts} segmento(s)"
            }
        )
        saveWelcomeSmsTracking(phone,updated)
        return updated
    }

    fun markWelcomeSmsDeliveredPart(phone:String,token:String,part:Int): WelcomeSmsTracking? {
        val current=welcomeSmsTracking(phone) ?: return null
        if(current.token!=token || part !in 0 until current.parts) return null
        val delivered=current.delivered+part
        val complete=delivered.size>=current.parts
        val updated=current.copy(
            state=if(complete) "DELIVERED" else current.state,
            delivered=delivered,
            detail=if(complete) "SMS entregado al destinatario" else "Entrega confirmada para ${delivered.size}/${current.parts} segmento(s)"
        )
        saveWelcomeSmsTracking(phone,updated)
        return updated
    }

    fun markWelcomeSmsFailed(
        phone:String,
        token:String,
        detail:String,
        terminal:Boolean,
        nextRetryWall:Long
    ): WelcomeSmsTracking? {
        val current=welcomeSmsTracking(phone) ?: return null
        if(current.token!=token) return null
        val updated=current.copy(
            state=if(terminal) "FAILED_FINAL" else "FAILED",
            nextRetryWall=if(terminal) 0L else nextRetryWall,
            detail=detail.take(220)
        )
        saveWelcomeSmsTracking(phone,updated)
        return updated
    }

    fun resetWelcomeSmsForManualRetry(phone:String):Boolean {
        if(!hasPendingWelcomeSms(phone)) return false
        clearWelcomeSmsTracking(phone)
        return true
    }

    fun markWelcomeSmsDeliveryUnconfirmed(phone:String,token:String,detail:String): WelcomeSmsTracking? {
        val current=welcomeSmsTracking(phone) ?: return null
        if(current.token!=token) return null
        val updated=current.copy(
            state=when(current.state) {
                "DELIVERED" -> "DELIVERED"
                "FAILED","FAILED_FINAL" -> current.state
                else -> "SENT"
            },
            detail=if(current.state in setOf("FAILED","FAILED_FINAL")) current.detail else detail.take(180)
        )
        saveWelcomeSmsTracking(phone,updated)
        return updated
    }

    fun clearWelcomeSmsTracking(phone:String) {
        prefs.edit().remove(welcomeTrackingKey(phone)).commit()
    }

    var smsSim: Int
        get() = prefs.getInt("sms_sim_v3", -1)
        set(value) { check(prefs.edit().putInt("sms_sim_v3", value).commit()) { "No se pudo guardar la SIM de SMS" } }

    var callSim: String
        get() = prefs.getString("call_sim_v3", "") ?: ""
        set(value) { check(prefs.edit().putString("call_sim_v3", value).commit()) { "No se pudo guardar la SIM de llamadas" } }

    var monitoringEnabled: Boolean
        get() = prefs.getBoolean("monitoring_v3", false)
        set(value) { check(prefs.edit().putBoolean("monitoring_v3", value).commit()) }

    /** v1.3.1: wall time of the last full PRUEBA started from this phone; 0 = none recorded. */
    var lastFullTestWall: Long
        get() = prefs.getLong("last_full_test_wall_v1", 0L)
        set(value) { prefs.edit().putLong("last_full_test_wall_v1", value).apply() }
    /** v1.3.1: when the reminder started counting (first health check after install/upgrade). */
    var testReminderBaselineWall: Long
        get() = prefs.getLong("test_reminder_baseline_wall_v1", 0L)
        set(value) { prefs.edit().putLong("test_reminder_baseline_wall_v1", value).apply() }
    var monitoringStartedWall: Long
        get() = prefs.getLong("monitoring_started_wall_v6", 0L)
        set(value) { prefs.edit().putLong("monitoring_started_wall_v6", value).apply() }
    var monitoringStartedElapsed: Long
        get() = prefs.getLong("monitoring_started_elapsed_v7", -1L)
        set(value) { prefs.edit().putLong("monitoring_started_elapsed_v7", value).apply() }
    var monitoringStartedBoot: Int
        get() = prefs.getInt("monitoring_started_boot_v7", -1)
        set(value) { prefs.edit().putInt("monitoring_started_boot_v7", value).apply() }
    var healthLastCheckedWall: Long
        get() = prefs.getLong("health_last_checked_wall_v7", 0L)
        set(value) { prefs.edit().putLong("health_last_checked_wall_v7", value).apply() }
    var healthLastCheckedElapsed: Long
        get() = prefs.getLong("health_last_checked_elapsed_v8", -1L)
        set(value) { prefs.edit().putLong("health_last_checked_elapsed_v8", value).apply() }
    var healthLastCheckedBoot: Int
        get() = prefs.getInt("health_last_checked_boot_v8", -1)
        set(value) { prefs.edit().putInt("health_last_checked_boot_v8", value).apply() }

    var healthStatus: String
        get() = prefs.getString("health_status_v6", "Supervisión pendiente") ?: "Supervisión pendiente"
        set(value) { prefs.edit().putString("health_status_v6", value).apply() }

    var healthIssueSignature: String
        get() = prefs.getString("health_issue_signature_v6", "") ?: ""
        set(value) { prefs.edit().putString("health_issue_signature_v6", value).apply() }

    var healthAdvisorySignature: String
        get() = prefs.getString("health_advisory_signature_v10", "") ?: ""
        set(value) { prefs.edit().putString("health_advisory_signature_v10", value).apply() }

    var callsEnabled: Boolean
        get() = prefs.getBoolean("calls_enabled_v3", true)
        set(value) { check(prefs.edit().putBoolean("calls_enabled_v3", value).commit()) { "No se pudo guardar la configuración de llamadas" } }

    var callRounds: Int
        get() = prefs.getInt("call_rounds_v5", 2).coerceIn(1, 5)
        set(value) { check(prefs.edit().putInt("call_rounds_v5", value.coerceIn(1, 5)).commit()) { "No se pudieron guardar las rondas" } }

    /** Per-call duration cap in minutes; 0 = no cap. See CallLimitPolicy. */
    var callMaxMinutes: Int
        get() = com.julian.panicbutton.telecom.CallLimitPolicy.normalize(
            prefs.getInt("call_max_minutes_v1", com.julian.panicbutton.telecom.CallLimitPolicy.DEFAULT_MINUTES))
        set(value) { check(prefs.edit().putInt("call_max_minutes_v1",
            com.julian.panicbutton.telecom.CallLimitPolicy.normalize(value)).commit()) { "No se pudo guardar la duración máxima de llamada" } }

    var triggerEvents: Set<Int>
        get() {
            val stored = prefs.getStringSet("trigger_events_v5", null)
            val parsed = stored?.mapNotNull { it.toIntOrNull() }?.filter { it in PanicGesture.SUPPORTED_EVENT_CODES }?.toSet().orEmpty()
            return if (parsed.isEmpty()) setOf(PanicGesture.EVENT_LONG_PRESS) else parsed
        }
        set(value) {
            val safe = value.filter { it in PanicGesture.SUPPORTED_EVENT_CODES }.toSet()
            val final = if (safe.isEmpty()) setOf(PanicGesture.EVENT_LONG_PRESS) else safe
            check(prefs.edit().putStringSet("trigger_events_v5", final.map { it.toString() }.toSet()).commit()) { "No se pudieron guardar las pulsaciones" }
        }

    var scanIssue: String
        get() = prefs.getString("scan_issue_v3", "Escucha pendiente de iniciar") ?: ""
        set(value) { prefs.edit().putString("scan_issue_v3", value).apply() }

    var lastBleRepairWall: Long
        get() = prefs.getLong("ble_repair_wall_v9", 0L)
        set(value) { prefs.edit().putLong("ble_repair_wall_v9", value).apply() }

    var lastBleRepairReason: String
        get() = prefs.getString("ble_repair_reason_v9", "") ?: ""
        set(value) { prefs.edit().putString("ble_repair_reason_v9", value).apply() }

    var bleRepairCount: Int
        get() = prefs.getInt("ble_repair_count_v9", 0)
        set(value) { prefs.edit().putInt("ble_repair_count_v9", value.coerceAtLeast(0)).apply() }

    fun companionDisappearElapsed(id: String): Long = prefs.getLong("companion_disappear_elapsed_$id", -1L)
    fun companionDisappeared(id: String, elapsed: Long) {
        prefs.edit().putLong("companion_disappear_elapsed_$id", elapsed).apply()
    }

    fun asked(permission: String) = prefs.getBoolean("asked_$permission", false)
    fun markAsked(permission: String) { prefs.edit().putBoolean("asked_$permission", true).apply() }
    fun seen(id: String, wall: Long, protocolId: String? = null) {
        val e = prefs.edit().putLong("seen_$id", wall)
        if (!protocolId.isNullOrBlank()) e.putString("seen_protocol_$id", protocolId)
        e.apply()
    }
    fun lastSeen(id: String) = prefs.getLong("seen_$id", 0)
    fun lastSeenProtocol(id: String): String? = prefs.getString("seen_protocol_$id", null)?.takeIf { it.isNotBlank() }
    fun lastSeenElapsed(id: String) = prefs.getLong("seen_elapsed_$id", -1L)
    fun lastSeenBoot(id: String) = prefs.getInt("seen_boot_$id", -1)
    fun deviceBattery(id: String): Int? = prefs.getInt("battery_$id", -1).takeIf { it in 0..100 }
    fun deviceBatteryWall(id: String): Long = prefs.getLong("battery_wall_$id", 0L)
    fun deviceBatteryElapsed(id: String): Long = prefs.getLong("battery_elapsed_$id", -1L)
    fun deviceBatteryBoot(id: String): Int = prefs.getInt("battery_boot_$id", -1)
    fun deviceEncrypted(id: String): Boolean? = if (prefs.contains("encrypted_$id")) prefs.getBoolean("encrypted_$id", false) else null
    fun deviceProtocol(id: String): String? = prefs.getString("device_protocol_$id", null)?.takeIf { it.isNotBlank() }
    fun deviceModelId(id: String): Int? = prefs.getInt("device_type_$id", -1).takeIf { it >= 0 }
    fun deviceModelName(id: String): String? = prefs.getString("device_model_name_$id", null)?.takeIf { it.isNotBlank() }
    fun deviceFirmware(id: String): String? = prefs.getString("firmware_$id", null)?.takeIf { it.isNotBlank() }
    fun deviceTelemetry(
        id: String,
        batteryPercent: Int?,
        batteryObserved: Boolean,
        encrypted: Boolean,
        wall: Long,
        elapsed: Long,
        boot: Int,
        protocolId: String? = null,
        deviceTypeId: Int? = null,
        modelName: String? = null,
        firmware: String? = null
    ) {
        val e = prefs.edit().putLong("seen_$id", wall).putLong("seen_elapsed_$id", elapsed).putInt("seen_boot_$id", boot)
            .putBoolean("encrypted_$id", encrypted)
        if (!protocolId.isNullOrBlank()) e.putString("device_protocol_$id", protocolId)
        if (deviceTypeId != null) e.putInt("device_type_$id", deviceTypeId)
        if (!modelName.isNullOrBlank()) e.putString("device_model_name_$id", modelName)
        if (!firmware.isNullOrBlank()) e.putString("firmware_$id", firmware)
        if (batteryObserved) {
            if (batteryPercent != null && batteryPercent in 0..100) {
                e.putInt("battery_$id", batteryPercent).putLong("battery_wall_$id", wall)
                    .putLong("battery_elapsed_$id", elapsed).putInt("battery_boot_$id", boot)
            } else {
                // A battery field was present but invalid: do not keep presenting an old value as current.
                e.remove("battery_$id").remove("battery_wall_$id").remove("battery_elapsed_$id").remove("battery_boot_$id")
            }
        }
        e.apply()
    }
    fun lastPacket(id: String): Pair<String?, Long> = prefs.getString("packet_$id", null) to prefs.getLong("packet_time_$id", -1)
    fun packet(id: String, hash: String, elapsed: Long) {
        prefs.edit().putString("packet_$id", hash).putLong("packet_time_$id", elapsed).commit()
    }
    fun clearPackets() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("packet_") }.forEach { e.remove(it) }
        e.commit()
    }

    // v0.1 automatically collected untrusted addresses; these are NOT authorizations.
    fun deviceIds(): MutableList<String> = prefs.getStringSet("approved_devices_v2", emptySet())!!.sorted().toMutableList()
    fun activeDeviceIds(): List<String> = deviceIds().filter { deviceEnabled(it) }

    fun addDevice(id: String, name: String, protocolId: String? = null) {
        val values = deviceIds().toMutableSet()
        values.add(id)
        val e = prefs.edit()
            .putStringSet("approved_devices_v2", values)
            .putString("device_name_$id", name)
            .putBoolean("device_enabled_$id", true)
        if (!protocolId.isNullOrBlank()) e.putString("device_protocol_$id", protocolId)
        check(e.commit()) { "No se pudo autorizar el botón" }
    }

    fun deviceName(id: String): String = prefs.getString("device_name_$id", id) ?: id
    fun renameDevice(id: String, name: String) {
        if (id in deviceIds()) check(prefs.edit().putString("device_name_$id", name.trim().take(50)).commit()) { "No se pudo renombrar el botón" }
    }
    fun deviceEnabled(id: String): Boolean = prefs.getBoolean("device_enabled_$id", true)
    fun setDeviceEnabled(id: String, enabled: Boolean) {
        if (id in deviceIds()) check(prefs.edit().putBoolean("device_enabled_$id", enabled).commit()) { "No se pudo cambiar el estado del botón" }
    }
    fun removeDevice(id: String) {
        check(prefs.edit().putStringSet("approved_devices_v2", deviceIds().filterNot { it == id }.toSet())
            .remove("device_name_$id").remove("device_enabled_$id")
            .remove("seen_$id").remove("seen_elapsed_$id").remove("seen_boot_$id").remove("seen_protocol_$id")
            .remove("battery_$id").remove("battery_wall_$id").remove("battery_elapsed_$id").remove("battery_boot_$id")
            .remove("encrypted_$id").remove("device_protocol_$id").remove("device_type_$id")
            .remove("device_model_name_$id").remove("firmware_$id").commit()) { "No se pudo retirar el botón" }
    }

    var lastSeenDevice: String
        get() = prefs.getString("last_seen_device", "") ?: ""
        set(value) { prefs.edit().putString("last_seen_device", value).apply() }

    var lastButtonTest: String
        get() = prefs.getString("last_button_test_v5", "Aún no se ha recibido ninguna pulsación en modo prueba.") ?: ""
        set(value) { prefs.edit().putString("last_button_test_v5", value).apply() }

    var smsConsent: Boolean
        get() = prefs.getBoolean("sms_consent", false)
        set(value) { check(prefs.edit().putBoolean("sms_consent", value).commit()) { "No se pudo guardar el estado de avisos reales" } }

    // ---- v1.2.0 additions. New keys only: an in-place update keeps every v1.1.x setting intact. ----

    /** Answer incoming calls on speaker while an alert is active. Needs ANSWER_PHONE_CALLS. */
    var autoAnswerEnabled: Boolean
        get() = prefs.getBoolean("auto_answer_v1", true)
        set(value) { check(prefs.edit().putBoolean("auto_answer_v1", value).commit()) { "No se pudo guardar la respuesta automática" } }

    /** Stop new cascade calls when an alert contact replies OK by SMS. Needs RECEIVE_SMS. */
    var smsAckEnabled: Boolean
        get() = prefs.getBoolean("sms_ack_v1", true)
        set(value) { check(prefs.edit().putBoolean("sms_ack_v1", value).commit()) { "No se pudo guardar la respuesta OK" } }

    /** Tell the contacts that the alert was cancelled on the phone. */
    var cancelNoticeEnabled: Boolean
        get() = prefs.getBoolean("cancel_notice_v1", true)
        set(value) { check(prefs.edit().putBoolean("cancel_notice_v1", value).commit()) { "No se pudo guardar el aviso de cancelación" } }

    /** v1.6.0: contacts told about the button. The single contact of v1.3.0 is kept as the first one. */
    var guardianPhones: List<String>
        get() = (prefs.getString("guardian_phones_v2", null) ?: prefs.getString("guardian_phone_v1", "") ?: "")
            .split("|").map { it.trim() }.filter { it.isNotEmpty() }
        set(value) { check(prefs.edit().putString("guardian_phones_v2", value.map { it.trim().take(24) }.distinct().joinToString("|")).commit()) { "No se pudieron guardar los contactos" } }

    /** v1.6.0: daily or weekly status SMS; off by default. */
    var statusPlan: com.julian.panicbutton.guardian.StatusPlan
        get() = com.julian.panicbutton.guardian.StatusPlan(
            com.julian.panicbutton.guardian.StatusFrequency.values().firstOrNull { it.name == prefs.getString("status_frequency_v1", "OFF") }
                ?: com.julian.panicbutton.guardian.StatusFrequency.OFF,
            prefs.getInt("status_weekday_v1", java.util.Calendar.MONDAY).coerceIn(1, 7),
            prefs.getInt("status_hour_v1", 10).coerceIn(0, 23),
            prefs.getInt("status_minute_v1", 0).coerceIn(0, 59)
        )
        set(value) {
            check(prefs.edit().putString("status_frequency_v1", value.frequency.name).putInt("status_weekday_v1", value.weekday)
                .putInt("status_hour_v1", value.hour).putInt("status_minute_v1", value.minute).commit()) { "No se pudo guardar el mensaje de estado" }
        }

    var statusNextWall: Long
        get() = prefs.getLong("status_next_wall_v1", -1L)
        set(value) { check(prefs.edit().putLong("status_next_wall_v1", value).commit()) { "No se pudo guardar el mensaje de estado" } }

    var guardianState: com.julian.panicbutton.guardian.GuardianState
        get() = runCatching {
            val o = JSONObject(prefs.getString("guardian_state_v2", "{}") ?: "{}")
            val kinds = com.julian.panicbutton.guardian.ProblemKind.values().associateBy { it.name }
            val since = o.optJSONObject("since") ?: JSONObject()
            val notified = o.optJSONArray("notified") ?: JSONArray()
            com.julian.panicbutton.guardian.GuardianState(
                since.keys().asSequence().mapNotNull { k -> kinds[k]?.let { it to since.getLong(k) } }.toMap(),
                (0 until notified.length()).mapNotNull { kinds[notified.getString(it)] }.toSet(),
                o.optLong("last", -1L)
            )
        }.getOrDefault(com.julian.panicbutton.guardian.GuardianState())
        set(value) {
            val o = JSONObject().put("since", JSONObject().apply { value.since.forEach { (k, v) -> put(k.name, v) } })
                .put("notified", JSONArray(value.notified.map { it.name })).put("last", value.lastNotifiedWall)
            check(prefs.edit().putString("guardian_state_v2", o.toString()).commit()) { "No se pudo guardar el estado de los avisos" }
        }

    var guardianOutbox: List<com.julian.panicbutton.guardian.PendingNotice>
        get() = runCatching {
            val a = JSONArray(prefs.getString("guardian_outbox_v1", "[]") ?: "[]")
            List(a.length()) { i -> a.getJSONObject(i).let { o ->
                com.julian.panicbutton.guardian.PendingNotice(
                    com.julian.panicbutton.guardian.PendingNotice.Kind.valueOf(o.getString("kind")),
                    o.getString("phone"), o.getString("body"), o.getLong("next"), o.getLong("expires"))
            } }
        }.getOrDefault(emptyList())
        set(value) {
            val a = JSONArray()
            value.forEach { a.put(JSONObject().put("kind", it.kind.name).put("phone", it.phone).put("body", it.body)
                .put("next", it.nextWall).put("expires", it.expiresWall)) }
            check(prefs.edit().putString("guardian_outbox_v1", a.toString()).commit()) { "No se pudieron guardar los avisos pendientes" }
        }

    /** v1.6.0: address written in the SMS when no position can be obtained. */
    var homeAddress: String
        get() = prefs.getString("home_address_v1", "") ?: ""
        set(value) { prefs.edit().putString("home_address_v1", value.trim().take(120)).apply() }

    /** True after the responsible contact was told that surveillance was switched off. */
    var guardianDisarmNotified: Boolean
        get() = prefs.getBoolean("guardian_disarm_notified_v1", false)
        set(value) { prefs.edit().putBoolean("guardian_disarm_notified_v1", value).apply() }

    var testLabel: Boolean
        get() = prefs.getBoolean("test_label", true)
        set(value) { prefs.edit().putBoolean("test_label", value).apply() }

    var status: String
        get() = prefs.getString("status", "Listo para simular. SMS reales desactivados.") ?: ""
        set(value) { prefs.edit().putString("status", value).apply() }

    var locationStatus: String
        get() = prefs.getString("location_status", "Sin medición. No se rastrea en reposo.") ?: ""
        set(value) { prefs.edit().putString("location_status", value).apply() }

    var preview: String
        get() = history?.getString("preview", "El SMS se mostrará al probar una alerta.") ?: "Desbloquea para ver el historial"
        set(value) { history?.edit()?.putString("preview", value)?.apply() }

    fun log(message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val lines = logs().toMutableList()
        lines.add(0, "$time  $message")
        history?.edit()?.putString("logs", JSONArray(lines.take(80)).toString())?.apply()
    }
    fun logs(): List<String> = runCatching {
        val array = JSONArray(history?.getString("logs", "[]") ?: "[]")
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())
}

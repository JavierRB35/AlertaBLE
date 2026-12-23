package com.julian.panicbutton.sms

import com.julian.panicbutton.location.GeoFix
import com.julian.panicbutton.location.LocationPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

object AlertMessage {
    private fun sourceText(source: String): String = source.trim().take(60).replace(Regex("[\\r\\n\\t]+"), " ")

    /**
     * v1.2.0: the phone may be busy calling other contacts, so the text asks to insist. The OK hint
     * is only added when SMS replies can really be read (permission + setting at alert creation).
     */
    /**
     * v1.5.2: the SMS said "call this phone" without the number. Contacts may read it on another
     * device, have it forwarded, or the calls may leave from another SIM, so the configured
     * number is written explicitly. Without one, the old wording (the sender's number) is kept.
     */
    fun callLine(callbackPhone: String): String {
        val phone = normalizePhone(callbackPhone)
        return if (phone != null) "Llama al $phone" else "Llama a este telefono"
    }

    /** Number contacts should call back: the configured call origin, else the SMS origin. */
    fun callbackPhone(callOrigin: String, smsOrigin: String): String =
        normalizePhone(callOrigin) ?: normalizePhone(smsOrigin) ?: ""

    fun initial(source: String, test: Boolean, custom: String = "", retriggered: Boolean = false, ackHint: Boolean = false,
                callbackPhone: String = ""): String {
        val title = when {
            test && retriggered -> "PRUEBA REITERADA Alerta BLE. No es emergencia."
            test -> "PRUEBA Alerta BLE. No es emergencia."
            retriggered -> "ALERTA REITERADA. Sigo necesitando ayuda."
            else -> "ALERTA. Necesito ayuda."
        }
        val origin = sourceText(source).let { if (it.isEmpty()) "" else " Origen: $it." }
        val extra = custom.trim().take(160).replace(Regex("[\\r\\n\\t]+"), " ").let { if (it.isEmpty()) "" else " $it" }
        val reply = if (ackHint) " Si vas tu, responde solo VOY." else ""
        return "$title$origin$extra Buscando ubicacion. ${callLine(callbackPhone)}; si comunica, insiste.$reply"
    }

    /** Sent to contacts that already received something when the alert is cancelled on the phone. */
    fun cancelled(test: Boolean, time: String): String =
        if (test) "PRUEBA Alerta BLE cancelada en el telefono a las $time. No era una emergencia."
        else "Alerta BLE: la alerta se ha CANCELADO en el telefono a las $time. Si tienes dudas, llama."

    /** Relayed to the other contacts when one of them answers VOY. */
    fun acknowledged(name: String, test: Boolean): String {
        val who = sourceText(name).ifEmpty { "Un contacto" }
        val title = if (test) "PRUEBA Alerta BLE." else "Alerta BLE."
        return "$title $who ha dicho que va. Ya no se haran mas llamadas; la ubicacion se seguira enviando."
    }

    /** v1.6.0: one answer to a contact whose reply was not a clear VOY. The calls go on. */
    fun replyNotUnderstood(test: Boolean): String =
        (if (test) "PRUEBA Alerta BLE. " else "") + "Seguimos avisando a los demas. Si vas tu, responde solo VOY."

    /** v1.6.0: no position could be obtained; [home] is the address written in the settings, if any. */
    fun noLocation(test: Boolean, home: String, callbackPhone: String): String {
        val title = if (test) "PRUEBA Alerta BLE. No es una emergencia." else "ALERTA. Necesito ayuda."
        val address = home.trim().take(120).replace(Regex("[\\r\\n\\t]+"), " ")
        val place = if (address.isEmpty()) "" else " Su casa esta en: $address."
        return "$title De momento el movil no sabe donde esta.$place Si lo averigua, te lo enviara. ${callLine(callbackPhone)}."
    }

    fun compose(fix: GeoFix?, nowElapsed: Long, nowWall: Long, update: Boolean, test: Boolean, source: String = "",
                callbackPhone: String = ""): String {
        val title = if (test) "PRUEBA Alerta BLE. No es una emergencia." else "ALERTA. Necesito ayuda."
        val origin = sourceText(source).let { if (it.isEmpty()) "" else " Origen: $it." }
        val header = if (update) "$title$origin Ubicacion actualizada." else "$title$origin"
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        if (fix == null || !LocationPolicy.valid(fix, nowElapsed, 0)) {
            return "$header Sin ubicacion reciente disponible. ${callLine(callbackPhone)}. ${time.format(Date(nowWall))}"
        }
        val coordinates = String.format(Locale.US, "%.6f,%.6f", fix.latitude, fix.longitude)
        val accuracy = ceil(fix.accuracyM.toDouble()).toInt()
        val age = (nowElapsed - fix.elapsedMs) / 1_000
        return "$header\nhttps://maps.google.com/?q=$coordinates\n" +
            "Radio estimado ${accuracy} m (68%, no garantia). Edad ${age}s. " +
            "Medicion ${time.format(Date(fix.measuredAtMs))}. ${callLine(callbackPhone)}."
    }

    fun normalizePhone(raw: String): String? {
        val clean = raw.replace(Regex("[\\s()\\-]"), "")
        if (!Regex("\\+?[0-9]{7,15}").matches(clean)) return null
        if (clean.trimStart('+').all { it == '0' }) return null
        if (clean in setOf("600000001", "600000002", "+34600000001", "+34600000002")) return null
        return clean
    }
}

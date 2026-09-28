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

    fun initial(source: String, test: Boolean, custom: String = "", retriggered: Boolean = false): String {
        val title = when {
            test && retriggered -> "PRUEBA REITERADA Alerta BLE. No es emergencia."
            test -> "PRUEBA Alerta BLE. No es emergencia."
            retriggered -> "ALERTA REITERADA. Sigo necesitando ayuda."
            else -> "ALERTA. Necesito ayuda."
        }
        val origin = sourceText(source).let { if (it.isEmpty()) "" else " Origen: $it." }
        val extra = custom.trim().take(160).replace(Regex("[\\r\\n\\t]+"), " ").let { if (it.isEmpty()) "" else " $it" }
        return "$title$origin$extra Buscando ubicacion. Llama a este telefono."
    }

    fun compose(fix: GeoFix?, nowElapsed: Long, nowWall: Long, update: Boolean, test: Boolean, source: String = ""): String {
        val title = if (test) "PRUEBA Alerta BLE. No es una emergencia." else "ALERTA. Necesito ayuda."
        val origin = sourceText(source).let { if (it.isEmpty()) "" else " Origen: $it." }
        val header = if (update) "$title$origin Ubicacion actualizada." else "$title$origin"
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        if (fix == null || !LocationPolicy.valid(fix, nowElapsed, 0)) {
            return "$header Sin ubicacion reciente disponible. Llama a este telefono. ${time.format(Date(nowWall))}"
        }
        val coordinates = String.format(Locale.US, "%.6f,%.6f", fix.latitude, fix.longitude)
        val accuracy = ceil(fix.accuracyM.toDouble()).toInt()
        val age = (nowElapsed - fix.elapsedMs) / 1_000
        return "$header\nhttps://maps.google.com/?q=$coordinates\n" +
            "Radio estimado ${accuracy} m (68%, no garantia). Edad ${age}s. " +
            "Medicion ${time.format(Date(fix.measuredAtMs))}. Llama a este telefono."
    }

    fun normalizePhone(raw: String): String? {
        val clean = raw.replace(Regex("[\\s()\\-]"), "")
        if (!Regex("\\+?[0-9]{7,15}").matches(clean)) return null
        if (clean.trimStart('+').all { it == '0' }) return null
        if (clean in setOf("600000001", "600000002", "+34600000001", "+34600000002")) return null
        return clean
    }
}

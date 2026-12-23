package com.julian.panicbutton.guardian

import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class StatusMessagesTest {
    private val madrid = TimeZone.getTimeZone("Europe/Madrid")
    private fun at(s: String) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = madrid }.parse(s)!!.time
    private fun facts(vararg k: ProblemKind, battery: Int? = 85, phone: Int? = 70) =
        StatusFacts("Carmen", k.toSet(), listOf(ButtonBattery("Colgante", battery)), phone)

    @Test fun everyTechnicalProblemHasItsPlainKind() {
        val expected = mapOf(
            "faltan permisos Bluetooth" to ProblemKind.LISTENING,
            "Bluetooth apagado o no comprobable" to ProblemKind.BLUETOOTH,
            "las dos rutas de escucha BLE están detenidas" to ProblemKind.LISTENING,
            "la vigilancia real no tiene consentimiento activo" to ProblemKind.PERMISSION,
            "falta permiso para SMS" to ProblemKind.PERMISSION,
            "falta ubicación precisa" to ProblemKind.LOCATION,
            "ubicación del teléfono desactivada" to ProblemKind.LOCATION,
            "no hay destinatarios válidos y activos" to ProblemKind.CONTACTS,
            "notificaciones bloqueadas por Android" to ProblemKind.NOTICES,
            "estado permanente de vigilancia bloqueado" to ProblemKind.NOTICES,
            "avisos de problemas críticos bloqueados" to ProblemKind.NOTICES,
            "no hay ningún botón autorizado y activo" to ProblemKind.BUTTON_SETUP,
            "Colgante no ha sido detectado desde que se inició la vigilancia" to ProblemKind.BUTTON_MISSING,
            "SIM de mamá no detectado desde hace 7 min" to ProblemKind.SIGNAL, // A button named like that is a known limit.
            "Colgante no detectado desde hace 7 min" to ProblemKind.BUTTON_MISSING,
            "batería crítica de Colgante (8%)" to ProblemKind.BUTTON_BATTERY,
            "batería crítica del móvil al 12%" to ProblemKind.PHONE_BATTERY,
            "SIM no preparada (PIN pendiente)" to ProblemKind.SIGNAL,
            "sin servicio móvil normal" to ProblemKind.SIGNAL,
            "algo nuevo" to ProblemKind.OTHER)
        expected.forEach { (text, kind) -> assertEquals(text, kind, PlainStatus.kindOf(text)) }
        assertTrue(PlainStatus.kinds("".split("|")).isEmpty())
    }

    @Test fun oneCauseIsToldAsOneProblem() {
        val off = listOf("Bluetooth apagado o no comprobable", "las dos rutas de escucha BLE están detenidas", "Colgante no detectado desde hace 7 min")
        assertEquals(setOf(ProblemKind.BLUETOOTH), PlainStatus.kinds(off))
        assertEquals(setOf(ProblemKind.LISTENING), PlainStatus.kinds(off.drop(1)))
        assertEquals(setOf(ProblemKind.BUTTON_MISSING, ProblemKind.PHONE_BATTERY), PlainStatus.kinds(listOf(off[2], "batería crítica del móvil al 9%")))
    }

    @Test fun allIsWellSaysTheBatteryOfTheButton() {
        assertEquals("Hola. El boton de Carmen funciona bien. Pila del boton: 85%. Bateria del movil: 70%.", PlainStatus.status(facts()))
        assertTrue(PlainStatus.status(facts(battery = 15)).contains("15%, queda poca. Hay que cambiarla pronto."))
        assertTrue(PlainStatus.status(facts(battery = null)).contains("Pila del boton: sin dato ahora."))
        val two = facts().copy(buttons = listOf(ButtonBattery("Salon", 50), ButtonBattery("Colgante", 90)))
        assertTrue(PlainStatus.status(two).contains("Pila de Salon: 50%. Pila de Colgante: 90%."))
    }

    @Test fun problemsAreExplainedWithoutTechnicalWords() {
        val technical = Regex("BLE\\b(?<!AlertaBLE)|PendingIntent|beacon|heartbeat|SDK|canal|optimiz", RegexOption.IGNORE_CASE)
        ProblemKind.values().forEach { k ->
            for (text in listOf(PlainStatus.problem(facts(k)), PlainStatus.status(facts(k)), PlainStatus.reminder(facts(k)))) {
                assertFalse(text, technical.containsMatchIn(text.replace("AlertaBLE", "")))
                assertTrue(text, text.all { it.code < 128 }) // Accents would double the price of the SMS.
                assertTrue("${text.length} $text", text.length <= 306)
                assertEquals(text, k.blocks, text.contains("NO puede pedir ayuda"))
                assertFalse(text, text.contains("funciona bien"))
            }
        }
        val low = PlainStatus.status(facts(ProblemKind.BUTTON_BATTERY, battery = 8))
        assertTrue(low.contains("(8%)")); assertFalse(low.contains("Pila del boton: 8%"))
    }

    @Test fun introExplainsWhatAMissingMessageMeans() {
        val weekly = PlainStatus.intro("Carmen", StatusPlan(StatusFrequency.WEEKLY, Calendar.WEDNESDAY, 9, 5))
        assertTrue(weekly, weekly.startsWith("Hola. Cada miercoles sobre las 9:05"))
        assertTrue(weekly.contains("Si algun dia no te llega, llama a Carmen"))
        assertTrue(PlainStatus.intro("", StatusPlan(StatusFrequency.DAILY)).contains("llama por telefono"))
    }

    @Test fun dailyAndWeeklyDates() {
        val daily = StatusPlan(StatusFrequency.DAILY, hour = 10)
        assertEquals(at("2026-12-23 10:00"), daily.nextAfter(at("2026-12-23 09:59"), madrid))
        assertEquals(at("2026-12-24 10:00"), daily.nextAfter(at("2026-12-23 10:00"), madrid))
        val monday = StatusPlan(StatusFrequency.WEEKLY, Calendar.MONDAY, 10)
        assertEquals(at("2026-12-28 10:00"), monday.nextAfter(at("2026-12-23 12:00"), madrid))
        assertEquals(at("2027-01-04 10:00"), monday.nextAfter(at("2026-12-28 10:00"), madrid))
        // Daylight saving starts on 2027-03-28: still 10:00 on the clock.
        assertEquals(at("2027-03-28 10:00"), daily.nextAfter(at("2027-03-27 10:00"), madrid))
        assertEquals(-1L, StatusPlan().nextAfter(at("2026-12-23 09:59"), madrid))
    }

    @Test fun lateMessagesWaitForTheMorning() {
        val p = StatusPlan(StatusFrequency.DAILY, hour = 21)
        val next = at("2026-12-23 21:00")
        assertFalse(p.due(next, next - 1, madrid)); assertTrue(p.due(next, at("2026-12-23 22:30"), madrid))
        assertFalse(p.due(next, at("2026-12-24 03:00"), madrid)); assertTrue(p.due(next, at("2026-12-24 09:00"), madrid))
        assertFalse(StatusPlan().due(next, next, madrid))
        assertTrue(p.stale(-1L, next)); assertTrue(p.stale(next + 9L * 86_400_000, next)); assertFalse(p.stale(next, next - 1))
    }

    @Test fun outboxRetriesEachContactOnItsOwn() {
        val now = 1_800_000_000_000L
        var box = GuardianOutbox.add(emptyList(), PendingNotice.Kind.HEALTH, listOf("A", "B"), "x", now)
        box = GuardianOutbox.flush(box, now) { it.phone == "A" }
        assertEquals(listOf("B"), box.map { it.phone })
        assertEquals(box, GuardianOutbox.flush(box, now + 1_000) { fail("too soon"); true })
        // B never heard about the problem, so only A is told that it is fixed.
        assertEquals(listOf("A"), GuardianOutbox.resolved(box, listOf("A", "B"), "ok", now).map { it.phone })
        assertTrue(GuardianOutbox.flush(box, now + GuardianOutbox.EXPIRES_MS) { fail("expired"); true }.isEmpty())
        assertTrue(GuardianOutbox.flush(box, now + GuardianOutbox.RETRY_MS) { true }.isEmpty())
    }
}

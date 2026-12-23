package com.julian.panicbutton.alert

import org.junit.Assert.*
import org.junit.Test

class AcknowledgementPolicyTest {
    @Test fun okRepliesInTheUsualWaysAreAccepted() {
        for (body in listOf("VOY", "Voy", "¡Voy!", "OK", "ok", "Ok.", " OK, voy", "Okey", "Vale", "vale voy", "¡OK!", "\"ok\"", "Voy\n", "OK \uD83D\uDC4D"))
            assertTrue(body, AcknowledgementPolicy.isAcknowledgement(body))
    }

    @Test fun anythingThatIsNotAClearOkKeepsTheCascade() {
        for (body in listOf(null, "", "No ok", "No puedo", "Okupado", "Valencia", "Llamame", "¿Qué pasa?", "kok", "Vale, no puedo ir", "Ok, ¿quién eres?", "ok?", "No voy", "Voy mañana", "okay ya salgo", "..."))
            assertFalse(body ?: "null", AcknowledgementPolicy.isAcknowledgement(body))
        assertFalse(AcknowledgementPolicy.isAcknowledgement("OK " + "x".repeat(200)))
    }

    @Test fun sameNumberWithOrWithoutCountryPrefix() {
        assertTrue(AcknowledgementPolicy.samePhone("+34612345678", "612345678"))
        assertTrue(AcknowledgementPolicy.samePhone("0034 612 345 678", "+34612345678"))
        assertFalse(AcknowledgementPolicy.samePhone("+34612345678", "+34612345679"))
        assertFalse(AcknowledgementPolicy.samePhone("", "612345678"))
        assertFalse(AcknowledgementPolicy.samePhone("12345", "12345"))
        assertFalse(AcknowledgementPolicy.samePhone("Movistar", "612345678"))
    }

    @Test fun onlyAContactOfTheAlertMatches() {
        val contacts = listOf("Ana" to "+34611111111", "Luis" to "+34622222222")
        assertEquals("Luis", AcknowledgementPolicy.matchContact("622222222", contacts) { it.second }?.first)
        assertNull(AcknowledgementPolicy.matchContact("+34633333333", contacts) { it.second })
    }
}

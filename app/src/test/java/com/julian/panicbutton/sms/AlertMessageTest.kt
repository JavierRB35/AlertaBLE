package com.julian.panicbutton.sms

import com.julian.panicbutton.location.GeoFix
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class AlertMessageTest {
    private val fix = GeoFix(39.469907, -0.376288, 7.2f, 1_800_000_000_000, 1000, "gps")

    @Test fun mapsLinkUsesDecimalDotsEvenInSpanishLocale() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("es-ES"))
            val text = AlertMessage.compose(fix, 2000, fix.measuredAtMs, false, true,"Botón Papá")
            assertTrue(text.contains("?q=39.469907,-0.376288")); assertTrue(text.contains("Radio estimado 8 m (68%, no garantia)")); assertTrue(text.contains("PRUEBA")); assertTrue(text.contains("Botón Papá"))
        } finally { Locale.setDefault(old) }
    }
    @Test fun staleFixIsNotPutInMessage() {
        val text = AlertMessage.compose(fix, 50_000, fix.measuredAtMs, false, false,"Mamá")
        assertFalse(text.contains("maps.google")); assertTrue(text.contains("Sin ubicacion reciente"))
    }
    @Test fun explicitUpdateAndLiveLabel() {
        val text = AlertMessage.compose(fix, 2000, fix.measuredAtMs, true, false,"Papá")
        assertTrue(text.startsWith("ALERTA. Necesito ayuda.")); assertTrue(text.contains("actualizada")); assertTrue(text.contains("UTC")); assertFalse(text.contains("PRUEBA"))
    }
    @Test fun missingFixNeverBecomesZeroZeroLink() {
        assertFalse(AlertMessage.compose(null, 2000, fix.measuredAtMs, false, true,"Prueba").contains("?q="))
    }
    @Test fun numbersAreValidatedWithoutTryingToClassifyMobileOrFixed() {
        for (bad in listOf("112", "911", "*123#", "600000001", "+34600000002", "tel:1234567", "000000000", "1234567;890")) assertNull(AlertMessage.normalizePhone(bad))
        assertEquals("+34612345678", AlertMessage.normalizePhone("+34 612 345 678"))
        assertEquals("+34961234567", AlertMessage.normalizePhone("+34 961 234 567"))
    }
    @Test fun firstAlertHasNoReplyCodeAndNamesTheSource() {
        val body=AlertMessage.initial("Botón Mamá",true)
        assertTrue(body.contains("Botón Mamá")); assertTrue(body.contains("Llama a este telefono"))
        assertFalse(body.contains("LLAMAME")); assertFalse(body.contains("OK ")); assertFalse(body.contains("Ref "))
    }
    @Test fun firstAlertAsksToInsistWhenBusy() {
        assertTrue(AlertMessage.initial("Botón",false).contains("si comunica, insiste"))
    }
    @Test fun okHintOnlyWhenRepliesCanBeRead() {
        assertTrue(AlertMessage.initial("Botón",false,ackHint=true).contains("responde solo VOY"))
        assertFalse(AlertMessage.initial("Botón",false,ackHint=false).contains("VOY"))
        assertTrue(AlertMessage.initial("Botón",false,retriggered=true,ackHint=true).startsWith("ALERTA REITERADA"))
    }
    @Test fun alertSmsWritesTheNumberToCallBack() {
        val first=AlertMessage.initial("Botón",false,callbackPhone="+34 612 345 678")
        assertTrue(first.contains("Llama al +34612345678; si comunica, insiste."))
        assertFalse(first.contains("este telefono"))
        val noFix=AlertMessage.compose(null,2000,1_000L,false,false,"Botón",callbackPhone="+34612345678")
        assertTrue(noFix.contains("Llama al +34612345678."))
        val withFix=AlertMessage.compose(fix,2000,fix.measuredAtMs,true,false,"Botón",callbackPhone="+34612345678")
        assertTrue(withFix.endsWith("Llama al +34612345678."))
    }
    @Test fun withoutAValidNumberTheOldWordingIsKept() {
        assertTrue(AlertMessage.initial("Botón",false).contains("Llama a este telefono; si comunica, insiste."))
        assertTrue(AlertMessage.initial("Botón",false,callbackPhone="112").contains("Llama a este telefono"))
        assertTrue(AlertMessage.compose(null,2000,1_000L,false,false).contains("Llama a este telefono."))
    }
    @Test fun callbackNumberPrefersTheCallOrigin() {
        assertEquals("+34611111111", AlertMessage.callbackPhone("+34 611 111 111","+34622222222"))
        assertEquals("+34622222222", AlertMessage.callbackPhone("","+34 622 222 222"))
        assertEquals("", AlertMessage.callbackPhone("","abc"))
    }
    @Test fun cancellationAndAcknowledgementNotices() {
        assertTrue(AlertMessage.cancelled(false,"21:05").contains("CANCELADO"))
        assertTrue(AlertMessage.cancelled(true,"21:05").startsWith("PRUEBA"))
        val ack=AlertMessage.acknowledged("Ana\nLópez",false)
        assertTrue(ack.contains("Ana López ha dicho que va")); assertFalse(ack.contains("\n"))
        assertTrue(AlertMessage.acknowledged("",true).startsWith("PRUEBA"))
    }

    @Test fun noLocationSaysTheHomeAddressOnlyWhenWritten() {
        val home=AlertMessage.noLocation(false,"Calle Mayor 3\nMadrid","612345678")
        assertTrue(home.startsWith("ALERTA.")); assertTrue(home.contains("Su casa esta en: Calle Mayor 3 Madrid.")); assertTrue(home.contains("Llama al 612345678"))
        assertFalse(AlertMessage.noLocation(false,"","612345678").contains("casa"))
        assertTrue(AlertMessage.noLocation(true,"","").startsWith("PRUEBA"))
        assertTrue(AlertMessage.replyNotUnderstood(true).startsWith("PRUEBA"))
    }
}

package com.julian.panicbutton.alert

import org.junit.Assert.*
import org.junit.Test

class PhoneMatchTest {
    @Test fun sameNumberInAnyFormat() {
        assertTrue(PhoneMatch.samePhone("+34612345678", "612345678"))
        assertTrue(PhoneMatch.samePhone("0034 612 345 678", "+34612345678"))
        assertFalse(PhoneMatch.samePhone("+34612345678", "+34612345679"))
        assertFalse(PhoneMatch.samePhone("", "612345678"))
        assertFalse(PhoneMatch.samePhone("12345", "12345"))
    }
}

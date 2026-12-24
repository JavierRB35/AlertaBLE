package com.julian.panicbutton.alert

object PhoneMatch {
    private fun digits(phone: String): String = phone.filter { it.isDigit() }

    /**
     * The same number may be written +34..., 0034... or without prefix. Compare the last nine
     * digits when both sides have them (Spanish numbering); otherwise require an exact digit match.
     */
    fun samePhone(a: String, b: String): Boolean {
        val x = digits(a)
        val y = digits(b)
        if (x.length < 7 || y.length < 7) return false
        return if (x.length >= 9 && y.length >= 9) x.takeLast(9) == y.takeLast(9) else x == y
    }
}

package com.julian.panicbutton.alert

/**
 * v1.2.0: pure rules for the reply of an emergency contact who is going to help.
 *
 * v1.6.0: the WHOLE message must be VOY, OK or VALE (or a mix such as "Ok, voy"). Before, any text
 * starting with OK/VALE stopped the calls, even "Vale, no puedo ir". Anything else keeps the safe
 * default: keep calling everybody. A voicemail can never produce this signal.
 */
object AcknowledgementPolicy {
    private val accepted = setOf("voy", "ok", "okay", "okey", "vale")
    private val separators = Regex("[^\\p{L}\\p{N}?¿]+")

    /** A question mark or any other word means the contact has not clearly said they are going. */
    fun isAcknowledgement(body: String?): Boolean {
        val words = body?.lowercase(java.util.Locale.ROOT)?.split(separators)?.filter { it.isNotEmpty() } ?: return false
        return words.size in 1..3 && words.all { it in accepted }
    }

    fun digits(phone: String): String = phone.filter { it.isDigit() }

    /**
     * Operators deliver the sender as +34..., 0034... or a national number. Compare the last nine
     * digits when both sides have them (Spanish numbering); otherwise require an exact digit match.
     */
    fun samePhone(a: String, b: String): Boolean {
        val x = digits(a)
        val y = digits(b)
        if (x.length < 7 || y.length < 7) return false
        return if (x.length >= 9 && y.length >= 9) x.takeLast(9) == y.takeLast(9) else x == y
    }

    fun <T> matchContact(sender: String, contacts: List<T>, phone: (T) -> String): T? =
        contacts.firstOrNull { samePhone(sender, phone(it)) }
}

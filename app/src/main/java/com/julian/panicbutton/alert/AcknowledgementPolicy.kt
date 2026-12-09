package com.julian.panicbutton.alert

/**
 * v1.2.0: pure rules for the "OK, me encargo" reply from an emergency contact.
 *
 * A voicemail can never produce this signal: only a contact of the active alert who actively
 * sends an SMS starting with OK/VALE is accepted. Anything else is ignored, so the safe default
 * (keep calling everybody) is preserved whenever the reply is ambiguous.
 */
object AcknowledgementPolicy {
    private val reply = Regex("^[\\s\"'¡!¿?.,:;*-]*(ok|okay|okey|vale)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

    /** Longer texts are conversations, not acknowledgements; never stop calls because of them. */
    const val MAX_REPLY_LENGTH = 160

    fun isAcknowledgement(body: String?): Boolean =
        body != null && body.length <= MAX_REPLY_LENGTH && reply.containsMatchIn(body)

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

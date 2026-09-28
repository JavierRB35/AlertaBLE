package com.julian.panicbutton.ble

/**
 * Vendor-neutral gesture codes used by the emergency engine.
 * Numeric values intentionally preserve the historic BTHome values so existing preferences remain compatible.
 */
object PanicGesture {
    const val EVENT_NONE = 0x00
    const val EVENT_PRESS = 0x01
    const val EVENT_DOUBLE_PRESS = 0x02
    const val EVENT_TRIPLE_PRESS = 0x03
    const val EVENT_LONG_PRESS = 0x04
    const val EVENT_LONG_DOUBLE_PRESS = 0x05
    const val EVENT_LONG_TRIPLE_PRESS = 0x06
    const val EVENT_HOLD = 0x80

    val SUPPORTED_EVENT_CODES = setOf(
        EVENT_PRESS, EVENT_DOUBLE_PRESS, EVENT_TRIPLE_PRESS,
        EVENT_LONG_PRESS, EVENT_LONG_DOUBLE_PRESS, EVENT_LONG_TRIPLE_PRESS, EVENT_HOLD
    )

    fun eventName(code: Int): String = when (code) {
        EVENT_NONE -> "sin pulsación"
        EVENT_PRESS -> "1 pulsación corta"
        EVENT_DOUBLE_PRESS -> "2 pulsaciones cortas"
        EVENT_TRIPLE_PRESS -> "3 pulsaciones cortas"
        EVENT_LONG_PRESS -> "1 pulsación larga"
        EVENT_LONG_DOUBLE_PRESS -> "2 pulsaciones largas"
        EVENT_LONG_TRIPLE_PRESS -> "3 pulsaciones largas"
        EVENT_HOLD -> "mantener pulsado"
        else -> "evento 0x${code.toString(16).uppercase()}"
    }
}


package com.julian.panicbutton.alert

class SmsJob(
    val id: String, val name: String, val phone: String, val body: String,
    var state: String = "QUEUED", var attempts: Int = 0, var dueAge: Long = 0,
    var submittedAge: Long = 0, var parts: Int = 0,
    var sent: MutableMap<Int, Int> = mutableMapOf(), var delivered: MutableSet<Int> = mutableSetOf(),
    var detail: String = "Pendiente de envío", var retryable: Boolean = false,
    var waitForCallEnd: Boolean = false, var unknownRetries: Int = 0,
    var waitingForService: Boolean = false,
    /** True only after TelephonyManager itself has observed the selected SIM without normal service. */
    var serviceLossObserved: Boolean = false,
    /** True for location messages that may still be sent/retried during the follow-up phase. */
    val trackingOnly: Boolean = false
)

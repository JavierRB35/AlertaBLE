package com.julian.panicbutton.alert

object AlertModePolicy {
    enum class Transition { REUSE, CLOSE_TEST_AND_CREATE_REAL, REJECT_TEST }

    fun transition(existingTest:Boolean, requestedTest:Boolean):Transition = when {
        existingTest==requestedTest -> Transition.REUSE
        existingTest && !requestedTest -> Transition.CLOSE_TEST_AND_CREATE_REAL
        else -> Transition.REJECT_TEST
    }
}

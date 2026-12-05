package com.meow.straynet.crypto

import com.meow.straynet.protocol.StatusCode

/**
 * Silent duress PIN (spec section 4.4): entering the digit-reversal of the real PIN
 * sends a hidden SOS while showing the exact same "safe" confirmation on screen.
 */
object DuressPin {

    sealed interface Outcome {
        /** User typed the real PIN: send a genuine BEZPIECZNY. */
        data object Genuine : Outcome
        /** User typed the reversed PIN under duress: send a hidden SOS instead. */
        data object Duress : Outcome
        /** Neither the real PIN nor its reversal: reject, do not send anything. */
        data object Rejected : Outcome
    }

    fun reverseOf(pin: String): String = pin.reversed()

    fun evaluate(enteredPin: String, configuredPin: String): Outcome = when {
        enteredPin == configuredPin -> Outcome.Genuine
        enteredPin == reverseOf(configuredPin) && enteredPin != configuredPin -> Outcome.Duress
        else -> Outcome.Rejected
    }

    /**
     * Status/flags that should actually be transmitted for a given outcome, while the
     * UI always shows the identical "Wysłano: JESTEM BEZPIECZNY" confirmation.
     */
    fun resolveTransmission(outcome: Outcome): Pair<StatusCode, Boolean>? = when (outcome) {
        Outcome.Genuine -> StatusCode.BEZPIECZNY to false
        Outcome.Duress -> StatusCode.SOS_UWIEZIONY to true
        Outcome.Rejected -> null
    }
}

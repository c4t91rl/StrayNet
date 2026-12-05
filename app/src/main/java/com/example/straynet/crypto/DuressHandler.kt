package com.example.straynet.crypto

import com.example.straynet.model.StatusCode

object DuressHandler {

    fun getDuressPin(pin: String): String {
        return pin.reversed()
    }

    enum class PinValidationResult {
        NORMAL,
        DURESS,
        INVALID
    }

    fun validatePin(inputPin: String, masterPin: String): PinValidationResult {
        if (inputPin == masterPin) return PinValidationResult.NORMAL
        if (inputPin == getDuressPin(masterPin) && masterPin.length >= 4 && inputPin != masterPin) {
            return PinValidationResult.DURESS
        }
        return PinValidationResult.INVALID
    }

    data class StatusTransmissionParams(
        val statusCode: StatusCode,
        val critSos: Boolean,
        val uiSuccessMessage: String
    )

    fun resolveStatusForPinResult(
        requestedStatus: StatusCode,
        pinResult: PinValidationResult
    ): StatusTransmissionParams {
        return when (pinResult) {
            PinValidationResult.NORMAL -> {
                StatusTransmissionParams(
                    statusCode = requestedStatus,
                    critSos = (requestedStatus == StatusCode.SOS_UWIEZIONY || requestedStatus == StatusCode.SOS_RANNY),
                    uiSuccessMessage = "Wysłano: ${requestedStatus.labelPl}"
                )
            }
            PinValidationResult.DURESS -> {
                // Secret Duress Alarm: Display identical normal UI success message, but transmit SOS_UWIEZIONY with CRIT_SOS=1
                StatusTransmissionParams(
                    statusCode = StatusCode.SOS_UWIEZIONY,
                    critSos = true,
                    uiSuccessMessage = "Wysłano: ${StatusCode.BEZPIECZNY.labelPl}"
                )
            }
            PinValidationResult.INVALID -> {
                StatusTransmissionParams(
                    statusCode = requestedStatus,
                    critSos = false,
                    uiSuccessMessage = "Błąd: Nieprawidłowy PIN"
                )
            }
        }
    }
}

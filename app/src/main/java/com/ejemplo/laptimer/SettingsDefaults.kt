package com.ejemplo.laptimer

import com.ejemplo.laptimer.util.ValidationUtils

internal data class SettingsValidation(
    val normalizedTeamName: String,
    val normalizedPin: String,
    val teamNameError: String?,
    val pinError: String?
) {
    val isValid: Boolean
        get() = teamNameError == null && pinError == null

    val errorMessage: String
        get() = listOfNotNull(teamNameError, pinError).joinToString(" | ")
}

internal object SettingsDefaults {
    fun normalizeInterval(interval: Int): Int = interval.coerceAtLeast(1)

    fun validate(teamName: String, pin: String): SettingsValidation {
        val normalizedTeamName = teamName.trim()
        val normalizedPin = pin.trim()
        val identifierResult = ValidationUtils.validateIdentifier(normalizedTeamName)
        val pinResult = ValidationUtils.validatePin(normalizedPin)

        return SettingsValidation(
            normalizedTeamName = normalizedTeamName,
            normalizedPin = normalizedPin,
            teamNameError = identifierResult.exceptionOrNull()?.message
                ?: if (identifierResult.isFailure) "Invalid identifier" else null,
            pinError = pinResult.exceptionOrNull()?.message
                ?: if (pinResult.isFailure) "Invalid PIN" else null
        )
    }
}
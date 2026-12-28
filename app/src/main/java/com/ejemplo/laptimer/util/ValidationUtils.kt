package com.ejemplo.laptimer.util

object ValidationUtils {

    private val identifierPattern = Regex("^[a-zA-Z0-9 ]{6,15}$")
    private val pinPattern = Regex("^[0-9]{4,6}$")

    fun validateIdentifier(identifier: String): Result<Unit> {
        val trimmed = identifier.trim()
        return when {
            trimmed.length !in 6..15 ->
                Result.failure(IllegalArgumentException("Identifier must be between 6 and 15 characters long."))
            !identifierPattern.matches(trimmed) ->
                Result.failure(IllegalArgumentException("Identifier may only contain letters, numbers and spaces (no symbols)."))
            else -> Result.success(Unit)
        }
    }

    fun validatePin(pin: String): Result<Unit> {
        val trimmed = pin.trim()
        return when {
            !pinPattern.matches(trimmed) ->
                Result.failure(IllegalArgumentException("PIN must be numeric only and between 4 and 6 digits long."))
            else -> Result.success(Unit)
        }
    }

    fun isValidIdentifier(identifier: String): Boolean = validateIdentifier(identifier).isSuccess
    fun isValidPin(pin: String): Boolean = validatePin(pin).isSuccess
}

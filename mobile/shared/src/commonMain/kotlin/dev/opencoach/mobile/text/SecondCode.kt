package dev.opencoach.mobile.text

/**
 * ADR 0049 section 3.3 and 3.6 (#47): what a person types as a code and what is sent. One place for the login step, the three "password again" forms
 * and Tweede stap. A code lives in the memory of the screen that asked for it: never logged, never stored, cleared after every attempt.
 */
object SecondCode {
    /** The alphabet of a recovery code (the ADR's 32 characters: no I, L, O, U). */
    const val RECOVERY_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    /** A code of the phone is six digits; a recovery code is 16 characters of [RECOVERY_ALPHABET]. */
    private const val PHONE_LENGTH = 6
    private const val RECOVERY_LENGTH = 16

    /**
     * What is sent: spaces and dashes (the way the codes are shown) are dropped and letters go to capitals; a 16-character code reads the look-alikes
     * the alphabet does not have the way a person means them (O as 0, I and L as 1). Six characters are left as typed (digits only).
     */
    fun normalize(raw: String): String {
        val kept = raw.filter { !it.isWhitespace() && it != '-' && it != '\u2010' && it != '\u2011' && it != '\u2212' }.uppercase()
        return if (kept.length == RECOVERY_LENGTH) kept.map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }.joinToString("") else kept
    }

    /** Nothing typed that is worth sending: the form says `second.empty` and sends nothing. */
    fun isEmpty(raw: String): Boolean = normalize(raw).isEmpty()

    /** The only two shapes the server can accept; anything else is sent anyway (the server counts and says wrong), but a form may check it first. */
    fun looksValid(raw: String): Boolean {
        val c = normalize(raw)
        return (c.length == PHONE_LENGTH && c.all { it in '0'..'9' }) || (c.length == RECOVERY_LENGTH && c.all { it in RECOVERY_ALPHABET })
    }
}

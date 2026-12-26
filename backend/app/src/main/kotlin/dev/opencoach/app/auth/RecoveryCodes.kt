package dev.opencoach.app.auth

import java.security.MessageDigest
import java.security.SecureRandom

/** What a person typed in the one field of the second step (ADR 0049 section 3.1). */
sealed interface SecondFactorInput {
    /** Six digits: a code of the phone. */
    data class AppCode(val digits: String) : SecondFactorInput {
        override fun toString() = "AppCode(redacted)"
    }

    /** Sixteen characters of the recovery alphabet, spelled the one way they are stored under ([RecoveryCodes.hash]). */
    data class Recovery(val normalized: String) : SecondFactorInput {
        override fun toString() = "Recovery(redacted)"
    }

    /** Anything else. */
    data object Wrong : SecondFactorInput

    companion object {
        /** Spaces and dashes are ignored; six digits = a code, 16 characters of the alphabet (`O` read as `0`, `I` and `L` as `1`, any case) = a recovery code. */
        fun of(typed: String?): SecondFactorInput {
            val bare = typed?.filterNot { it == ' ' || it == '-' }.orEmpty()
            if (bare.length == Totp.DIGITS && bare.all { it in '0'..'9' }) return AppCode(bare)
            if (bare.length == RecoveryCodes.LENGTH) {
                val spelled = RecoveryCodes.spell(bare)
                if (spelled.all { it in RecoveryCodes.ALPHABET }) return Recovery(spelled)
            }
            return Wrong
        }
    }
}

/** ADR 0049 section 3.1: ten recovery codes of 16 characters (80 random bits), shown `XXXX-XXXX-XXXX-XXXX`, stored as SHA-256 hex. */
object RecoveryCodes {
    const val COUNT = 10
    const val LENGTH = 16
    const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val random = SecureRandom()

    /** [COUNT] new codes in their shown form. */
    fun generate(): List<String> = List(COUNT) {
        val plain = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })
        plain.chunked(4).joinToString("-")
    }

    /** Upper case, `O` as `0`, `I` and `L` as `1`. */
    fun spell(bare: String): String = bare.uppercase().map { if (it == 'O') '0' else if (it == 'I' || it == 'L') '1' else it }.joinToString("")

    fun hash(normalized: String): String =
        MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.US_ASCII)).joinToString("") { "%02x".format(it) }

    /** The stored form of a code as it was shown (dashes and all). */
    fun hashOfShown(shown: String): String = hash(shown.replace("-", ""))
}

package dev.opencoach.app.config

import dev.opencoach.app.auth.SealedValue
import dev.opencoach.app.auth.SecondFactorVault
import dev.opencoach.app.integrations.SealedSecret
import dev.opencoach.app.integrations.SecretsKeyProvider
import dev.opencoach.app.integrations.SecretsState

/** The vault of the second step on the server's secrets key (ADR 0049 section 3.1): `SecretCipher`, ref `second-factor`, the user id in the authenticated data. */
class SecretsSecondFactorVault(private val secrets: SecretsKeyProvider) : SecondFactorVault {

    override fun seal(plain: String, userId: Long): SealedValue? {
        val cipher = (secrets.state() as? SecretsState.Ready)?.cipher ?: return null
        val sealed = cipher.seal(plain, userId, REF)
        return SealedValue(sealed.nonce, sealed.ciphertext)
    }

    override fun open(sealed: SealedValue, userId: Long): String? {
        val cipher = (secrets.state() as? SecretsState.Ready)?.cipher ?: return null
        return cipher.open(SealedSecret(sealed.nonce, sealed.ciphertext), userId, REF)
    }

    private companion object {
        const val REF = "second-factor"
    }
}

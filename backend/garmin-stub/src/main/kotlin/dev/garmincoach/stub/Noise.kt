package dev.garmincoach.stub

import java.time.LocalDate

/**
 * Deterministic noise in [0, 1): a pure function of the seed, a day, a key and a salt. There is no mutable generator
 * state, so any day can be generated on its own, in any order, and always looks the same.
 */
internal class Noise(private val seed: Long) {
    fun unit(date: LocalDate, key: String, salt: Long = 0): Double = unit(date.toEpochDay(), key, salt)

    fun unit(day: Long, key: String, salt: Long = 0): Double {
        // SplitMix64 finalizer over a mix of the inputs.
        var z = seed + day * GOLDEN + key.hashCode() * MIX_1 + salt * MIX_2
        z = (z xor (z ushr 30)) * MIX_1
        z = (z xor (z ushr 27)) * MIX_2
        z = z xor (z ushr 31)
        return (z ushr 11) * (1.0 / (1L shl 53))
    }

    /** Noise in [-1, 1). */
    fun signed(date: LocalDate, key: String, salt: Long = 0): Double = 2 * unit(date, key, salt) - 1

    fun signed(day: Long, key: String, salt: Long = 0): Double = 2 * unit(day, key, salt) - 1

    private companion object {
        val GOLDEN = 0x9E3779B97F4A7C15uL.toLong()
        val MIX_1 = 0xBF58476D1CE4E5B9uL.toLong()
        val MIX_2 = 0x94D049BB133111EBuL.toLong()
    }
}

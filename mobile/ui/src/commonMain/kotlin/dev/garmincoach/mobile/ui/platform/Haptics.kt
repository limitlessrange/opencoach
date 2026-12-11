package dev.garmincoach.mobile.ui.platform

/** The four kinds of feedback design v4 uses (system.md §7, D18). */
enum class Haptic { SELECTION, SUCCESS, ERROR, LIGHT }

/**
 * The v4 haptics map: selection per track tap and per day crossed while scrubbing; success once when the check-in is
 * complete; error on a failed save or sync; light impact at the pull-to-refresh threshold. Nothing on tab switch, row
 * tap, push, scroll or sheet open. No-op off iOS.
 */
object Haptics {
    fun selection() = playHaptic(Haptic.SELECTION)
    fun success() = playHaptic(Haptic.SUCCESS)
    fun error() = playHaptic(Haptic.ERROR)
    fun light() = playHaptic(Haptic.LIGHT)
}

internal expect fun playHaptic(kind: Haptic)

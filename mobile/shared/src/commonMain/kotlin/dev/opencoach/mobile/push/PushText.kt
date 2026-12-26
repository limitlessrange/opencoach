package dev.opencoach.mobile.push

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.notify

/** The words of the block "In deze app" per state (design 2026-12-23 section 2) and the sentences its slot keeps room for (section 3). */
object PushText {
    /** The sentence of [block]. [cap] is the person's daily maximum (`notify.app.intro`), [wasOn] picks `intro` or `ended` for the two "off" states. */
    fun sentence(block: PushBlock, cap: Int, wasOn: Boolean, deviceLabel: String, lang: Lang): String {
        val w = lang.notify
        return when (block) {
            PushBlock.BUSY -> w["notify.app.busy"].replace("15 ", "15${Char(0xA0)}") // the number stays with its unit
            PushBlock.NOT_BUILD -> w["notify.app.notBuild"]
            PushBlock.DEMO -> lang.forms["err.DEMO_READ_ONLY"]
            PushBlock.NOT_SERVER -> w["notify.app.notServer"]
            PushBlock.REFUSED -> w.w("notify.app.blocked", "device" to deviceLabel)
            PushBlock.FAILED -> w["notify.enable.failed"]
            PushBlock.FAILED_UNREACHABLE -> lang.forms["account.unreachable"]
            PushBlock.IN_LIST_OFF -> w["notify.app.off"]
            PushBlock.OFF_NEVER -> w.w("notify.app.intro", "n" to cap.toString())
            PushBlock.OFF_ENDED -> w["notify.app.ended"]
            PushBlock.ON -> w["notify.app.on"]
            PushBlock.ON_SENT -> w["notify.app.on"] + " " + w["notify.app.sent"]
        }
    }

    /**
     * The sentences the slot lays out (all but the shown one invisible) so every state with the button "Meldingen aanzetten" has the same height, or null
     * for a state that takes its own height. The first entry of every list is the intro or ended sentence, the second busy, the third the failure.
     */
    fun reserved(block: PushBlock, cap: Int, wasOn: Boolean, deviceLabel: String, lang: Lang): List<String>? = when (block) {
        PushBlock.BUSY, PushBlock.FAILED, PushBlock.FAILED_UNREACHABLE, PushBlock.IN_LIST_OFF, PushBlock.OFF_NEVER, PushBlock.OFF_ENDED ->
            listOf(
                sentence(if (wasOn) PushBlock.OFF_ENDED else PushBlock.OFF_NEVER, cap, wasOn, deviceLabel, lang),
                sentence(PushBlock.BUSY, cap, wasOn, deviceLabel, lang),
                sentence(PushBlock.FAILED, cap, wasOn, deviceLabel, lang),
            )
        else -> null
    }

    /** The button's label for [block], or null for no button. */
    fun button(block: PushBlock, deviceLabel: String, lang: Lang): String? = when (block.button) {
        PushButton.NONE -> null
        PushButton.ENABLE -> lang.notify["notify.enable"]
        PushButton.TO_SETTINGS -> lang.notify.w("notify.app.toSettings", "device" to deviceLabel)
    }

    /** Whether the Energie door "Meldingen aanzetten" shows: every state but "on" and "busy", and only once the state is known. */
    fun energyDoor(block: PushBlock, known: Boolean): Boolean =
        known && block != PushBlock.ON && block != PushBlock.ON_SENT && block != PushBlock.BUSY

    /** Whether the block is drawn at all: not while the whole of Meldingen is off (`enabled = false`). */
    fun showBlock(enabled: Boolean): Boolean = enabled
}

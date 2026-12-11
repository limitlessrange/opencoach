package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.BodyFlag
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.CallReasonCode
import dev.garmincoach.mobile.api.OpenPart
import dev.garmincoach.mobile.api.TodaysCall
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.CallText
import kotlin.test.Test
import kotlin.test.assertEquals

/** The API may grow: new fields are ignored and new codes become UNKNOWN, which renders nothing. */
class LenientDecodingTest {

    @Test
    fun `an unknown call level and reason code decode to UNKNOWN and render nothing`() {
        val call = ApiJson.decodeFromString<TodaysCall>(
            """{"status":"OK","level":"SUPER","reasons":[{"code":"MOON_PHASE","effect":"LIMITS","cap":null,"newField":1},
               {"code":"ALL_IN_LINE","effect":"SUPPORTS","cap":null}],"signs":[],"futureField":{"a":[1,2]}}""",
        )
        assertEquals(CallLevel.UNKNOWN, call.level)
        assertEquals(CallReasonCode.UNKNOWN, call.reasons[0].code)
        assertEquals("Nog niet genoeg gegevens voor een advies.", CallText.line(call, Lang.NL))
        assertEquals("Nog geen advies", CallText.short(call, Lang.NL))
        assertEquals(listOf("Je herstelsignalen zijn zoals normaal"), CallText.reasons(call, "2026-11-22", Lang.NL))
    }

    @Test
    fun `an unknown flag in a list stays in the list as UNKNOWN and absent optional fields default`() {
        val part = ApiJson.decodeFromString<OpenPart>(
            """{"part":"knee-left","kind":"PAIN","severity":"BAD","since":"2026-11-20","lastEntryDate":"2026-11-22","flags":["BAD_PAIN","NEW_FLAG"]}""",
        )
        assertEquals(listOf(BodyFlag.BAD_PAIN, BodyFlag.UNKNOWN), part.flags)
        assertEquals(null, part.trend)
        assertEquals(emptyList(), part.onsetAfter)
    }
}

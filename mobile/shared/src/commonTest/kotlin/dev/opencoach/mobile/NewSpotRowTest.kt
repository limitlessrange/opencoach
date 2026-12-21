package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.SpotAnswer
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.StatusCheckin
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.text.NewSpotLine
import dev.opencoach.mobile.text.NewSpotRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Er doet iets pijn" in the check-in card (design v5 section 13.2 and 13.5, BL-265): the line under it says what came of a report today.
 * The words are P2 and P5 of `polish-b1.md` section 3, NL and EN; the names are lower-case phrases joined by a comma.
 */
class NewSpotRowTest {
    private val base = ApiJson.decodeFromString<Status>(Fixtures.status)
    private fun spot(part: String, day: Int, kind: BodyKind = BodyKind.STIFF) =
        Spot(part, kind, BodySeverity.MILD, since = "2026-11-20", day = day)

    private fun status(vararg spots: Spot) = base.copy(recovery = base.recovery.copy(spots = spots.toList()))

    @Test
    fun `with no spot the line is the short hint of P2`() {
        assertEquals(NewSpotLine("Een nieuwe plek, ook stijf of met spierpijn", reported = false), NewSpotRow.line(status(), Lang.NL))
        assertEquals(NewSpotLine("A new spot, also when stiff or sore", reported = false), NewSpotRow.line(status(), Lang.EN))
    }

    @Test
    fun `one spot that began today turns the line into the report of P5 with its name`() {
        val line = NewSpotRow.line(status(spot("knee-left", day = 1)), Lang.NL)
        assertEquals("Vandaag gemeld: linkerknie. Morgen vragen we hoe het gaat.", line.text)
        assertTrue(line.reported, "the card draws a tick before it")
        assertEquals("Reported today: left knee. Tomorrow we ask how it is.", NewSpotRow.line(status(spot("knee-left", day = 1)), Lang.EN).text)
    }

    @Test
    fun `two spots that began today are joined by a comma in the served order`() {
        val line = NewSpotRow.line(status(spot("knee-left", day = 1), spot("lower-back", day = 1)), Lang.NL)
        assertEquals("Vandaag gemeld: linkerknie, onderrug. Morgen vragen we hoe het gaat.", line.text)
    }

    @Test
    fun `a spot from yesterday is not a report of today and an unknown kind is never named`() {
        assertEquals(NewSpotRow.line(status(), Lang.NL), NewSpotRow.line(status(spot("knee-left", day = 2)), Lang.NL), "day 2 is yesterday's")
        // Of two spots only the one that began today is named.
        assertEquals(
            "Vandaag gemeld: onderrug. Morgen vragen we hoe het gaat.",
            NewSpotRow.line(status(spot("knee-left", day = 3), spot("lower-back", day = 1)), Lang.NL).text,
        )
        assertEquals(NewSpotRow.line(status(), Lang.NL), NewSpotRow.line(status(spot("knee-left", day = 1, kind = BodyKind.UNKNOWN)), Lang.NL))
    }

    @Test
    fun `the report holds for the whole day from the served spots also when the spot is answered`() {
        val answered = Spot("knee-left", BodyKind.STIFF, BodySeverity.MILD, since = "2026-11-22", day = 1, answeredToday = true)
        assertTrue(NewSpotRow.line(status(answered), Lang.NL).reported)
    }

    @Test
    fun `a screen reader hears the label and then the line without a tick`() {
        assertEquals("Er doet iets pijn. Een nieuwe plek, ook stijf of met spierpijn", NewSpotRow.spoken(status(), Lang.NL))
        assertEquals("Er doet iets pijn. Vandaag gemeld: linkerknie. Morgen vragen we hoe het gaat.", NewSpotRow.spoken(status(spot("knee-left", day = 1)), Lang.NL))
        assertFalse(NewSpotRow.spoken(status(spot("knee-left", day = 1)), Lang.NL).contains("✓"))
    }

    @Test
    fun `the card is the one pain row only when it is collapsed and holds nothing answered`() {
        val nothing = base.copy(verdict = base.verdict.copy(checkin = StatusCheckin(done = true)))
        val energy = base.copy(verdict = base.verdict.copy(checkin = StatusCheckin(done = true, energy = 3)))
        val spotOnly = base.copy(verdict = base.verdict.copy(checkin = StatusCheckin(done = true, spotAnswers = listOf(SpotAnswer("knee-left", BodyAnswer.SAME)))))
        assertFalse(CheckinCard.hasFacts(nothing))
        assertTrue(CheckinCard.hasFacts(energy) && CheckinCard.hasFacts(spotOnly))
        assertTrue(CheckinCard.painRowAlone(nothing, collapsed = true, editDoor = false))
        assertFalse(CheckinCard.painRowAlone(energy, collapsed = true, editDoor = false), "something to take or change")
        assertFalse(CheckinCard.painRowAlone(nothing, collapsed = false, editDoor = false), "an open card has its questions")
        assertFalse(CheckinCard.painRowAlone(nothing, collapsed = true, editDoor = true), "a call from the check-in keeps its door")
    }
}

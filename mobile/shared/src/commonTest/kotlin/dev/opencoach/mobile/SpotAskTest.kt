package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.SpotAnswer
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.StatusCheckin
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.api.FollowUp
import dev.opencoach.mobile.api.Healing
import dev.opencoach.mobile.api.LastRating
import dev.opencoach.mobile.state.CheckinAnswer
import dev.opencoach.mobile.state.SaverView
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.text.BodyAsk
import dev.opencoach.mobile.text.CheckinCard
import dev.opencoach.mobile.text.CheckinLine
import dev.opencoach.mobile.text.HealingText
import dev.opencoach.mobile.text.NotifyText
import dev.opencoach.mobile.text.SpotAsk
import dev.opencoach.mobile.text.SpotAsked
import dev.opencoach.mobile.text.StatusText
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "Which spot is asked" (design v5 section 13.5, BL-263 and BL-295): open before today, or an answer of today. One rule behind the card's
 * questions, the link, the strip, the spot page, the body page and the feel block's due rows.
 */
class SpotAskTest {
    private val base = ApiJson.decodeFromString<Status>(Fixtures.status)
    private val today = base.date

    private fun spot(part: String, since: String = "2026-11-20", day: Int = 3, answered: Boolean = false) =
        Spot(part, BodyKind.STIFF, BodySeverity.MILD, since = since, day = day, answeredToday = answered)

    private fun status(spots: List<Spot>, done: Boolean = false, energy: Int? = null, answers: List<SpotAnswer> = emptyList()) = base.copy(
        recovery = base.recovery.copy(spots = spots),
        verdict = base.verdict.copy(checkin = StatusCheckin(done = done, energy = energy, spotAnswers = answers)),
    )

    @Test
    fun `a spot of day 1 without an answer is in no question`() {
        val s = status(listOf(spot("knee"), spot("calf", since = today, day = 1)))
        assertEquals(listOf("energy", "knee"), CheckinCard.questions(s, expanded = false).map { it.key })
        assertEquals(listOf("energy", "knee"), CheckinCard.questions(s, expanded = true).map { it.key })
    }

    @Test
    fun `SpotAsk due and asked follow the rule on its edges`() {
        val d1 = spot("calf", since = today, day = 1)
        val old = spot("knee")
        assertEquals(false, SpotAsk.due(d1, today))
        assertEquals(true, SpotAsk.due(old, today))
        assertEquals(false, SpotAsk.due(spot("knee", answered = true), today), "answered today is not due")
        assertEquals(false, SpotAsk.due(old, null), "an unreadable date asks nothing")
        assertEquals(false, SpotAsk.due(old, "not a date"))
        assertEquals(false, SpotAsk.asked(d1, today, emptySet()), "day 1 without an answer")
        assertEquals(true, SpotAsk.asked(d1, today, setOf("calf")), "day 1 with an answer of today (Weg, reported again) stays correctable")
        assertEquals(true, SpotAsk.asked(d1.copy(answeredToday = true), today, emptySet()))
        assertEquals(true, SpotAsk.asked(old, today, emptySet()))
        assertEquals(false, SpotAsk.asked(old.copy(kind = BodyKind.UNKNOWN), today, setOf("knee")), "a kind this app does not know is never asked")
    }

    @Test
    fun `a day 1 spot answered Weg today stays a question under Wijzig but never reopens a finished card`() {
        val answers = listOf(SpotAnswer("calf", BodyAnswer.GONE))
        val s = status(listOf(spot("calf", since = today, day = 1)), done = true, energy = 3, answers = answers)
        assertEquals(listOf("energy", "calf"), CheckinCard.questions(s, expanded = true).map { it.key })
        val alone = status(listOf(spot("calf", since = today, day = 1)), done = true, energy = 3)
        assertEquals(listOf("energy"), CheckinCard.questions(alone, expanded = true).map { it.key }, "a day 1 spot alone adds no question")
    }

    @Test
    fun `the due spots of the feel block leave out a spot of day 1`() {
        val s = status(listOf(spot("knee"), spot("calf", since = today, day = 1)))
        assertEquals(listOf("knee"), NotifyText.dueSpots(s, today).map { it.part })
    }

    @Test
    fun `the body page asks the due parts and the held ones and keeps an answered row for the visit`() {
        fun fu(part: String, since: String) = FollowUp(part, LastRating("2026-11-19", BodyKind.SORE, BodySeverity.MILD), since = since)
        val due = BodyAsk.due(listOf(fu("knee", "2026-11-19"), fu("calf", today)), today)
        assertEquals(listOf("knee"), due, "day 1 is not asked")
        assertEquals(listOf("knee"), BodyAsk.rows(emptyList(), due, emptyList()))
        // answered: the home no longer lists it, the row stays
        assertEquals(listOf("knee"), BodyAsk.rows(listOf("knee"), emptyList(), emptyList()))
        assertEquals(listOf("knee", "hip"), BodyAsk.rows(listOf("knee"), due, listOf("energy", "hip")), "held ones are added, energy is not a row, nothing twice")
    }

    @Test
    fun `the spot page asks an open spot and a closed one only with an answer`() {
        val open = Healing("knee", open = spot("knee"))
        val closed = Healing("knee")
        val empty = SaverView.EMPTY
        assertEquals(SpotAsked(null, closed = false), HealingText.asked(open, today, null, empty))
        assertEquals(null, HealingText.asked(closed, today, null, empty))
        assertEquals(SpotAsked(BodyAnswer.GONE, closed = true), HealingText.asked(closed, today, BodyAnswer.GONE, empty), "Weg from the status")
        val queued = SaverView(mapOf("knee" to CheckinAnswer.Spot(BodyAnswer.WORSE)), emptyMap(), false)
        assertEquals(SpotAsked(BodyAnswer.WORSE, closed = true), HealingText.asked(closed, today, null, queued), "the queue's word")
        val day1 = Healing("knee", open = spot("knee", since = today, day = 1))
        assertEquals(null, HealingText.asked(day1, today, null, empty), "day 1 without an answer is not asked")
        assertEquals(SpotAsked(BodyAnswer.GONE, closed = false), HealingText.asked(day1, today, BodyAnswer.GONE, empty))
    }

    @Test
    fun `the spot page closing sentence has its second part only with an answer`() {
        assertEquals(listOf("checkin.alsoToday"), HealingText.closing(false))
        assertEquals(listOf("checkin.alsoToday", "checkin.tapOther"), HealingText.closing(true))
    }

    @Test
    fun `the spot page has no closing sentence after a refusal`() {
        assertEquals(emptyList(), HealingText.closing(hasAnswer = false, refused = true))
        assertEquals(emptyList(), HealingText.closing(hasAnswer = true, refused = true))
        assertEquals(listOf("checkin.alsoToday", "checkin.tapOther"), HealingText.closing(hasAnswer = true, refused = false))
    }

    @Test
    fun `the head of a closed spot says it is not open and the name stays in the eyebrow only`() {
        val past = listOf(dev.opencoach.mobile.api.PastEpisode("2026-11-19", "2026-11-22", 4, BodyKind.STIFF, dev.opencoach.mobile.api.ClosedBy.GONE))
        val m = HealingText.model(Healing("gastrocnemius-right", past = past), today, Lang.NL)
        assertEquals("Op dit moment niet open.", m.ledeHead)
        assertEquals(" Eerdere keren zie je hieronder.", m.ledeTail)
        assertEquals("Rechter bovenste kuit", m.eyebrow, "the name stands in the eyebrow")
        assertEquals(false, (m.ledeHead + m.ledeTail).contains("kuit"), "and not twice")
        assertEquals("Not open at the moment.", HealingText.model(Healing("gastrocnemius-right", past = past), today, Lang.EN).ledeHead)
    }

    @Test
    fun `a closed spot page has no together section without patterns and no physio advice`() {
        val open = ApiJson.decodeFromString<Healing>(Fixtures.healing)
        val openModel = HealingText.model(open, today, Lang.NL)
        assertEquals(true, openModel.showTogether, "an open spot keeps the section")
        assertEquals(true, openModel.showPhysio, "and its advice")
        val closedNoPatterns = HealingText.model(open.copy(open = null, patterns = null), today, Lang.NL)
        assertEquals(false, closedNoPatterns.showTogether, "no patterns: no section")
        assertEquals(false, closedNoPatterns.showPhysio)
        val closedWithPatterns = HealingText.model(open.copy(open = null), today, Lang.NL)
        assertEquals(true, closedWithPatterns.patterns.isNotEmpty(), "the fixture has patterns")
        assertEquals(true, closedWithPatterns.showTogether, "patterns of a closed spot are still shown")
        assertEquals(false, closedWithPatterns.showPhysio, "but the advice to see someone when it is not gone is not")
    }

    @Test
    fun `the earlier times aside of a closed spot says the count without usually`() {
        val open = ApiJson.decodeFromString<Healing>(Fixtures.healing)
        val nb = Char(0xA0)
        assertEquals("3${nb}keer · daarom${nb}'meestal'", HealingText.model(open, today, Lang.NL).pastCount)
        assertEquals("3${nb}keer", HealingText.model(open.copy(open = null), today, Lang.NL).pastCount)
        assertEquals("3${nb}times", HealingText.model(open.copy(open = null), today, Lang.EN).pastCount)
        assertEquals("3${nb}times · hence${nb}'usually'", HealingText.model(open, today, Lang.EN).pastCount)
    }

    @Test
    fun `an earlier time has a short form with the short month for large text`() {
        fun ep(since: String, until: String) = dev.opencoach.mobile.api.PastEpisode(since, until, 5, BodyKind.STIFF, dev.opencoach.mobile.api.ClosedBy.GONE)
        val rows = HealingText.model(Healing("knee", past = listOf(ep("2026-09-23", "2026-09-28"), ep("2026-08-14", "2026-08-18"))), today, Lang.NL).past
        assertEquals("23 – 28 september", rows[0].range)
        assertEquals("23 – 28 sep", rows[0].rangeShort)
        assertEquals("14 – 18 aug", rows[1].rangeShort)
        val across = HealingText.model(Healing("knee", past = listOf(dev.opencoach.mobile.api.PastEpisode("2026-10-30", "2026-11-03", 5, BodyKind.STIFF, dev.opencoach.mobile.api.ClosedBy.GONE))), today, Lang.NL).past
        assertEquals("30 okt – 3 nov", across[0].rangeShort)
        assertEquals("23 – 28 Sept", HealingText.model(Healing("knee", past = listOf(ep("2026-09-23", "2026-09-28"))), today, Lang.EN).past[0].rangeShort)
    }

    @Test
    fun `the head of a closed spot without earlier times does not point to them`() {
        val m = HealingText.model(Healing("gastrocnemius-right"), today, Lang.NL)
        assertEquals("Op dit moment niet open.", m.ledeHead)
        assertEquals("", m.ledeTail)
    }

    @Test
    fun `the line under a track on a page follows the queue and the stored answer`() {
        fun view(t: TrackState?) = SaverView(emptyMap(), if (t == null) emptyMap() else mapOf("knee" to t), false)
        val w = CheckinAnswer.Spot(BodyAnswer.WORSE)
        assertEquals(CheckinLine.Empty, CheckinCard.pageSpotLine(view(null), "knee", false, hasAnswer = false))
        assertEquals(CheckinLine.Saved(false), CheckinCard.pageSpotLine(view(null), "knee", false, hasAnswer = true))
        assertEquals(CheckinLine.Saved(true), CheckinCard.pageSpotLine(view(TrackState.Saved), "knee", true, hasAnswer = true))
        assertEquals(CheckinLine.Empty, CheckinCard.pageSpotLine(view(TrackState.Pending), "knee", false, hasAnswer = true))
        assertEquals(CheckinLine.Failed(w, true), CheckinCard.pageSpotLine(view(TrackState.Failed(w, true)), "knee", false, hasAnswer = true))
        assertEquals(CheckinLine.Refused, CheckinCard.pageSpotLine(view(TrackState.Refused(w)), "knee", false, hasAnswer = true))
    }

    @Test
    fun `a refused answer is a failed track for the card and gives its own line`() {
        val w = CheckinAnswer.Spot(BodyAnswer.WORSE)
        val v = SaverView(emptyMap(), mapOf("knee" to TrackState.Refused(w)), false)
        assertEquals(false, v.heldKeys.contains("knee"))
        assertEquals(CheckinLine.Refused, CheckinCard.spotLine(v, "knee", false))
    }

    @Test
    fun `a spot of day 1 is not counted in the strip`() {
        val s = status(listOf(spot("knee"), spot("calf", since = today, day = 1)), done = true, energy = 3)
        assertEquals(1, StatusText.strip(s, Lang.NL).count)
    }
}

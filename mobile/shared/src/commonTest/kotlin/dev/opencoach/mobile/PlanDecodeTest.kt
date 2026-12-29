package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CompositionCourse
import dev.opencoach.mobile.api.CompositionVerdict
import dev.opencoach.mobile.api.ChatReply
import dev.opencoach.mobile.api.CoachMessages
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.FeedStatus
import dev.opencoach.mobile.api.GoalSource
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.MealieSync
import dev.opencoach.mobile.api.NoTrend
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.ProposalStatus
import dev.opencoach.mobile.api.ProposalTrigger
import dev.opencoach.mobile.api.ReplyKind
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.api.WeightResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The ADR 0021 section 9 examples, verbatim, decode strictly; unknown codes become UNKNOWN. */
class PlanDecodeTest {
    @Test
    fun `the ADR week example decodes with its nulls and defaults`() {
        val w = ApiJson.decodeFromString(WeekResponse.serializer(), Fixtures.adr21WeekDraft)
        assertEquals(WeekView.DRAFT, w.view)
        assertNull(w.accepted)
        assertEquals(PlanStatus.DRAFT, w.draft?.status)
        assertEquals(PlanSource.MODEL, w.draft?.source)
        assertEquals(MealieSync.NONE, w.draft?.mealieSync)
        assertNull(w.draft?.fallbackReason)
        val workout = w.days.single().workouts.single()
        assertEquals(PlannedKind.STRENGTH, workout.kind)
        assertEquals(PlanIntensity.NORMAL, workout.intensity)
        assertNull(workout.activityId)
        assertEquals(false, workout.statusManual)
        assertNull(w.days.single().meals.single().kcalPerServing)
        val p = w.proposals.single()
        assertEquals(ProposalTrigger.T3, p.trigger)
        assertEquals(ProposalStatus.OPEN, p.status)
        assertEquals(PlannedKind.WALK, p.change.kind)
        assertNull(p.change.start)
        assertNull(p.workout, "the example is from before R6")
        assertTrue(w.acceptedToday.isEmpty())
        assertNull(w.coach.providerName)
    }

    @Test
    fun `the ADR weight integrations and message examples decode`() {
        val weight = ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr21Weight)
        assertEquals(GoalSource.GARMIN, weight.goalSource)
        assertEquals(-0.35, weight.changePerWeekKg)
        val i = ApiJson.decodeFromString(IntegrationsResponse.serializer(), Fixtures.adr21Integrations)
        assertTrue(i.secretsReady)
        assertEquals(FeedStatus.OK, i.calendar.feeds.single().status)
        assertEquals(124, i.mealie.recipeCount)
        assertEquals(false, i.coach.enabled)
        assertNull(i.coach.providerName)
        val m = ApiJson.decodeFromString(CoachMessages.serializer(), Fixtures.adr21Messages)
        assertEquals(listOf(7L), m.messages.single().proposalIds)
        assertEquals(ReplyKind.TEXT, m.messages.single().kind)
    }

    @Test
    fun `empty weight data decodes to nulls and no points`() {
        val w = ApiJson.decodeFromString(WeightResponse.serializer(), """{"latestKg":null,"latestDate":null,"avg7Kg":null,"changePerWeekKg":null,"goalKg":null,"goalSource":null,"points":[]}""")
        assertNull(w.latestKg)
        assertNull(w.goalSource)
        assertTrue(w.points.isEmpty())
    }

    @Test
    fun `an old weight body without composition still decodes with composition null`() {
        val w = ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr21Weight)
        assertNull(w.composition)
        assertNull(ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr36WeightCompositionNone).composition)
        assertNull(ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr33WeightManualPoints).composition)
    }

    @Test
    fun `the reason for no trend decodes and is null from an older server and UNKNOWN for a new code`() {
        fun reason(body: String) = ApiJson.decodeFromString(WeightResponse.serializer(), body).noTrend
        assertEquals(NoTrend.SHORT, reason(Fixtures.adr33WeightManualPoints))
        assertEquals(NoTrend.FEW, reason(Fixtures.adr37WeightChartsOwnerSparse))
        assertNull(reason(Fixtures.adr37WeightChartsDense))
        assertNull(reason(Fixtures.adr21Weight))
        assertEquals(NoTrend.UNKNOWN, reason("""{"noTrend":"SOMETHING_NEW"}"""))
    }

    @Test
    fun `a composition body decodes its numbers verdict and course`() {
        val c = ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr36WeightCompositionGainMixed).composition
        assertEquals(24.7, c?.fatKg)
        assertEquals(0.12, c?.muscleChangePerWeekKg)
        assertEquals(CompositionVerdict.GAIN_MIXED, c?.verdict)
        assertEquals(CompositionCourse.DIFFERS, c?.course)
    }

    @Test
    fun `an old composition without the ADR 0037 keys decodes to no points and no lines`() {
        // The 0036 fixtures were regenerated with the four keys; an OLD server's body is that body without them.
        val root = Json.parseToJsonElement(Fixtures.adr36WeightCompositionGainMixed).jsonObject
        val old = JsonObject(root + ("composition" to JsonObject(root.getValue("composition").jsonObject - setOf("waterPct", "points"))))
        val c = assertNotNull(ApiJson.decodeFromString(WeightResponse.serializer(), old.toString()).composition)
        assertEquals(24.7, c.fatKg)
        assertNull(c.waterPct)
        assertTrue(c.points.isEmpty())
    }

    @Test
    fun `a composition of an older server that still sends the trend lines is read`() {
        val root = Json.parseToJsonElement(Fixtures.adr37WeightChartsDense).jsonObject
        val line = Json.parseToJsonElement("""{"fromDate":"2026-11-07","fromKg":19.19,"toDate":"2026-12-05","toKg":19.0}""")
        val composition = JsonObject(root.getValue("composition").jsonObject + mapOf("fatLine" to line, "muscleLine" to line))
        val c = assertNotNull(ApiJson.decodeFromString(WeightResponse.serializer(), JsonObject(root + ("composition" to composition)).toString()).composition)
        assertEquals(30, c.points.size)
    }

    @Test
    fun `the ADR 0037 chart fixtures decode their points lines and goal`() {
        val dense = ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr37WeightChartsDense)
        assertEquals(30, dense.composition?.points?.size)
        assertEquals(56.8, dense.composition?.waterPct)
        assertEquals(80.0, dense.goalKg)
        val sparse = ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr37WeightChartsOwnerSparse)
        assertEquals(8, sparse.composition?.points?.size)
        assertEquals(7, sparse.composition?.points?.count { it.waterPct != null })
        assertEquals(90.0, sparse.goalKg)
        assertNull(ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr37WeightChartsNone).composition)
        assertEquals(1, ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr37WeightChartsOneDay).composition?.points?.size)
        assertNull(ApiJson.decodeFromString(WeightResponse.serializer(), Fixtures.adr37WeightChartsNoWater).composition?.waterPct)
    }

    @Test
    fun `an unknown code decodes to UNKNOWN instead of failing the response`() {
        val json = Fixtures.adr21WeekDraft
            .replace("\"STRENGTH\"", "\"CLIMBING\"").replace("\"NORMAL\"", "\"EXTREME\"").replace("\"MODEL\"", "\"ORACLE\"")
            .replace("\"PLANNED\"", "\"POSTPONED\"").replace("\"T3\"", "\"T9\"")
        val w = ApiJson.decodeFromString(WeekResponse.serializer(), json)
        assertEquals(PlannedKind.UNKNOWN, w.days.single().workouts.single().kind)
        assertEquals(PlanIntensity.UNKNOWN, w.days.single().workouts.single().intensity)
        assertEquals(PlanSource.UNKNOWN, w.draft?.source)
        assertEquals(ItemStatus.UNKNOWN, w.days.single().workouts.single().status)
        assertEquals(ProposalTrigger.UNKNOWN, w.proposals.single().trigger)
    }

    @Test
    fun `the CHAT trigger decodes to CHAT`() {
        val json = Fixtures.adr21WeekDraft.replace("\"T3\"", "\"CHAT\"")
        val w = ApiJson.decodeFromString(WeekResponse.serializer(), json)
        assertEquals(ProposalTrigger.CHAT, w.proposals.single().trigger)
    }

    @Test
    fun `a chat reply carries its kind and its proposals`() {
        val r = ApiJson.decodeFromString(ChatReply.serializer(), """{"reply":{"id":9,"role":"COACH","text":"x","createdAt":"2026-12-01T10:00:00Z","proposalIds":[],"kind":"TOOL_LIMIT"},"proposals":[]}""")
        assertEquals(ReplyKind.TOOL_LIMIT, r.reply.kind)
        val unknown = ApiJson.decodeFromString(ChatReply.serializer(), """{"reply":{"id":9,"role":"BOT","text":"x","kind":"POEM"},"proposals":[]}""")
        assertEquals(ReplyKind.UNKNOWN, unknown.reply.kind)
    }

    @Test
    fun `a weekday decodes from a number or a day name and is written as a DayOfWeek name`() {
        val odd = ApiJson.decodeFromString(CoachProfile.serializer(), """{"fixedSessions":[{"weekday":"FUNDAY","start":"19:30","minutes":90}]}""")
        assertTrue(odd.encode().contains("\"weekday\":\"FUNDAY\""), "an unknown weekday is written back as it came, never moved to Monday")
        val named = ApiJson.decodeFromString(CoachProfile.serializer(), """{"fixedSessions":[{"weekday":"TUESDAY","start":"19:30","minutes":90,"kind":"BASKETBALL","intensity":"HARD"},{"weekday":"SUN","start":"10:00","minutes":30}]}""")
        assertEquals(listOf(2, 7), named.fixedSessions.map { it.weekday.iso })
        val numbered = profile()
        assertEquals(listOf(2, 4), numbered.fixedSessions.map { it.weekday.iso })
        assertEquals(listOf(2, 4), profile().fixedSessions.map { it.weekday.iso })
        assertTrue(numbered.encode().contains("\"weekday\":\"TUESDAY\""), "written as DayOfWeek names (R17)")
    }

    @Test
    fun `the language model connection and the setup steps decode and carry no key`() {
        val c = ApiJson.decodeFromString(dev.opencoach.mobile.api.CoachConnection.serializer(), Fixtures.planConnection)
        assertTrue(c.apiKeySet)
        assertEquals("UI", c.managedBy)
        assertEquals(true, c.lastCheck?.ok)
        val s = ApiJson.decodeFromString(dev.opencoach.mobile.api.SetupResponse.serializer(), Fixtures.planSetup)
        assertTrue(s.show)
        assertEquals(listOf("GARMIN_KEY", "MEALIE_TOKEN", "CALENDAR", "COACH_MODEL", "COACH_ON"), s.steps.map { it.id })
        assertEquals(listOf(true, true, false, true, false), s.steps.map { it.done })
    }

    @Test
    fun `the profile round trips with every field`() {
        val p = profile()
        assertEquals(p, ApiJson.decodeFromString(CoachProfile.serializer(), p.encode()))
        assertEquals("Fitter worden en 4 kilo kwijt", p.goalText)
        assertEquals("nl", p.language)
    }
}

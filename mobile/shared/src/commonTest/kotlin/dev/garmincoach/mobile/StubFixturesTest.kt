package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.Body
import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.CallReasonCode
import dev.garmincoach.mobile.api.CheckInToday
import dev.garmincoach.mobile.api.DashboardDay
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.Home
import dev.garmincoach.mobile.api.InsightKind
import dev.garmincoach.mobile.api.InsightsResponse
import dev.garmincoach.mobile.api.Journal
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.Problem
import dev.garmincoach.mobile.api.RangeStatus
import dev.garmincoach.mobile.api.ReadinessBand
import dev.garmincoach.mobile.api.SyncStatus
import dev.garmincoach.mobile.api.TrendMetric
import dev.garmincoach.mobile.api.WorkoutDetail
import dev.garmincoach.mobile.api.WorkoutList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Every endpoint's JSON as the stub backend served it (synthetic data, ADR 0006) parses into the mirrors. */
class StubFixturesTest {

    @Test
    fun `the home of the stub parses with the call its reasons ranges body and journal`() {
        val home = ApiJson.decodeFromString<Home>(Fixtures.home)
        assertEquals("2026-11-22", home.date)
        assertEquals(DataStatus.OK, home.call.status)
        assertEquals(CallLevel.EASY, home.call.level)
        assertEquals(listOf(CallReasonCode.COMPLAINT, CallReasonCode.SIGN_WORSE, CallReasonCode.READINESS), home.call.reasons.map { it.code })
        assertEquals(5, home.call.signs.size)
        assertEquals(listOf(FactorKey.SLEEP, FactorKey.HRV, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY, FactorKey.LOAD), home.ranges.map { it.key })
        assertEquals(RangeStatus.BELOW, home.ranges[1].status)
        assertEquals("knee-left", home.body.open.single().part)
        assertEquals(BodyKind.PAIN, home.body.open.single().kind)
        assertEquals(2, home.checkin?.energy)
        assertEquals(JournalItem.SAUNA, home.journal.today.entries.single().item)
        assertTrue(home.journal.moments.isNotEmpty())
        assertNotNull(home.lastWorkout)
    }

    @Test
    fun `the dashboard of today and of a past day parse with five trends`() {
        val today = ApiJson.decodeFromString<DashboardDay>(Fixtures.dashboard)
        assertEquals("2026-11-22", today.date)
        assertEquals(ReadinessBand.MODERATE, today.readiness.band)
        assertEquals(57.0, today.readiness.score)
        assertEquals(5, today.readiness.factors.size)
        assertEquals(TrendMetric.entries.filter { it != TrendMetric.UNKNOWN }, today.trends.map { it.metric })
        assertEquals(7, today.sleep.score.last7Days.size)
        assertNotNull(today.insights)
        val past = ApiJson.decodeFromString<DashboardDay>(Fixtures.dashboardPast)
        assertEquals("2026-10-01", past.date)
        assertEquals(null, past.insights)
    }

    @Test
    fun `insights parse with session cards of every kind and journal cards`() {
        val insights = ApiJson.decodeFromString<InsightsResponse>(Fixtures.insights)
        assertEquals(5, insights.minSessions)
        assertTrue(insights.cards.map { it.kind }.containsAll(listOf(InsightKind.TYPE, InsightKind.RECOVERY, InsightKind.TIME_OF_DAY, InsightKind.BACK_TO_BACK)))
        assertTrue(insights.journal.minDays > 0)
    }

    @Test
    fun `workouts one workout the journal the check-in a body write and the sync status parse`() {
        val list = ApiJson.decodeFromString<WorkoutList>(Fixtures.workouts)
        assertEquals(30, list.workouts.size)
        assertNotNull(list.nextBefore)
        val detail = ApiJson.decodeFromString<WorkoutDetail>(Fixtures.workoutDetail)
        assertEquals(99002077900L, detail.workout.id)
        assertEquals(2, detail.response.mornings.size)
        assertEquals(DataStatus.NOT_YET, detail.response.mornings[0].status)
        assertTrue((detail.route?.points?.size ?: 0) > 0)
        assertEquals(JournalItem.SPORTS_MASSAGE, ApiJson.decodeFromString<Journal>(Fixtures.journal).yesterday.entries.single().item)
        assertEquals(2, ApiJson.decodeFromString<CheckInToday>(Fixtures.checkin).checkin?.energy)
        assertEquals("knee-left", ApiJson.decodeFromString<Body>(Fixtures.bodyPut).today.single().part)
        val sync = ApiJson.decodeFromString<SyncStatus>(Fixtures.syncStatus)
        assertTrue(sync.enabled)
        assertEquals("SUCCEEDED", sync.lastRun?.status)
        assertEquals("WORKOUT_NOT_FOUND", ApiJson.decodeFromString<Problem>(Fixtures.workout404).code)
    }
}

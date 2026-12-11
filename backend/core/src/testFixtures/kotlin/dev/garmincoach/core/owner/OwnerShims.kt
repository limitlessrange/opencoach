package dev.garmincoach.core.owner

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.call.AssembledCall
import dev.garmincoach.core.call.CallAssembler
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.checkin.YouVsGarminDay
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.fitness.WeekInputs
import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.fitness.WeekVerdicts
import dev.garmincoach.core.history.History
import dev.garmincoach.core.history.HistoryService
import dev.garmincoach.core.home.Home
import dev.garmincoach.core.home.HomeService
import dev.garmincoach.core.insights.InsightCard
import dev.garmincoach.core.insights.InsightsEvaluation
import dev.garmincoach.core.insights.InsightsResult
import dev.garmincoach.core.insights.InsightsService
import dev.garmincoach.core.journal.DismissReason
import dev.garmincoach.core.journal.Journal
import dev.garmincoach.core.journal.JournalDayRef
import dev.garmincoach.core.journal.JournalInsights
import dev.garmincoach.core.journal.JournalInsightsService
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.journal.JournalService
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.status.Status
import dev.garmincoach.core.status.StatusService
import dev.garmincoach.core.strength.AdviceDecision
import dev.garmincoach.core.strength.ExerciseDetail
import dev.garmincoach.core.strength.ExerciseSettingValues
import dev.garmincoach.core.strength.StrengthOverview
import dev.garmincoach.core.strength.StrengthService
import dev.garmincoach.core.workout.WorkoutDetail
import dev.garmincoach.core.workout.WorkoutCursor
import dev.garmincoach.core.workout.WorkoutPage
import dev.garmincoach.core.workout.WorkoutResponseService
import dev.garmincoach.core.workout.WorkoutSummary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/*
 * ADR 0019: every read use case takes a UserId. The single-user tests were written before that; they act as the
 * owner, the first user, through these shims. A test about isolation passes a UserId explicitly instead.
 */

fun DashboardService.dashboard(date: LocalDate): Dashboard = dashboard(TEST_USER, date)
fun DashboardService.dashboardWithTrends(date: LocalDate): Dashboard = dashboardWithTrends(TEST_USER, date)
fun DashboardService.dashboards(dates: Collection<LocalDate>): Map<LocalDate, Dashboard> = dashboards(TEST_USER, dates)
fun DashboardService.dashboards(dates: Collection<LocalDate>, firstStoredDay: LocalDate?): Map<LocalDate, Dashboard> =
    dashboards(TEST_USER, dates, firstStoredDay)

fun WeekVerdictService.read(today: LocalDate, historyWeeks: Int = 1): WeekInputs = read(TEST_USER, today, historyWeeks)
fun WeekVerdictService.current(today: LocalDate): WeekVerdicts = current(TEST_USER, today)

fun HistoryService.history(days: Int): History = history(TEST_USER, days)
fun HomeService.home(): Home = home(TEST_USER)
fun StatusService.status(): Status = status(TEST_USER)

fun InsightsService.insights(): InsightsResult = insights(TEST_USER)
fun InsightsService.evaluate(today: LocalDate): InsightsEvaluation = evaluate(TEST_USER, today)
fun InsightsService.dashboardCards(): List<InsightCard> = dashboardCards(TEST_USER)

fun WorkoutResponseService.list(type: String?, before: WorkoutCursor?, limit: Int): WorkoutPage =
    list(TEST_USER, type, before, limit)
fun WorkoutResponseService.recentSummaries(limit: Int): List<WorkoutSummary> = recentSummaries(TEST_USER, limit)
fun WorkoutResponseService.onLocalDate(date: LocalDate): List<WorkoutSummary> = onLocalDate(TEST_USER, date)
fun WorkoutResponseService.endTime(id: Long): Instant? = endTime(TEST_USER, id)
fun WorkoutResponseService.detail(id: Long): WorkoutDetail? = detail(TEST_USER, id)

fun CheckinService.youVsGarmin(date: LocalDate): List<YouVsGarminDay> = youVsGarmin(TEST_USER, date)

fun CallAssembler.assemble(
    today: LocalDate,
    dashboard: Dashboard,
    yesterdayDashboard: Dashboard,
    body: dev.garmincoach.core.body.Body,
    checkin: dev.garmincoach.core.checkin.CheckIn?,
    week: dev.garmincoach.core.fitness.WeekCall?,
): AssembledCall = assemble(TEST_USER, today, dashboard, yesterdayDashboard, body, checkin, week)

fun JournalService.journal(): Journal = journal(TEST_USER)
fun JournalService.journal(today: LocalDate, now: Instant): Journal = journal(TEST_USER, today, now)
fun JournalService.put(day: JournalDayRef, item: JournalItem, time: LocalTime?, parts: List<BodyPart>): Journal =
    put(TEST_USER, day, item, time, parts)
fun JournalService.delete(day: JournalDayRef, item: JournalItem): Journal = delete(TEST_USER, day, item)
fun JournalService.label(momentId: String, item: JournalItem, parts: List<BodyPart>): Journal =
    label(TEST_USER, momentId, item, parts)
fun JournalService.label(momentId: String, body: () -> Pair<JournalItem, List<BodyPart>>): Journal =
    label(TEST_USER, momentId, body)
fun JournalService.dismiss(momentId: String, reason: DismissReason?): Journal = dismiss(TEST_USER, momentId, reason)
fun JournalService.dismiss(momentId: String, reason: () -> DismissReason?): Journal = dismiss(TEST_USER, momentId, reason)

fun JournalInsightsService.insights(): JournalInsights = insights(TEST_USER)
fun JournalInsightsService.insights(today: LocalDate): JournalInsights = insights(TEST_USER, today)

fun StrengthService.overview(): StrengthOverview = overview(TEST_USER)
fun StrengthService.exercise(key: String, days: Int): ExerciseDetail = exercise(TEST_USER, key, days)
fun StrengthService.saveSettings(key: String, values: ExerciseSettingValues, days: Int): ExerciseDetail =
    saveSettings(TEST_USER, key, values, days)
fun StrengthService.deleteSettings(key: String, days: Int): ExerciseDetail = deleteSettings(TEST_USER, key, days)
fun StrengthService.decide(adviceId: String, decision: AdviceDecision): StrengthOverview =
    decide(TEST_USER, adviceId, decision)
fun StrengthService.undo(adviceId: String): StrengthOverview = undo(TEST_USER, adviceId)

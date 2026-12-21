package dev.opencoach.core.owner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.call.AssembledCall
import dev.opencoach.core.call.CallAssembler
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.checkin.YouVsGarminDay
import dev.opencoach.core.dashboard.Dashboard
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.fitness.WeekInputs
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.fitness.WeekVerdicts
import dev.opencoach.core.history.History
import dev.opencoach.core.history.HistoryService
import dev.opencoach.core.home.Home
import dev.opencoach.core.home.HomeService
import dev.opencoach.core.insights.InsightCard
import dev.opencoach.core.insights.InsightsEvaluation
import dev.opencoach.core.insights.InsightsResult
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.journal.DismissReason
import dev.opencoach.core.journal.Journal
import dev.opencoach.core.journal.JournalDayRef
import dev.opencoach.core.journal.JournalInsights
import dev.opencoach.core.journal.JournalInsightsService
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.status.Status
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.strength.AdviceDecision
import dev.opencoach.core.strength.ExerciseDetail
import dev.opencoach.core.strength.ExerciseSettingValues
import dev.opencoach.core.strength.StrengthOverview
import dev.opencoach.core.strength.StrengthService
import dev.opencoach.core.workout.WorkoutDetail
import dev.opencoach.core.workout.WorkoutCursor
import dev.opencoach.core.workout.WorkoutPage
import dev.opencoach.core.workout.WorkoutResponseService
import dev.opencoach.core.workout.WorkoutSummary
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
    body: dev.opencoach.core.body.Body,
    checkin: dev.opencoach.core.checkin.CheckIn?,
    week: dev.opencoach.core.fitness.WeekCall?,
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

package dev.opencoach.core.energy

import dev.opencoach.core.energy.QF.asNew
import dev.opencoach.core.energy.QF.at
import dev.opencoach.core.energy.QF.curve
import dev.opencoach.core.energy.QF.event
import dev.opencoach.core.energy.QF.flat
import dev.opencoach.core.energy.QF.moment
import dev.opencoach.core.energy.QF.span
import dev.opencoach.core.energy.QF.stored
import dev.opencoach.core.energy.QF.today
import dev.opencoach.core.energy.QF.yesterday
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0034 section 20.1 to 20.3: what gives a question, when it may be asked, which and how many. One test per sentence, named by what the person gets. */
class EnergyQuestionsTest {
    private fun fresh(input: QuestionInput) = EnergyQuestions.open(input).fresh

    private fun kinds(input: QuestionInput) = fresh(input).map { it.kind }

    /** A fall of 9 over 45 minutes at 14:00, flat before and after, as the liveness case of EB12. */
    private val fall = curve(today, "08:00" to 52, "14:00" to 52, "14:45" to 43, "16:30" to 43)

    // ------------------------------------------------------------------------------------------------------------------------ 20.1 DOWN and UP

    @Test
    fun `52 at 14 00 falling to 43 at 14 45 gives one DOWN with 52 and 43`() {
        val q = fresh(QF.input(report = fall)).single()

        assertThat(q.kind).isEqualTo(QuestionKind.DOWN)
        assertThat(q.start).isEqualTo(at(today, "14:00"))
        assertThat(q.end).isEqualTo(at(today, "14:45"))
        assertThat(q.before).isEqualTo(52)
        assertThat(q.after).isEqualTo(43)
        assertThat(q.date).isEqualTo(today)
    }

    @Test
    fun `a rise of 6 over 45 minutes gives one UP with the lowest level before the highest`() {
        val q = fresh(QF.input(report = curve(today, "08:00" to 40, "14:00" to 40, "14:45" to 46, "16:30" to 46))).single()

        assertThat(q.kind).isEqualTo(QuestionKind.UP)
        assertThat(q.start).isEqualTo(at(today, "14:00"))
        assertThat(q.end).isEqualTo(at(today, "14:45"))
        assertThat(q.before).isEqualTo(40)
        assertThat(q.after).isEqualTo(46)
    }

    @Test
    fun `a fall over three hours is one question from the highest level before the lowest, not one per hour`() {
        val long = curve(today, "08:00" to 90, "11:00" to 90, "14:00" to 30, "16:30" to 30)

        val q = fresh(QF.input(report = long)).single()

        assertThat(q.kind).isEqualTo(QuestionKind.DOWN)
        assertThat(q.start).isEqualTo(at(today, "11:00"))
        assertThat(q.end).isEqualTo(at(today, "14:00"))
        assertThat(q.before).isEqualTo(90)
        assertThat(q.after).isEqualTo(30)
    }

    @Test
    fun `a fall of 7 in an hour gives nothing and a fall of 8 gives a question`() {
        assertThat(fresh(QF.input(report = curve(today, "08:00" to 50, "14:00" to 50, "15:00" to 43, "16:30" to 43)))).isEmpty()
        assertThat(kinds(QF.input(report = curve(today, "08:00" to 50, "14:00" to 50, "15:00" to 42, "16:30" to 42)))).containsExactly(QuestionKind.DOWN)
    }

    @Test
    fun `a rise of 3 in an hour gives nothing and a rise of 4 gives a question`() {
        assertThat(fresh(QF.input(report = curve(today, "08:00" to 40, "14:00" to 40, "15:00" to 43, "16:30" to 43)))).isEmpty()
        assertThat(kinds(QF.input(report = curve(today, "08:00" to 40, "14:00" to 40, "15:00" to 44, "16:30" to 44)))).containsExactly(QuestionKind.UP)
    }

    @Test
    fun `a fall that only shows in our own samples gives nothing because the sample carries the time we saw it`() {
        // Garmin's points are 3 only and 4 hours apart: the line is MIXED, a watch that synced late would look like a drop
        val coarse = listOf(CurvePoint(at(today, "08:00"), 60), CurvePoint(at(today, "12:00"), 60), CurvePoint(at(today, "16:00"), 60))
        val own = listOf(CurvePoint(at(today, "16:20"), 45))

        assertThat(fresh(QF.input(report = coarse, own = own))).isEmpty()
    }

    @Test
    fun `an own sample appended to a Garmin line is no report point, so a late synced drop gives nothing`() {
        val own = listOf(CurvePoint(at(today, "16:40"), 38))

        assertThat(fresh(QF.input(report = flat(today, "16:30"), own = own))).isEmpty()
    }

    @Test
    fun `a moment is not asked about until a report point lies 30 minutes after the end of its run`() {
        // the run of the fall ends with the quarter 15:00, that is 15:15; 30 minutes later is 15:45
        val early = curve(today, "08:00" to 52, "14:00" to 52, "14:45" to 43, "15:30" to 43)
        val late = curve(today, "08:00" to 52, "14:00" to 52, "14:45" to 43, "15:45" to 43)

        assertThat(fresh(QF.input(now = "15:45", report = early))).describedAs("the last report point is 15:30").isEmpty()
        assertThat(kinds(QF.input(now = "15:45", report = late))).containsExactly(QuestionKind.DOWN)
    }

    @Test
    fun `yesterday a moment is always over`() {
        val ends = curve(yesterday, "08:00" to 52, "14:00" to 52, "14:45" to 43, "15:00" to 43)

        assertThat(kinds(QF.input(date = yesterday, report = ends))).containsExactly(QuestionKind.DOWN)
    }

    // ------------------------------------------------------------------------------------------------------------------------ 20.1 NAP, REST, STRESS

    @Test
    fun `a nap of 40 minutes at 13 00 gives one NAP`() {
        val q = fresh(QF.input(events = listOf(event(today, "NAP", "13:00", 40, 5)))).single()

        assertThat(q.kind).isEqualTo(QuestionKind.NAP)
        assertThat(q.start).isEqualTo(at(today, "13:00"))
        assertThat(q.end).isEqualTo(at(today, "13:40"))
        assertThat(q.before).isNull()
        assertThat(q.after).isNull()
    }

    @Test
    fun `Garmin's recovery is a REST and a stress is a STRESS by the thresholds of the diary`() {
        assertThat(kinds(QF.input(events = listOf(event(today, "RECOVERY", "13:00", 30, 4))))).containsExactly(QuestionKind.REST)
        assertThat(kinds(QF.input(events = listOf(event(today, "STRESS", "13:00", 30, -6))))).containsExactly(QuestionKind.STRESS)
        assertThat(fresh(QF.input(events = listOf(event(today, "RECOVERY", "13:00", 30, 1))))).describedAs("a recovery with too little impact").isEmpty()
        assertThat(fresh(QF.input(events = listOf(event(today, "STRESS", "13:00", 30, -2))))).describedAs("a stress with too little impact").isEmpty()
        assertThat(fresh(QF.input(events = listOf(event(today, "NAP", "13:00", 9, 5))))).describedAs("a nap shorter than the diary's 10 minutes").isEmpty()
        assertThat(fresh(QF.input(events = listOf(event(today, "SLEEP", "13:00", 60, 5))))).describedAs("another type").isEmpty()
    }

    @Test
    fun `a nap is not asked about until a report point lies 30 minutes after its end`() {
        val nap = listOf(event(today, "NAP", "13:00", 40, 5)) // ends 13:40

        assertThat(fresh(QF.input(now = "14:09", events = nap, report = flat(today, "14:05")))).isEmpty()
        assertThat(kinds(QF.input(now = "14:15", events = nap, report = flat(today, "14:10")))).containsExactly(QuestionKind.NAP)
    }

    // ------------------------------------------------------------------------------------------------------------------------ 20.1 rounding and length

    @Test
    fun `start and end are rounded to 5 minutes`() {
        val nap = event(today, "NAP", "13:00", 40, 5).copy(start = at(today, "13:00").plusSeconds(3 * 60 + 10)) // 13:03:10 to 13:43:10

        val q = fresh(QF.input(events = listOf(nap))).single()

        assertThat(q.start).isEqualTo(at(today, "13:05"))
        assertThat(q.end).isEqualTo(at(today, "13:45"))
    }

    @Test
    fun `a moment shorter than 15 minutes or longer than 600 gives nothing`() {
        assertThat(fresh(QF.input(events = listOf(event(today, "NAP", "13:00", 12, 5))))).describedAs("12 minutes").isEmpty()
        assertThat(kinds(QF.input(events = listOf(event(today, "NAP", "13:00", 15, 5))))).describedAs("15 minutes").containsExactly(QuestionKind.NAP)
        val line = flat(today, "18:50")
        assertThat(kinds(QF.input(now = "19:00", report = line, events = listOf(event(today, "STRESS", "08:00", 600, -6))))).describedAs("600 minutes").containsExactly(QuestionKind.STRESS)
        assertThat(kinds(QF.input(now = "19:00", report = line, events = listOf(event(today, "STRESS", "08:00", 602, -6))))).describedAs("602 minutes round to 600").containsExactly(QuestionKind.STRESS)
        assertThat(fresh(QF.input(now = "19:00", report = line, events = listOf(event(today, "STRESS", "08:00", 608, -6))))).describedAs("608 minutes round to 610").isEmpty()
    }

    // ------------------------------------------------------------------------------------------------------------------------ 20.2 hours and night

    @Test
    fun `a moment before 08 00 or ending after 22 00 gives nothing`() {
        assertThat(fresh(QF.input(events = listOf(event(today, "NAP", "07:30", 40, 5)), sleepEnd = at(today, "06:00")))).isEmpty()
        assertThat(kinds(QF.input(events = listOf(event(today, "NAP", "08:00", 40, 5)), sleepEnd = at(today, "06:00")))).containsExactly(QuestionKind.NAP)
        assertThat(kinds(QF.input(now = "23:00", events = listOf(event(today, "NAP", "21:20", 40, 5)), report = flat(today, "22:30")))).containsExactly(QuestionKind.NAP)
        assertThat(fresh(QF.input(now = "23:00", events = listOf(event(today, "NAP", "21:30", 40, 5)), report = flat(today, "22:30")))).isEmpty()
    }

    @Test
    fun `a moment starts after the end of the sleep of that day`() {
        assertThat(fresh(QF.input(events = listOf(event(today, "NAP", "08:30", 40, 5)), sleepEnd = at(today, "09:00")))).isEmpty()
        assertThat(kinds(QF.input(events = listOf(event(today, "NAP", "09:00", 40, 5)), sleepEnd = at(today, "09:00")))).containsExactly(QuestionKind.NAP)
    }

    @Test
    fun `unknown sleep is not no sleep, so the day starts at 12 00 and a nap at 10 00 gives nothing`() {
        val nap = listOf(event(today, "NAP", "10:00", 40, 5))

        assertThat(fresh(QF.input(events = nap, sleepEnd = null))).isEmpty()
        assertThat(kinds(QF.input(events = listOf(event(today, "NAP", "12:00", 40, 5)), sleepEnd = null))).containsExactly(QuestionKind.NAP)
        assertThat(kinds(QF.input(events = nap, sleepEnd = at(today, "07:00")))).describedAs("the same nap with a known night").containsExactly(QuestionKind.NAP)
    }

    @Test
    fun `a rise 08 15 to 09 15 while the sleep of that day is not known gives nothing`() {
        val rise = curve(today, "08:00" to 30, "08:15" to 30, "09:15" to 40, "16:30" to 40)

        assertThat(fresh(QF.input(report = rise, sleepEnd = null))).isEmpty()
        assertThat(kinds(QF.input(report = rise, sleepEnd = at(today, "07:00")))).describedAs("known: the same rise after the night").containsExactly(QuestionKind.UP)
    }

    @Test
    fun `a run that began before the bound gives nothing even when its highest level is after it`() {
        // 07:45 35, 08:00 31, 08:15 33, 08:30 36, 08:45 39: the run of hits begins 07:45, the lowest level before the high is 08:00
        val dip = curve(today, "07:45" to 35, "08:00" to 31, "08:15" to 33, "08:30" to 36, "08:45" to 39, "16:30" to 39)

        assertThat(fresh(QF.input(report = dip, sleepEnd = at(today, "06:00")))).isEmpty()
        val after = curve(today, "08:00" to 31, "08:15" to 33, "08:30" to 36, "08:45" to 39, "16:30" to 39)
        assertThat(kinds(QF.input(report = after, sleepEnd = at(today, "06:00")))).describedAs("the same rise without the quarter before 08:00").containsExactly(QuestionKind.UP)
    }

    @Test
    fun `a moment ends before the sleep of the next date, and without that sleep yesterday ends at 20 00`() {
        val night = SleepNight(at(today, "01:00"), 25200, 1800) // ends 01:00 the day after: sleeping 7 h and 0.5 awake -> begins 17:30
        val yesterdayNap = { from: String -> listOf(event(yesterday, "NAP", from, 40, 5)) }

        assertThat(fresh(QF.input(date = yesterday, events = yesterdayNap("17:00"), nextSleep = night))).describedAs("it ends 17:40, the night began 17:30").isEmpty()
        assertThat(kinds(QF.input(date = yesterday, events = yesterdayNap("16:50"), nextSleep = night))).describedAs("it ends 17:30").containsExactly(QuestionKind.NAP)
        assertThat(fresh(QF.input(date = yesterday, events = yesterdayNap("19:45"), nextSleep = null))).describedAs("ends 20:25, the next sleep is not known").isEmpty()
        assertThat(kinds(QF.input(date = yesterday, events = yesterdayNap("19:20"), nextSleep = null))).describedAs("ends 20:00").containsExactly(QuestionKind.NAP)
        assertThat(fresh(QF.input(date = yesterday, events = yesterdayNap("19:20"), nextSleep = night.copy(awakeSeconds = null)))).describedAs("an awake time that is not reported is unknown too, 20:00").isNotEmpty()
        assertThat(fresh(QF.input(date = yesterday, events = yesterdayNap("19:45"), nextSleep = night.copy(end = at(today, "06:00"), awakeSeconds = null)))).describedAs("not reported: 20:00, not the end of the sleep").isEmpty()
    }

    @Test
    fun `today the sleep of tomorrow is not known and not needed, a nap may end at 22 00`() {
        assertThat(kinds(QF.input(now = "23:00", events = listOf(event(today, "NAP", "21:00", 60, 5)), nextSleep = null, report = flat(today, "22:30")))).containsExactly(QuestionKind.NAP)
    }

    // ------------------------------------------------------------------------------------------------------------------------ 20.2 what the person logged and did

    @Test
    fun `a logged moment that shares an instant with it blocks it, with its minutes or without a length 60 minutes`() {
        val nap = listOf(event(today, "NAP", "13:00", 40, 5)) // 13:00 to 13:40

        assertThat(fresh(QF.input(events = nap, moments = listOf(moment(today, "13:40", 10))))).describedAs("it begins where the nap ends").isEmpty()
        assertThat(kinds(QF.input(events = nap, moments = listOf(moment(today, "13:41", 10))))).containsExactly(QuestionKind.NAP)
        assertThat(fresh(QF.input(events = nap, moments = listOf(moment(today, "12:00", null))))).describedAs("without a length 60 minutes: until 13:00").isEmpty()
        assertThat(kinds(QF.input(events = nap, moments = listOf(moment(today, "11:59", null))))).containsExactly(QuestionKind.NAP)
        assertThat(fresh(QF.input(events = nap, moments = listOf(moment(today, "12:30", 20))))).describedAs("12:30 for 20 minutes is over before 13:00").isNotEmpty()
    }

    @Test
    fun `a workout shares an instant with it blocks it, DOWN and UP also the 15 minutes after, the others not`() {
        assertThat(fresh(QF.input(report = fall, workouts = listOf(span(today, "13:00", "13:50"))))).describedAs("13:50 + 15 minutes = 14:05").isEmpty()
        assertThat(kinds(QF.input(report = fall, workouts = listOf(span(today, "13:00", "13:44"))))).containsExactly(QuestionKind.DOWN)
        val nap = listOf(event(today, "NAP", "13:00", 40, 5))
        assertThat(fresh(QF.input(events = nap, workouts = listOf(span(today, "12:00", "13:00"))))).describedAs("the nap begins where the workout ends").isEmpty()
        assertThat(kinds(QF.input(events = nap, workouts = listOf(span(today, "12:00", "12:59"))))).describedAs("no margin for a nap").containsExactly(QuestionKind.NAP)
    }

    @Test
    fun `a diary moment that the person labelled or put aside blocks a question that holds at least half of it`() {
        val nap = listOf(event(today, "NAP", "14:00", 45, 5)) // 14:00 to 14:45

        assertThat(fresh(QF.input(events = nap, actedDiary = listOf(span(today, "13:30", "14:30"))))).describedAs("30 of 60 minutes inside").isEmpty()
        assertThat(kinds(QF.input(events = nap, actedDiary = listOf(span(today, "13:29", "14:29"))))).describedAs("29 of 60 inside").containsExactly(QuestionKind.NAP)
        assertThat(fresh(QF.input(events = nap, actedDiary = listOf(span(today, "14:10", "14:20"))))).describedAs("wholly inside").isEmpty()
        assertThat(kinds(QF.input(events = nap, actedDiary = listOf(span(today, "10:00", "11:00"))))).describedAs("elsewhere").containsExactly(QuestionKind.NAP)
    }

    @Test
    fun `medication yes allows DOWN and UP only`() {
        assertThat(kinds(QF.input(medication = true, report = fall))).containsExactly(QuestionKind.DOWN)
        assertThat(kinds(QF.input(medication = true, report = curve(today, "08:00" to 40, "14:00" to 40, "14:45" to 46, "16:30" to 46)))).containsExactly(QuestionKind.UP)
        for ((type, impact, kind) in listOf(Triple("NAP", 5, QuestionKind.NAP), Triple("RECOVERY", 5, QuestionKind.REST), Triple("STRESS", -6, QuestionKind.STRESS))) {
            val events = listOf(event(today, type, "13:00", 40, impact))
            assertThat(fresh(QF.input(medication = true, events = events))).describedAs("$kind with medication").isEmpty()
            assertThat(kinds(QF.input(medication = false, events = events))).describedAs("$kind with an answer of no").containsExactly(kind)
        }
    }

    @Test
    fun `the switch, the consent, the Garmin mode and the date each decide`() {
        val nap = listOf(event(today, "NAP", "13:00", 40, 5))

        assertThat(fresh(QF.input(events = nap, switchOn = false))).isEmpty()
        assertThat(fresh(QF.input(events = nap, consentCurrent = false))).isEmpty()
        assertThat(fresh(QF.input(events = nap, connected = false))).isEmpty()
        assertThat(fresh(QF.input(date = today.minusDays(2), events = listOf(event(today.minusDays(2), "NAP", "13:00", 40, 5))))).describedAs("two days ago").isEmpty()
        assertThat(kinds(QF.input(events = nap))).containsExactly(QuestionKind.NAP)
    }

    @Test
    fun `a new question for today needs a point of at most 60 minutes old`() {
        val nap = listOf(event(today, "NAP", "12:00", 40, 5)) // over from 13:10
        val line = flat(today, "13:15")

        assertThat(fresh(QF.input(now = "14:16", events = nap, report = line))).describedAs("61 minutes").isEmpty()
        assertThat(kinds(QF.input(now = "14:15", events = nap, report = line))).describedAs("60 minutes").containsExactly(QuestionKind.NAP)
        assertThat(kinds(QF.input(now = "14:16", events = listOf(event(yesterday, "NAP", "12:00", 40, 5)), date = yesterday, report = flat(yesterday, "13:15"))))
            .describedAs("yesterday has no stale point").containsExactly(QuestionKind.NAP)
    }

    // ------------------------------------------------------------------------------------------------------------------------ 20.3 which and how many

    @Test
    fun `a blocked moment never takes a place`() {
        val bigFall = curve(today, "08:00" to 90, "11:00" to 90, "12:00" to 50, "16:30" to 50)
        val events = listOf(event(today, "NAP", "13:30", 30, 5), event(today, "STRESS", "15:00", 30, -6))

        val got = fresh(QF.input(report = bigFall, events = events, moments = listOf(moment(today, "11:30", 10))))

        assertThat(got.map { it.kind }).describedAs("the fall of 40 is blocked by the logged moment: both others have their place").containsExactly(QuestionKind.NAP, QuestionKind.STRESS)
    }

    @Test
    fun `a stored question counts for the place whatever became of it, also one that is hidden now`() {
        val hidden = stored(kind = QuestionKind.NAP, from = "09:00", to = "09:40", status = QuestionStatus.OPEN)
        val events = listOf(event(today, "NAP", "13:00", 40, 5), event(today, "STRESS", "15:00", 30, -6), event(today, "RECOVERY", "16:00", 30, 5))

        val result = EnergyQuestions.open(QF.input(events = events, stored = listOf(hidden), workouts = listOf(span(today, "08:30", "09:10"))))

        assertThat(result.handedOut).describedAs("the workout hides it").isEmpty()
        assertThat(result.fresh).describedAs("one place is left").hasSize(1)
        assertThat(EnergyQuestions.open(QF.input(events = events, stored = listOf(hidden, stored(status = QuestionStatus.NOTHING, from = "10:00", to = "10:40")))).fresh)
            .describedAs("two stored, whatever their status").isEmpty()
    }

    @Test
    fun `at most two a date, DOWN and UP first by the size of the change, then the watch's by impact`() {
        val fall9 = curve(today, "08:00" to 60, "10:00" to 60, "10:45" to 51, "16:30" to 51)
        val events = listOf(event(today, "NAP", "13:00", 30, 30), event(today, "STRESS", "15:00", 30, -9))

        val got = fresh(QF.input(report = fall9, events = events))

        assertThat(got.map { it.kind }).describedAs("the fall, then the nap with the larger impact").containsExactly(QuestionKind.DOWN, QuestionKind.NAP)
    }

    @Test
    fun `of two falls the larger takes the place and with the same size the earlier`() {
        val two = curve(today, "08:00" to 90, "09:00" to 90, "09:45" to 80, "11:00" to 80, "11:45" to 60, "13:00" to 60, "13:45" to 50, "16:30" to 50)

        val got = fresh(QF.input(report = two))

        assertThat(got.map { it.before to it.after }).describedAs("the fall of 20 and the earlier of the two of 10, by start").containsExactly(90 to 80, 80 to 60)
        val events = listOf(event(today, "NAP", "13:00", 30, 5), event(today, "NAP", "11:00", 30, -5), event(today, "RECOVERY", "15:00", 30, 5))
        assertThat(fresh(QF.input(events = events)).map { it.start }).describedAs("the same impact size: the earliest two").containsExactly(at(today, "11:00"), at(today, "13:00"))
    }

    @Test
    fun `a moment less than 30 minutes from a stored or just taken question is the same moment and the next one takes the place`() {
        val events = listOf(event(today, "NAP", "13:00", 30, 9), event(today, "STRESS", "13:50", 30, -5), event(today, "RECOVERY", "15:00", 30, 4))

        assertThat(fresh(QF.input(events = events)).map { it.kind }).describedAs("20 minutes apart: the stress is the same moment").containsExactly(QuestionKind.NAP, QuestionKind.REST)
        val exactly = listOf(event(today, "NAP", "13:00", 30, 9), event(today, "STRESS", "14:00", 30, -5))
        assertThat(fresh(QF.input(events = exactly)).map { it.kind }).describedAs("30 minutes apart is not the same").containsExactly(QuestionKind.NAP, QuestionKind.STRESS)
        val answered = stored(kind = QuestionKind.NAP, from = "13:00", to = "13:30", status = QuestionStatus.ANSWERED)
        assertThat(fresh(QF.input(events = listOf(event(today, "STRESS", "13:45", 30, -5)), stored = listOf(answered)))).describedAs("a stored one, whatever its status").isEmpty()
    }

    // ------------------------------------------------------------------------------------------------------------------------ what is handed out

    @Test
    fun `only a read that asks for new ones gives new ones`() {
        val events = listOf(event(today, "NAP", "13:00", 40, 5))

        assertThat(EnergyQuestions.open(QF.input(events = events, askForNew = false)).fresh).isEmpty()
        assertThat(EnergyQuestions.open(QF.input(events = events, askForNew = true)).fresh).hasSize(1)
    }

    @Test
    fun `a stored open question that is still allowed is handed out as stored, by start, whatever the data shows now`() {
        val late = stored(kind = QuestionKind.DOWN, from = "15:00", to = "15:45", before = 70, after = 55)
        val early = stored(kind = QuestionKind.DOWN, from = "14:00", to = "14:45", before = 52, after = 43)

        val result = EnergyQuestions.open(QF.input(askForNew = false, report = flat(today, "16:30"), stored = listOf(late, early)))

        assertThat(result.handedOut).describedAs("the line shows no fall any more, the question stays as it was").containsExactly(early, late)
    }

    @Test
    fun `a question that is answered or set aside is not handed out`() {
        val answered = stored(status = QuestionStatus.ANSWERED, from = "10:00", to = "10:40")
        val nothing = stored(status = QuestionStatus.NOTHING, from = "11:00", to = "11:40")
        val open = stored(from = "13:00", to = "13:40")

        assertThat(EnergyQuestions.open(QF.input(askForNew = false, stored = listOf(answered, nothing, open))).handedOut).containsExactly(open)
    }

    @Test
    fun `a stored question is not handed out while a rule stops holding and is again when it holds again`() {
        val q = stored(kind = QuestionKind.DOWN, from = "14:00", to = "14:45", before = 52, after = 43)
        fun handed(input: QuestionInput) = EnergyQuestions.open(input).handedOut

        assertThat(handed(QF.input(askForNew = false, stored = listOf(q)))).containsExactly(q)
        assertThat(handed(QF.input(askForNew = false, stored = listOf(q), workouts = listOf(span(today, "13:40", "14:00"))))).describedAs("a workout that shares an instant").isEmpty()
        assertThat(handed(QF.input(askForNew = false, stored = listOf(q), moments = listOf(moment(today, "14:30", null))))).describedAs("a logged moment").isEmpty()
        assertThat(handed(QF.input(askForNew = false, stored = listOf(q), actedDiary = listOf(span(today, "14:10", "14:40"))))).describedAs("an acted diary moment").isEmpty()
        assertThat(handed(QF.input(askForNew = false, stored = listOf(q), switchOn = false))).describedAs("the switch").isEmpty()
        assertThat(handed(QF.input(askForNew = false, stored = listOf(q), sleepEnd = at(today, "14:10")))).describedAs("the sleep ended later").isEmpty()
        assertThat(handed(QF.input(askForNew = false, stored = listOf(q)))).describedAs("holds again").containsExactly(q)
        assertThat(handed(QF.input(askForNew = false, date = today.minusDays(2), stored = listOf(q.copy(date = today.minusDays(2)))))).describedAs("an older date").isEmpty()
    }

    @Test
    fun `a stored question of another date is not this date's`() {
        val other = stored(date = yesterday)

        assertThat(EnergyQuestions.open(QF.input(askForNew = false, stored = listOf(other))).handedOut).isEmpty()
    }

    @Test
    fun `the question that was found is what is stored, with no id, and a fixed date`() {
        val found = fresh(QF.input(report = fall)).single()

        assertThat(found).isEqualTo(stored(kind = QuestionKind.DOWN, from = "14:00", to = "14:45", before = 52, after = 43).asNew())
    }

    @Test
    fun `nothing of a question is printed`() {
        val q = stored(kind = QuestionKind.DOWN, before = 52, after = 43)
        val input = QF.input(report = fall, stored = listOf(q))

        for (text in listOf(q.toString(), q.asNew().toString(), input.toString(), EnergyQuestions.open(input).toString(), SleepNight(null, null, null).toString(), span(today, "10:00", "11:00").toString())) {
            assertThat(text).doesNotContain("52", "43", "DOWN", "2026")
        }
    }
}

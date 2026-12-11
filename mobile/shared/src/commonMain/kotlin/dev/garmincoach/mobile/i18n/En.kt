package dev.garmincoach.mobile.i18n

import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.EffectMetric
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.InsightGroupKey
import dev.garmincoach.mobile.api.InsightKind
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.MissingReason
import dev.garmincoach.mobile.api.ReadinessBand
import dev.garmincoach.mobile.api.TrendDirection
import dev.garmincoach.mobile.api.TrendMetric

// Ported from frontend/lib/i18n/en (British English).

private fun lowerFirstEn(n: String): String =
    if (n.length >= 2 && n[0].isUpperCase() && n[1].isLowerCase() && !n.startsWith("Achilles")) n[0].lowercaseChar() + n.substring(1) else n

private fun cap(s: String): String = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

private fun days(n: Int) = if (n == 1) "day" else "days"

val En = Dict(
    common = CommonDict(
        nav = NavDict(today = "Today", days = "Over time", workouts = "Workouts", insights = "What works", journal = "Journal", settings = "Settings"),
        language = LanguageDict(title = "Language", nl = "Nederlands", en = "English"),
        synced = { time -> "Synced $time" },
        syncedOn = { day, time -> "Synced $day, $time" },
    ),
    day = DayDict(
        band = mapOf(ReadinessBand.READY to "Ready", ReadinessBand.MODERATE to "Moderate", ReadinessBand.TAKE_IT_EASY to "Take it easy"),
        bandInstruction = mapOf(
            ReadinessBand.READY to "A day to go hard.",
            ReadinessBand.MODERATE to "A day to train, but controlled.",
            ReadinessBand.TAKE_IT_EASY to "A day for recovery, mobility or rest.",
        ),
        factorShort = mapOf(FactorKey.SLEEP to "Sleep", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "Resting HR", FactorKey.BODY_BATTERY to "Body Battery", FactorKey.LOAD to "Load"),
        factorLabel = mapOf(
            FactorKey.SLEEP to "Sleep score",
            FactorKey.HRV to "HRV",
            FactorKey.RESTING_HR to "Resting HR",
            FactorKey.BODY_BATTERY to "Body Battery at wake",
            FactorKey.LOAD to "Training load",
        ),
        missing = mapOf(
            MissingReason.NO_DATA to "Not recorded",
            MissingReason.BASELINE_NOT_READY to "Learning your normal",
            MissingReason.NOT_ENOUGH_HISTORY to "Needs 28 days of history",
        ),
        trends = TrendsDict(
            summary = "Trends in words",
            note = "Last 30 days against the last 6 months. Rising or falling is not a verdict.",
            label = mapOf(
                TrendMetric.RESTING_HR to "Resting heart rate",
                TrendMetric.HRV to "HRV",
                TrendMetric.SLEEP_SCORE to "Sleep score",
                TrendMetric.SLEEP_DURATION to "Sleep duration",
                TrendMetric.BODY_BATTERY_AT_WAKE to "Body Battery at wake",
            ),
            direction = mapOf(TrendDirection.UP to "rising", TrendDirection.DOWN to "falling", TrendDirection.STABLE to "steady"),
            numbers = { recent, long -> "$recent against $long" },
            notEnough = { n, min -> "not enough data yet ($n of $min days)" },
        ),
        rangeName = mapOf(FactorKey.SLEEP to "sleep", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "resting heart rate", FactorKey.BODY_BATTERY to "Body Battery", FactorKey.LOAD to "load"),
        bands = BandsDict(
            within = "within your usual",
            lower = "lower than usual",
            higher = "higher than usual",
            loadWithin = "within the safe range",
            loadAbove = "above the safe range",
            loadBelow = "below your usual load",
            allWithin = "Everything within your usual",
            warmingLine = { n -> "Your usual needs $n more ${days(n)}" },
            warming = { n -> "your usual needs $n more ${days(n)}" },
        ),
        call = CallDict(
            todaysCall = "Today's call",
            line = CallLineDict(
                levels = mapOf(
                    CallLevel.GO to "A good day to train hard.",
                    CallLevel.NORMAL to "Train as planned.",
                    CallLevel.EASY to "Move today, but keep it easy.",
                    CallLevel.REST to "Take a rest day.",
                ),
                insufficient = "Not enough data for a call yet.",
            ),
            short = mapOf(CallLevel.GO to "Good to go", CallLevel.NORMAL to "Normal day", CallLevel.EASY to "Easy day", CallLevel.REST to "Rest day"),
            shortNone = "No call yet",
            sleepDuration = { size, short -> if (size == null) "Sleep was short" else "Sleep was $size ${if (short) "short" else "long"}" },
            sleepAgainst = { value, usual -> " ($value against your usual $usual)" },
            against = { value, usual -> " ($value against $usual)" },
            hrv = { size, below -> if (size == null) "HRV was below your usual" else "HRV was $size ${if (below) "below" else "above"} your usual" },
            restingHr = { size, below ->
                if (size == null) "Resting heart rate was above your usual" else "Resting heart rate was $size ${if (below) "below" else "above"} your usual"
            },
            sleepScore = { size, below -> if (size == null) "Sleep score was below your usual" else "Sleep score was $size ${if (below) "below" else "above"} your usual" },
            bodyBatteryAtWake = { size, below ->
                if (size == null) "Body Battery at wake was below your usual" else "Body Battery at wake was $size ${if (below) "below" else "above"} your usual"
            },
            recoverySign = "A recovery sign is off your usual",
            part = "body",
            complaintState = { kind, severity, still ->
                if (kind == BodyKind.PAIN) {
                    val state = when (severity) { "BAD" -> "hurts a lot"; "MILD" -> "hurts a little"; else -> "hurts" }
                    if (still) "still $state" else state
                } else {
                    val grade = when (severity) { "BAD" -> "very "; "MILD" -> "a little "; else -> "" }
                    "is ${if (still) "still " else ""}$grade${if (kind == BodyKind.STIFF) "stiff" else "sore"}"
                }
            },
            complaintLead = { part, state, worse -> "Your $part $state${if (worse) ", and it got worse" else ""}" },
            since = { w -> "since $w" },
            sinceToday = "today",
            hardLead = { what -> "Yesterday's $what was a hard session" },
            session = "session",
            aerobic = { v -> "aerobic training effect $v" },
            anaerobic = { v -> "anaerobic training effect $v" },
            loadHigh = "Your training load has been high lately",
            loadHighRest = { ratio, safe -> " ($ratio times your usual, safe up to $safe)" },
            energyLow = "You said your energy is low",
            energyLowRest = { n -> " ($n of 5)" },
            bandWord = mapOf(ReadinessBand.READY to "high", ReadinessBand.MODERATE to "moderate", ReadinessBand.TAKE_IT_EASY to "low"),
            readiness = { word, score ->
                when {
                    word != null && score != null -> "Readiness is $word ($score)"
                    score != null -> "Readiness is $score"
                    word != null -> "Readiness is $word"
                    else -> "Readiness is available"
                }
            },
            readinessEasing = ", so moving is fine; hard efforts can wait",
            allInLine = "Your recovery signs are in line with your usual",
            restPaidOff = "Rest paid off: you are back on form",
            restPaidOffRest = { score -> " (readiness $score)" },
        ),
        api = ApiErrorsDict(
            networkError = "Network error",
            requestFailed = { status -> "Request failed ($status)" },
            invalidResponse = "Invalid response",
            blocked = "The request was blocked. Reload the page and try again.",
        ),
        unreachable = "Cannot reach the backend right now.",
        unreachableHint = "Check that it is running, then reload.",
        labels = emptyMap(),
        codes = mapOf("HRV" to "HRV", "VO2_MAX" to "VO2 max", "VO2MAX" to "VO2 max", "Vo2max" to "VO2 max", "BODY_BATTERY" to "Body Battery"),
    ),
    home = HomeDict(
        loading = "Reading your day…",
        loadError = "Could not load your day. Try again in a moment.",
        retry = "Retry",
        noDataBefore = "No Garmin data yet. Add your key in ",
        noDataLink = "Settings",
        kind = mapOf(BodyKind.STIFF to "stiff", BodyKind.SORE to "sore", BodyKind.PAIN to "pain"),
        severity = mapOf(BodySeverity.MILD to "mild", BodySeverity.MODERATE to "moderate", BodySeverity.BAD to "bad"),
        answer = mapOf(BodyAnswer.BETTER to "Better", BodyAnswer.SAME to "Same", BodyAnswer.WORSE to "Worse", BodyAnswer.GONE to "Gone"),
        parts = PartsDict(
            muscles = mapOf(
                "neck-front" to MuscleName("Front of neck"),
                "neck-back" to MuscleName("Back of neck"),
                "upper-trapezius" to MuscleName("Upper trapezius", "top of the shoulder"),
                "front-deltoid" to MuscleName("Front shoulder", "front deltoid"),
                "side-deltoid" to MuscleName("Side shoulder", "side deltoid"),
                "rear-deltoid" to MuscleName("Rear shoulder", "rear deltoid"),
                "rotator-cuff" to MuscleName("Rotator cuff", "on the shoulder blade"),
                "biceps" to MuscleName("Biceps"),
                "triceps" to MuscleName("Triceps"),
                "forearm-flexors" to MuscleName("Inner forearm", "palm side"),
                "forearm-extensors" to MuscleName("Outer forearm", "back of the forearm"),
                "wrist" to MuscleName("Wrist"),
                "hand" to MuscleName("Hand"),
                "pec" to MuscleName("Chest", "pec"),
                "abs" to MuscleName("Abs"),
                "obliques" to MuscleName("Side of the belly", "obliques"),
                "middle-trapezius" to MuscleName("Upper back", "between the shoulder blades"),
                "lats" to MuscleName("Side of the back", "lats"),
                "lower-back" to MuscleName("Lower back"),
                "hip-flexor" to MuscleName("Hip flexor", "front of the hip"),
                "adductors" to MuscleName("Groin", "adductors"),
                "glute-max" to MuscleName("Glute"),
                "glute-medius" to MuscleName("Side of the hip", "glute medius"),
                "quad-outer" to MuscleName("Outer quad"),
                "quad-middle" to MuscleName("Middle quad"),
                "quad-inner" to MuscleName("Inner quad", "above the knee"),
                "it-band" to MuscleName("IT band", "outer thigh"),
                "hamstring-outer" to MuscleName("Outer hamstring"),
                "hamstring-inner" to MuscleName("Inner hamstring"),
                "knee" to MuscleName("Knee"),
                "back-of-knee" to MuscleName("Back of the knee"),
                "shin" to MuscleName("Shin"),
                "gastrocnemius" to MuscleName("Upper calf", "gastrocnemius"),
                "soleus" to MuscleName("Lower calf", "soleus"),
                "achilles" to MuscleName("Achilles"),
                "ankle" to MuscleName("Ankle"),
                "foot-sole" to MuscleName("Sole of the foot"),
            ),
            sideName = { left, name -> "${if (left) "Left" else "Right"} ${lowerFirstEn(name)}" },
            phrase = { label -> if (label.isEmpty()) label else label[0].lowercaseChar() + label.substring(1) },
            label = { phrase -> cap(phrase) },
        ),
        bodyTitle = "Your body",
        bodyNothing = "Nothing marked. Feeling fine is worth knowing too.",
        energyLegend = "Energy this morning (1 flat, 5 full)",
        lastWorkoutTitle = "Last workout",
        lastWorkoutEmpty = "No workout has finished yet. Your last one shows up here after a sync.",
    ),
    insights = InsightsDict(
        pageTitle = "What works for you",
        loading = "Reading your history…",
        loadError = "Could not load your patterns. Try again in a moment.",
        emptyNoSessions = { min -> "No sessions synced yet. Patterns appear once a session type has about $min sessions." },
        guardrail = "Patterns in your own data, not proof of cause and not medical advice.",
        effectClear = "Clear effect",
        effectSmall = "Small effect",
        effectNone = "No effect",
        kindHeadings = mapOf(
            InsightKind.TYPE to "By session type",
            InsightKind.RECOVERY to "How long recovery takes",
            InsightKind.TIME_OF_DAY to "Morning or evening",
            InsightKind.BACK_TO_BACK to "Back-to-back days",
        ),
        metrics = mapOf(
            EffectMetric.HRV to "HRV",
            EffectMetric.RESTING_HR to "resting HR",
            EffectMetric.SLEEP_SCORE to "sleep score",
            EffectMetric.SLEEP_DURATION to "sleep duration",
            EffectMetric.BODY_BATTERY_AT_WAKE to "Body Battery at wake",
            EffectMetric.DAY_STRESS to "average stress",
            EffectMetric.DAY_RECHARGE to "Body Battery recharge",
        ),
        points = { size -> "$size points" },
        higher = "higher", lower = "lower", longer = "longer", shorter = "shorter", same = "about the same",
        change = { label, size, word -> "$label $size $word" },
        changeSame = { label, word -> "$label $word" },
        groups = mapOf(
            InsightGroupKey.ALL to "all sessions",
            InsightGroupKey.MORNING_1 to "first morning",
            InsightGroupKey.MORNING_2 to "second morning",
            InsightGroupKey.MORNING to "morning sessions",
            InsightGroupKey.EVENING to "evening sessions",
            InsightGroupKey.BACK_TO_BACK to "back-to-back days",
            InsightGroupKey.SINGLE to "single days",
        ),
        finding = InsightsFindingDict(
            notEnough = { subject, n, min -> "$subject: not enough data yet ($n of $min)" },
            typeClear = { type, change -> "After $type: $change the next morning" },
            typeUnclear = { type, metric -> "After $type: $metric not clearly different the next morning" },
            recovery1 = { type -> "After $type: no dip the day after" },
            recovery2 = { type, metric -> "After $type: $metric back to your normal after 2 days" },
            recovery3 = { type -> "After $type: some measures still below your normal two days after" },
            timeOfDay = { type, change -> "$type in the evening: $change the next morning compared with morning sessions" },
            backToBack = { type, change -> "Two $type days in a row: $change the next morning" },
        ),
        journal = InsightsJournalDict(
            sectionTitle = "Journal",
            compared = "Each compared with the days you did not log it.",
            empty = { min ->
                "Nothing logged yet. Log what you did with the Journal row on Today; effects show after about $min days with and $min days without."
            },
            noClear = { name -> "$name: no clear difference yet" },
            afterNext = { inline, change -> "After $inline: $change the next morning" },
            sameDay = { phrase, change -> "$phrase: $change" },
            sameDayPhrase = mapOf(
                JournalItem.SPORTS_MASSAGE to "On sports massage days",
                JournalItem.SAUNA to "On sauna days",
                JournalItem.STRETCHING to "On stretching days",
                JournalItem.PHYSIO to "On physio days",
                JournalItem.FOAM_ROLLING to "On foam rolling days",
                JournalItem.COLD_EXPOSURE to "On days with a cold shower or ice bath",
                JournalItem.ALCOHOL to "On days with alcohol",
                JournalItem.LATE_CAFFEINE to "On days with late caffeine",
                JournalItem.LATE_MEAL to "On days with a late heavy meal",
                JournalItem.SCREEN_IN_BED to "On days with screen time in bed",
                JournalItem.STRESSFUL_DAY to "On stressful days",
                JournalItem.TRAVEL to "On travel days",
                JournalItem.ILL to "On days you felt ill",
            ),
            sameDayFallback = { inline -> "On days with $inline" },
        ),
    ),
    journal = JournalDict(
        pageTitle = "Journal",
        loading = "Reading your journal…",
        loadError = "Could not load your journal. Try again in a moment.",
        today = "Today",
        yesterday = "Yesterday",
        groups = mapOf("RECOVERY_CARE" to "Recovery care", "LIFESTYLE" to "Lifestyle", "STRESS_MOOD" to "Stress and mood"),
        items = mapOf(
            JournalItem.SPORTS_MASSAGE to JournalItemName("Sports massage", "sports massage"),
            JournalItem.SAUNA to JournalItemName("Sauna", "sauna"),
            JournalItem.STRETCHING to JournalItemName("Stretching or mobility", "stretching"),
            JournalItem.PHYSIO to JournalItemName("Physio", "physio"),
            JournalItem.FOAM_ROLLING to JournalItemName("Foam rolling", "foam rolling"),
            JournalItem.COLD_EXPOSURE to JournalItemName("Cold shower or ice bath", "a cold shower or ice bath"),
            JournalItem.ALCOHOL to JournalItemName("Alcohol", "alcohol"),
            JournalItem.LATE_CAFFEINE to JournalItemName("Caffeine after 14:00", "late caffeine"),
            JournalItem.LATE_MEAL to JournalItemName("Late heavy meal", "a late heavy meal"),
            JournalItem.SCREEN_IN_BED to JournalItemName("Screen in bed", "screen time in bed"),
            JournalItem.STRESSFUL_DAY to JournalItemName("Stressful day", "a stressful day"),
            JournalItem.TRAVEL to JournalItemName("Travel", "travel"),
            JournalItem.ILL to JournalItemName("Ill or getting ill", "feeling ill"),
        ),
        idle = "Tap what you did. It saves right away; tap again to remove it.",
        momentsTitle = "What was it?",
        nap = "Nap",
        other = "Something else",
    ),
    workouts = WorkoutsDict(
        pageTitle = "Workouts",
        other = "Other",
        loading = "Loading workouts…",
        loadError = "Could not load the workouts. Try again in a moment.",
        empty = "No workouts yet. They show up here after a sync.",
        // Empty: the humanised code ("Strength training") is today's English.
        types = emptyMap(),
        zoneSeconds = { s -> "$s s" },
        zoneMinutes = { m -> "$m min" },
        zoneHours = { h, mm -> "$h h $mm min" },
        notFound = "Workout not found",
        back = "Workouts",
        detail = WorkoutDetailDict(
            loading = "Reading the workout…",
            notFound = "This workout does not exist. It may not be synced yet.",
            summary = "Summary",
            statTime = "time",
            statAvgBpm = "avg bpm",
            statMaxBpm = "max bpm",
            statLoad = "load",
            effect = { aerobic, anaerobic -> "Aerobic effect $aerobic, anaerobic $anaerobic" },
        ),
        after = WorkoutAfterDict(
            title = "The mornings after",
            beforeRow = "Before the session",
            morning1 = "Morning after",
            morning2 = "Two mornings after",
            appearsAfterSync = "appears after your watch syncs",
            noCall = "No readiness call: not enough data",
        ),
    ),
    app = AppDict(
        serverTitle = "Server",
        serverLabel = "Address of your OpenCoach server",
        serverHint = "Your own server: https://coach.yourdomain.com through your proxy, or at home for example http://192.168.1.20:8080.",
        serverSave = "Save",
        serverSaved = "Saved.",
        serverInvalid = "That is not a valid address. Use for example http://192.168.1.20:8080.",
        garminKeyTitle = "Garmin key",
        syncTitle = "Sync",
        syncRunning = "Syncing…",
        syncLastRun = { status, time -> "Last run: $status, $time" },
        syncNever = "Not synced yet.",
        syncDisabled = { reason -> "Sync is off: $reason" },
        previousDay = "Previous day",
        nextDay = "Next day",
        readiness = "Readiness",
    ),
    v2 = EnV2,
)

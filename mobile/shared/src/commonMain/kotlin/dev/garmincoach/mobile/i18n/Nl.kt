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

// Ported from frontend/lib/i18n/nl. Informal Dutch ("je"), see docs/design/glossary-nl.md.

private fun lowerFirstNl(n: String): String =
    if (n.length >= 2 && n[0].isUpperCase() && n[1].isLowerCase()) n[0].lowercaseChar() + n.substring(1) else n

private fun cap(s: String): String = if (s.isEmpty()) s else s[0].uppercaseChar() + s.substring(1)

private fun days(n: Int) = if (n == 1) "dag" else "dagen"

val Nl = Dict(
    common = CommonDict(
        nav = NavDict(today = "Vandaag", days = "Verloop", workouts = "Trainingen", insights = "Wat werkt", journal = "Dagboek", settings = "Instellingen"),
        language = LanguageDict(title = "Taal", nl = "Nederlands", en = "English"),
        synced = { time -> "Bijgewerkt $time" },
        syncedOn = { day, time -> "Bijgewerkt $day, $time" },
    ),
    day = DayDict(
        band = mapOf(ReadinessBand.READY to "Gereed", ReadinessBand.MODERATE to "Matig", ReadinessBand.TAKE_IT_EASY to "Rustig aan"),
        bandInstruction = mapOf(
            ReadinessBand.READY to "Een dag om hard te gaan.",
            ReadinessBand.MODERATE to "Een dag om te trainen, maar beheerst.",
            ReadinessBand.TAKE_IT_EASY to "Een dag voor herstel, mobiliteit of rust.",
        ),
        factorShort = mapOf(FactorKey.SLEEP to "Slaap", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "Rusthartslag", FactorKey.BODY_BATTERY to "Body Battery", FactorKey.LOAD to "Belasting"),
        factorLabel = mapOf(
            FactorKey.SLEEP to "Slaapscore",
            FactorKey.HRV to "HRV",
            FactorKey.RESTING_HR to "Rusthartslag",
            FactorKey.BODY_BATTERY to "Body Battery bij ontwaken",
            FactorKey.LOAD to "Trainingsbelasting",
        ),
        missing = mapOf(
            MissingReason.NO_DATA to "Niet vastgelegd",
            MissingReason.BASELINE_NOT_READY to "Normaal wordt opgebouwd",
            MissingReason.NOT_ENOUGH_HISTORY to "Heeft 28 dagen geschiedenis nodig",
        ),
        trends = TrendsDict(
            summary = "Trends in woorden",
            note = "Laatste 30 dagen tegen de laatste 6 maanden. Stijgend of dalend is geen oordeel.",
            label = mapOf(
                TrendMetric.RESTING_HR to "Rusthartslag",
                TrendMetric.HRV to "HRV",
                TrendMetric.SLEEP_SCORE to "Slaapscore",
                TrendMetric.SLEEP_DURATION to "Slaapduur",
                TrendMetric.BODY_BATTERY_AT_WAKE to "Body Battery bij ontwaken",
            ),
            direction = mapOf(TrendDirection.UP to "stijgend", TrendDirection.DOWN to "dalend", TrendDirection.STABLE to "stabiel"),
            numbers = { recent, long -> "$recent tegen $long" },
            notEnough = { n, min -> "nog te weinig gegevens ($n van $min dagen)" },
        ),
        rangeName = mapOf(FactorKey.SLEEP to "slaap", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "rusthartslag", FactorKey.BODY_BATTERY to "Body Battery", FactorKey.LOAD to "belasting"),
        bands = BandsDict(
            within = "binnen je normaal",
            lower = "lager dan normaal",
            higher = "hoger dan normaal",
            loadWithin = "binnen het veilige bereik",
            loadAbove = "boven het veilige bereik",
            loadBelow = "onder je normale belasting",
            allWithin = "Alles binnen je normaal",
            warmingLine = { n -> "Je normaal heeft nog $n ${days(n)} nodig" },
            warming = { n -> "je normaal heeft nog $n ${days(n)} nodig" },
        ),
        call = CallDict(
            todaysCall = "Advies voor vandaag",
            line = CallLineDict(
                levels = mapOf(
                    CallLevel.GO to "Een goede dag om hard te trainen.",
                    CallLevel.NORMAL to "Train zoals gepland.",
                    CallLevel.EASY to "Beweeg vandaag, maar hou het rustig.",
                    CallLevel.REST to "Neem een rustdag.",
                ),
                insufficient = "Nog niet genoeg gegevens voor een advies.",
            ),
            short = mapOf(CallLevel.GO to "Goed om te gaan", CallLevel.NORMAL to "Gewone dag", CallLevel.EASY to "Rustige dag", CallLevel.REST to "Rustdag"),
            shortNone = "Nog geen advies",
            sleepDuration = { size, short -> if (size == null) "Je sliep te kort" else "Je sliep $size ${if (short) "te kort" else "te lang"}" },
            sleepAgainst = { value, usual -> " ($value tegenover je normale $usual)" },
            against = { value, usual -> " ($value tegenover $usual)" },
            hrv = { size, below -> if (size == null) "HRV was lager dan normaal" else "HRV was $size ${if (below) "lager" else "hoger"} dan normaal" },
            restingHr = { size, below ->
                if (size == null) "Rusthartslag was hoger dan normaal" else "Rusthartslag was $size ${if (below) "lager" else "hoger"} dan normaal"
            },
            sleepScore = { size, below -> if (size == null) "Slaapscore was lager dan normaal" else "Slaapscore was $size ${if (below) "lager" else "hoger"} dan normaal" },
            bodyBatteryAtWake = { size, below ->
                if (size == null) "Body Battery bij ontwaken was lager dan normaal" else "Body Battery bij ontwaken was $size ${if (below) "lager" else "hoger"} dan normaal"
            },
            recoverySign = "Een herstelsignaal wijkt af van normaal",
            part = "lichaam",
            complaintState = { kind, severity, still ->
                val nog = if (still) "nog " else ""
                val amount = when (severity) { "BAD" -> "veel "; "MILD" -> "een beetje "; else -> "" }
                when (kind) {
                    BodyKind.PAIN -> "doet $nog${amount}pijn"
                    BodyKind.SORE -> "heeft $nog${amount}spierpijn"
                    else -> "is $nog${when (severity) { "BAD" -> "erg "; "MILD" -> "een beetje "; else -> "" }}stijf"
                }
            },
            complaintLead = { part, state, worse -> "Je $part $state${if (worse) ", en het is erger geworden" else ""}" },
            since = { w -> "sinds $w" },
            sinceToday = "vandaag",
            hardLead = { what -> "Je $what van gisteren was een zware sessie" },
            session = "training",
            aerobic = { v -> "aeroob trainingseffect $v" },
            anaerobic = { v -> "anaeroob trainingseffect $v" },
            loadHigh = "Je trainingsbelasting was de laatste tijd hoog",
            loadHighRest = { ratio, safe -> " ($ratio keer je normale, veilig tot $safe)" },
            energyLow = "Je gaf aan dat je energie laag is",
            energyLowRest = { n -> " ($n van 5)" },
            bandWord = mapOf(ReadinessBand.READY to "hoog", ReadinessBand.MODERATE to "matig", ReadinessBand.TAKE_IT_EASY to "laag"),
            readiness = { word, score ->
                when {
                    word != null && score != null -> "Gereedheid is $word ($score)"
                    score != null -> "Gereedheid is $score"
                    word != null -> "Gereedheid is $word"
                    else -> "Gereedheid is beschikbaar"
                }
            },
            readinessEasing = ", dus bewegen is prima; zware inspanning kan wachten",
            allInLine = "Je herstelsignalen zijn zoals normaal",
            restPaidOff = "Rust nemen heeft gewerkt: je bent weer op niveau",
            restPaidOffRest = { score -> " (gereedheid $score)" },
        ),
        api = ApiErrorsDict(
            networkError = "Netwerkfout",
            requestFailed = { status -> "Verzoek mislukt ($status)" },
            invalidResponse = "Ongeldig antwoord",
            blocked = "Het verzoek is geblokkeerd. Laad de pagina opnieuw en probeer het nog eens.",
        ),
        unreachable = "De backend is nu niet bereikbaar.",
        unreachableHint = "Controleer of hij draait en laad de pagina opnieuw.",
        labels = mapOf("EXCELLENT" to "Uitstekend", "GOOD" to "Goed", "FAIR" to "Redelijk", "POOR" to "Matig"),
        codes = mapOf(
            "HRV" to "HRV", "VO2_MAX" to "VO2 max", "VO2MAX" to "VO2 max", "Vo2max" to "VO2 max", "BODY_BATTERY" to "Body Battery",
            "SCHEDULED" to "Gepland", "MANUAL" to "Handmatig", "STARTUP" to "Opstart", "RUNNING" to "Bezig",
            "SUCCESS" to "Gelukt", "SUCCEEDED" to "Gelukt", "FAILED" to "Mislukt",
            "BALANCED" to "In balans", "UNBALANCED" to "Uit balans", "LOW" to "Laag", "POOR" to "Matig", "NONE" to "Geen",
            "SLEEP" to "Slaap", "STRESS" to "Stress", "STEPS" to "Stappen",
            "RECOVERY" to "Herstel", "BASE" to "Basis", "TEMPO" to "Tempo", "THRESHOLD" to "Drempel",
            "ANAEROBIC_CAPACITY" to "Anaerobe capaciteit", "SPRINT" to "Sprint", "MAINTAINING" to "Onderhouden",
            "IMPROVING" to "Verbeteren", "HIGHLY_IMPROVING" to "Sterk verbeteren", "OVERREACHING" to "Overbelasting", "NO_BENEFIT" to "Geen effect",
        ),
    ),
    home = HomeDict(
        loading = "Je dag ophalen…",
        loadError = "Je dag kon niet worden geladen. Probeer het zo opnieuw.",
        retry = "Probeer opnieuw",
        noDataBefore = "Nog geen Garmin-gegevens. Voeg je sleutel toe bij ",
        noDataLink = "Instellingen",
        kind = mapOf(BodyKind.STIFF to "stijf", BodyKind.SORE to "spierpijn", BodyKind.PAIN to "pijn"),
        severity = mapOf(BodySeverity.MILD to "licht", BodySeverity.MODERATE to "matig", BodySeverity.BAD to "ernstig"),
        answer = mapOf(BodyAnswer.BETTER to "Beter", BodyAnswer.SAME to "Hetzelfde", BodyAnswer.WORSE to "Slechter", BodyAnswer.GONE to "Weg"),
        parts = PartsDict(
            muscles = mapOf(
                "neck-front" to MuscleName("Voorkant nek"),
                "neck-back" to MuscleName("Achterkant nek"),
                "upper-trapezius" to MuscleName("Bovenste trapezius", "bovenkant schouder"),
                "front-deltoid" to MuscleName("Voorste schouder", "voorste deltaspier"),
                "side-deltoid" to MuscleName("Zijkant schouder", "middelste deltaspier"),
                "rear-deltoid" to MuscleName("Achterste schouder", "achterste deltaspier"),
                "rotator-cuff" to MuscleName("Rotatorcuff", "op het schouderblad"),
                "biceps" to MuscleName("Biceps"),
                "triceps" to MuscleName("Triceps"),
                "forearm-flexors" to MuscleName("Binnenkant onderarm", "kant van de handpalm"),
                "forearm-extensors" to MuscleName("Buitenkant onderarm", "achterkant onderarm"),
                "wrist" to MuscleName("Pols"),
                "hand" to MuscleName("Hand"),
                "pec" to MuscleName("Borst", "borstspier"),
                "abs" to MuscleName("Buikspieren"),
                "obliques" to MuscleName("Zijkant buik", "schuine buikspieren"),
                "middle-trapezius" to MuscleName("Bovenrug", "tussen de schouderbladen"),
                "lats" to MuscleName("Zijkant rug", "brede rugspier"),
                "lower-back" to MuscleName("Onderrug"),
                "hip-flexor" to MuscleName("Heupbuiger", "voorkant heup"),
                "adductors" to MuscleName("Lies", "adductoren"),
                "glute-max" to MuscleName("Bil"),
                "glute-medius" to MuscleName("Zijkant heup", "middelste bilspier"),
                "quad-outer" to MuscleName("Buitenste quad"),
                "quad-middle" to MuscleName("Middelste quad"),
                "quad-inner" to MuscleName("Binnenste quad", "boven de knie"),
                "it-band" to MuscleName("IT-band", "buitenkant bovenbeen"),
                "hamstring-outer" to MuscleName("Buitenste hamstring"),
                "hamstring-inner" to MuscleName("Binnenste hamstring"),
                "knee" to MuscleName("Knie"),
                "back-of-knee" to MuscleName("Knieholte"),
                "shin" to MuscleName("Scheen"),
                "gastrocnemius" to MuscleName("Bovenste kuit", "gastrocnemius"),
                "soleus" to MuscleName("Onderste kuit", "soleus"),
                "achilles" to MuscleName("Achillespees"),
                "ankle" to MuscleName("Enkel"),
                "foot-sole" to MuscleName("Voetzool"),
            ),
            // "Linkerknie": a plain one-word name is joined, else "Linker voorste schouder".
            sideName = { left, name ->
                val word = if (left) "Linker" else "Rechter"
                val joinable = name.isNotEmpty() && name.all { it.isLetter() } && name != name.uppercase()
                if (joinable) word + name.lowercase() else "$word ${lowerFirstNl(name)}"
            },
            phrase = { label -> lowerFirstNl(label) },
            label = { phrase -> cap(phrase) },
        ),
        bodyTitle = "Je lichaam",
        bodyNothing = "Niets gemarkeerd. Dat het goed voelt is ook goed om te weten.",
        energyLegend = "Energie vanochtend (1 leeg, 5 vol)",
        lastWorkoutTitle = "Laatste training",
        lastWorkoutEmpty = "Er is nog geen training afgerond. Je laatste verschijnt hier na een synchronisatie.",
    ),
    insights = InsightsDict(
        pageTitle = "Wat werkt voor jou",
        loading = "Je geschiedenis lezen…",
        loadError = "Kon je patronen niet laden. Probeer het zo opnieuw.",
        emptyNoSessions = { min -> "Nog geen sessies gesynchroniseerd. Patronen verschijnen zodra een sessietype ongeveer $min sessies heeft." },
        guardrail = "Patronen in je eigen gegevens, geen bewezen oorzaak en geen medisch advies.",
        effectClear = "Duidelijk effect",
        effectSmall = "Klein effect",
        effectNone = "Geen effect",
        kindHeadings = mapOf(
            InsightKind.TYPE to "Per sessietype",
            InsightKind.RECOVERY to "Hoe lang herstel duurt",
            InsightKind.TIME_OF_DAY to "Ochtend of avond",
            InsightKind.BACK_TO_BACK to "Dagen achter elkaar",
        ),
        metrics = mapOf(
            EffectMetric.HRV to "HRV",
            EffectMetric.RESTING_HR to "rusthartslag",
            EffectMetric.SLEEP_SCORE to "slaapscore",
            EffectMetric.SLEEP_DURATION to "slaapduur",
            EffectMetric.BODY_BATTERY_AT_WAKE to "Body Battery bij ontwaken",
            EffectMetric.DAY_STRESS to "gemiddelde stress",
            EffectMetric.DAY_RECHARGE to "Body Battery-oplading",
        ),
        points = { size -> "$size punten" },
        higher = "hoger", lower = "lager", longer = "langer", shorter = "korter", same = "ongeveer gelijk",
        change = { label, size, word -> "$label $size $word" },
        changeSame = { label, word -> "$label $word" },
        groups = mapOf(
            InsightGroupKey.ALL to "alle sessies",
            InsightGroupKey.MORNING_1 to "eerste ochtend",
            InsightGroupKey.MORNING_2 to "tweede ochtend",
            InsightGroupKey.MORNING to "ochtendsessies",
            InsightGroupKey.EVENING to "avondsessies",
            InsightGroupKey.BACK_TO_BACK to "dagen achter elkaar",
            InsightGroupKey.SINGLE to "losse dagen",
        ),
        finding = InsightsFindingDict(
            notEnough = { subject, n, min -> "$subject: nog te weinig gegevens ($n van $min)" },
            typeClear = { type, change -> "Na $type: $change de volgende ochtend" },
            typeUnclear = { type, metric -> "Na $type: $metric niet duidelijk anders de volgende ochtend" },
            recovery1 = { type -> "Na $type: geen dip de dag erna" },
            recovery2 = { type, metric -> "Na $type: $metric na 2 dagen weer normaal" },
            recovery3 = { type -> "Na $type: sommige waarden zijn twee dagen later nog onder je normale" },
            timeOfDay = { type, change -> "${cap(type)} 's avonds: $change de volgende ochtend, vergeleken met ochtendsessies" },
            backToBack = { type, change -> "Twee $type-dagen achter elkaar: $change de volgende ochtend" },
        ),
        journal = InsightsJournalDict(
            sectionTitle = "Dagboek",
            compared = "Elk vergeleken met de dagen dat je het niet noteerde.",
            empty = { min ->
                "Nog niets genoteerd. Noteer wat je deed met de dagboekrij op Vandaag; effecten verschijnen na ongeveer $min dagen met en $min dagen zonder."
            },
            noClear = { name -> "$name: nog geen duidelijk verschil" },
            afterNext = { inline, change -> "Na $inline: $change de volgende ochtend" },
            sameDay = { phrase, change -> "$phrase: $change" },
            sameDayPhrase = mapOf(
                JournalItem.SPORTS_MASSAGE to "Op sportmassagedagen",
                JournalItem.SAUNA to "Op saunadagen",
                JournalItem.STRETCHING to "Op stretchdagen",
                JournalItem.PHYSIO to "Op fysiodagen",
                JournalItem.FOAM_ROLLING to "Op foam-rolldagen",
                JournalItem.COLD_EXPOSURE to "Op dagen met een koude douche of ijsbad",
                JournalItem.ALCOHOL to "Op dagen met alcohol",
                JournalItem.LATE_CAFFEINE to "Op dagen met late cafeïne",
                JournalItem.LATE_MEAL to "Op dagen met een late zware maaltijd",
                JournalItem.SCREEN_IN_BED to "Op dagen met schermgebruik in bed",
                JournalItem.STRESSFUL_DAY to "Op stressvolle dagen",
                JournalItem.TRAVEL to "Op reisdagen",
                JournalItem.ILL to "Op dagen dat je ziek was",
            ),
            sameDayFallback = { inline -> "Op dagen met $inline" },
        ),
    ),
    journal = JournalDict(
        pageTitle = "Dagboek",
        loading = "Je dagboek lezen…",
        loadError = "Kon je dagboek niet laden. Probeer het zo opnieuw.",
        today = "Vandaag",
        yesterday = "Gisteren",
        groups = mapOf("RECOVERY_CARE" to "Herstelzorg", "LIFESTYLE" to "Leefstijl", "STRESS_MOOD" to "Stress en stemming"),
        items = mapOf(
            JournalItem.SPORTS_MASSAGE to JournalItemName("Sportmassage", "sportmassage"),
            JournalItem.SAUNA to JournalItemName("Sauna", "sauna"),
            JournalItem.STRETCHING to JournalItemName("Stretchen of mobiliteit", "stretchen"),
            JournalItem.PHYSIO to JournalItemName("Fysio", "fysio"),
            JournalItem.FOAM_ROLLING to JournalItemName("Foam rollen", "foam rollen"),
            JournalItem.COLD_EXPOSURE to JournalItemName("Koude douche of ijsbad", "een koude douche of ijsbad"),
            JournalItem.ALCOHOL to JournalItemName("Alcohol", "alcohol"),
            JournalItem.LATE_CAFFEINE to JournalItemName("Cafeïne na 14:00", "late cafeïne"),
            JournalItem.LATE_MEAL to JournalItemName("Zware maaltijd laat", "een late zware maaltijd"),
            JournalItem.SCREEN_IN_BED to JournalItemName("Scherm in bed", "schermgebruik in bed"),
            JournalItem.STRESSFUL_DAY to JournalItemName("Stressvolle dag", "een stressvolle dag"),
            JournalItem.TRAVEL to JournalItemName("Reizen", "reizen"),
            JournalItem.ILL to JournalItemName("Ziek of ziek worden", "ziekte"),
        ),
        idle = "Tik aan wat je deed. Het wordt direct opgeslagen; tik nogmaals om het te verwijderen.",
        momentsTitle = "Wat was het?",
        nap = "Dutje",
        other = "Iets anders",
    ),
    workouts = WorkoutsDict(
        pageTitle = "Trainingen",
        other = "Overig",
        loading = "Trainingen laden…",
        loadError = "Kon de trainingen niet laden. Probeer het zo nog eens.",
        empty = "Nog geen trainingen. Ze verschijnen hier na een synchronisatie.",
        types = mapOf(
            "running" to "Hardlopen",
            "trail_running" to "Trailrunnen",
            "treadmill_running" to "Hardlopen op loopband",
            "strength_training" to "Krachttraining",
            "cycling" to "Fietsen",
            "indoor_cycling" to "Indoor fietsen",
            "walking" to "Wandelen",
            "hiking" to "Hiken",
            "swimming" to "Zwemmen",
            "lap_swimming" to "Banen zwemmen",
            "yoga" to "Yoga",
            "basketball" to "Basketbal",
            "elliptical" to "Crosstrainer",
            "other" to "Overig",
        ),
        zoneSeconds = { s -> "$s s" },
        zoneMinutes = { m -> "$m min" },
        zoneHours = { h, mm -> "$h u $mm min" },
        notFound = "Training niet gevonden",
        back = "Trainingen",
        detail = WorkoutDetailDict(
            loading = "Training ophalen…",
            notFound = "Deze training bestaat niet. Misschien is hij nog niet gesynchroniseerd.",
            summary = "Samenvatting",
            statTime = "tijd",
            statAvgBpm = "gem. bpm",
            statMaxBpm = "max. bpm",
            statLoad = "belasting",
            effect = { aerobic, anaerobic -> "Aeroob effect $aerobic, anaeroob $anaerobic" },
        ),
        after = WorkoutAfterDict(
            title = "De ochtenden erna",
            beforeRow = "Voor de training",
            morning1 = "De ochtend erna",
            morning2 = "Twee ochtenden erna",
            appearsAfterSync = "verschijnt na synchronisatie van je horloge",
            noCall = "Geen gereedheid: te weinig gegevens",
        ),
    ),
    app = AppDict(
        serverTitle = "Server",
        serverLabel = "Adres van je OpenCoach-server",
        serverHint = "Je eigen server: https://coach.jouwdomein.nl via je proxy, of thuis bijvoorbeeld http://192.168.1.20:8080.",
        serverSave = "Opslaan",
        serverSaved = "Opgeslagen.",
        serverInvalid = "Dat is geen geldig adres. Gebruik bijvoorbeeld http://192.168.1.20:8080.",
        garminKeyTitle = "Garmin-sleutel",
        syncTitle = "Synchronisatie",
        syncRunning = "Bezig met synchroniseren…",
        syncLastRun = { status, time -> "Laatste keer: $status, $time" },
        syncNever = "Nog niet gesynchroniseerd.",
        syncDisabled = { reason -> "Synchroniseren staat uit: $reason" },
        previousDay = "Vorige dag",
        nextDay = "Volgende dag",
        readiness = "Gereedheid",
    ),
    v2 = NlV2,
)

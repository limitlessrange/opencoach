package dev.opencoach.mobile.i18n

/**
 * The words of ADR 0014 S29 (the sign on a planned session of today), S31 (the reason line in the hero) and S32 (the Herstel card's
 * 7-day clause), NL and EN. They sit beside [V3Dict], not in it: V3Dict's constructor is at the JVM's limit of 255 argument slots, so
 * a class with one more word does not load. [V3Dict] reaches them through the extension properties below, so the callers read them as
 * they read the rest of the v3 words.
 */
class ReasonDict(
    /** The hero line's lead: "Door ", "Ook door " (a mover the headline names was left out), "Niet voluit door " (NORMAL). */
    val reasonBecause: String,
    val reasonAlso: String,
    val reasonNotAll: String,
    /** The values line (no mover): "Ook ", " zijn in orde", " in orde", " lager", " hoger", ", de rest in orde", ", ". */
    val reasonAlsoValue: String,
    val reasonInOrder: String,
    val reasonInOrderOne: String,
    val reasonLower: String,
    val reasonHigher: String,
    val reasonRestOk: String,
    val reasonComma: String,
    /** S29: the sign on a planned session of today (Vandaag only). */
    val signHarder: String,
    val signBetterNot: (part: String) -> String,
    /** S32: the clause for a value in its 28-day range that is worse than the last 7 days. */
    val sevenDaysLower: String,
    val sevenDaysHigher: String,
    /** D16 (amended 2026-12-16): a failed fetch in the freshness readout; the web's `sync.failed`. */
    val syncFailed: String,
    /** BL-265 (P5): the line under "Er doet iets pijn" once a spot was reported today; `{spots}` = the names joined by a comma. */
    val spotNewToday: String,
    /** BL-263: the body page's section title over the due spots (v5 section 13.5; it was "Vandaag nog te beantwoorden"). */
    val askTitle: String,
    /** BL-263: the head of a spot page whose spot is not open any more but still has its question: the two sentences, "Op dit moment niet open." + "Eerdere keren zie je hieronder.". */
    val notOpenNow: String,
    val earlierBelow: String,
)

val NlReason = ReasonDict(
    reasonBecause = "Door ",
    reasonAlso = "Ook door ",
    reasonNotAll = "Niet voluit door ",
    reasonAlsoValue = "Ook ",
    reasonInOrder = " zijn in orde",
    reasonInOrderOne = " in orde",
    reasonLower = " lager",
    reasonHigher = " hoger",
    reasonRestOk = ", de rest in orde",
    reasonComma = ", ",
    signHarder = "Zwaarder dan je advies",
    signBetterNot = { "Liever niet: je $it" },
    sevenDaysLower = ", maar lager dan de laatste 7 dagen",
    sevenDaysHigher = ", maar hoger dan de laatste 7 dagen",
    syncFailed = "Ophalen lukte niet",
    spotNewToday = "Vandaag gemeld: {spots}. Morgen vragen we hoe het gaat.",
    askTitle = "Vergeleken met gisteren",
    notOpenNow = "Op dit moment niet open.",
    earlierBelow = "Eerdere keren zie je hieronder.",
)

val EnReason = ReasonDict(
    reasonBecause = "Because of ",
    reasonAlso = "Also because of ",
    reasonNotAll = "Not all out because of ",
    reasonAlsoValue = "Also ",
    reasonInOrder = " look good",
    reasonInOrderOne = " looks good",
    reasonLower = " lower",
    reasonHigher = " higher",
    reasonRestOk = ", the rest looks good",
    reasonComma = ", ",
    signHarder = "Harder than your advice",
    signBetterNot = { "Better not: your $it" },
    sevenDaysLower = ", but lower than the last 7 days",
    sevenDaysHigher = ", but higher than the last 7 days",
    syncFailed = "Fetching didn't work",
    spotNewToday = "Reported today: {spots}. Tomorrow we ask how it is.",
    askTitle = "Compared with yesterday",
    notOpenNow = "Not open at the moment.",
    earlierBelow = "You can see earlier times below.",
)

private val V3Dict.reasonWords: ReasonDict get() = if (this === NlV3) NlReason else EnReason

val V3Dict.reasonBecause: String get() = reasonWords.reasonBecause
val V3Dict.reasonAlso: String get() = reasonWords.reasonAlso
val V3Dict.reasonNotAll: String get() = reasonWords.reasonNotAll
val V3Dict.reasonAlsoValue: String get() = reasonWords.reasonAlsoValue
val V3Dict.reasonInOrder: String get() = reasonWords.reasonInOrder
val V3Dict.reasonInOrderOne: String get() = reasonWords.reasonInOrderOne
val V3Dict.reasonLower: String get() = reasonWords.reasonLower
val V3Dict.reasonHigher: String get() = reasonWords.reasonHigher
val V3Dict.reasonRestOk: String get() = reasonWords.reasonRestOk
val V3Dict.reasonComma: String get() = reasonWords.reasonComma
val V3Dict.signHarder: String get() = reasonWords.signHarder
val V3Dict.signBetterNot: (part: String) -> String get() = reasonWords.signBetterNot
val V3Dict.sevenDaysLower: String get() = reasonWords.sevenDaysLower
val V3Dict.sevenDaysHigher: String get() = reasonWords.sevenDaysHigher
val V3Dict.syncFailed: String get() = reasonWords.syncFailed
val V3Dict.spotNewToday: String get() = reasonWords.spotNewToday
val V3Dict.askTitle: String get() = reasonWords.askTitle
val V3Dict.notOpenNow: String get() = reasonWords.notOpenNow
val V3Dict.earlierBelow: String get() = reasonWords.earlierBelow

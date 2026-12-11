package dev.garmincoach.mobile.i18n

/**
 * The words of the weigh days (ADR 0022 F25, design D80 section 6 `docs/design/v4/weigh-days.md`), copied verbatim, key by key.
 * `WeighWordsParityTest` parses the table and fails (never skips) when this file and the document differ by one character or one key.
 * The R-1 rewrites of `notify.weigh.value` and `notify.type.T2.sub` live once, in [NotifyDict] (notifications.md section 6.1). `{name}` is a placeholder.
 */
typealias WeighWords = DeviceCalendarDict

val Lang.weigh: WeighWords get() = if (this == Lang.NL) NlWeigh else EnWeigh

val NlWeigh = WeighWords(
    mapOf(
        "profile.weighDays" to "Weegdagen",
        "profile.weighDays.none" to "Geen vaste dagen",
        "profile.weighDays.note" to "Op deze dagen staat Wegen in je week. Een weging telt zodra hij in Garmin Connect staat.",
        "week.weigh" to "Wegen",
        "week.weigh.line" to "{weigh} · {state}",
        "week.weigh.planned" to "'s ochtends",
        "week.weigh.done" to "✓ gewogen",
        "week.weigh.spokenDone" to "Wegen: gewogen",
        "notify.weigh.PLAN" to "Op je weegdagen",
        "notify.weigh.value.plan" to "Op je weegdagen · {days}",
        "notify.type.T2.sub.plan" to "Op je weegdagen 's ochtends, als je die dag nog niet gewogen bent. Schommelt je gewicht veel, dan soms een extra keer.",
        "notify.weigh.planNote" to "Je weegdagen staan ook in je week.",
    ),
)

val EnWeigh = WeighWords(
    mapOf(
        "profile.weighDays" to "Weigh days",
        "profile.weighDays.none" to "No set days",
        "profile.weighDays.note" to "Your week shows a weigh-in on these days. A weigh-in counts once it's in Garmin Connect.",
        "week.weigh" to "Weigh-in",
        "week.weigh.line" to "{weigh} · {state}",
        "week.weigh.planned" to "in the morning",
        "week.weigh.done" to "✓ done",
        "week.weigh.spokenDone" to "Weigh-in: done",
        "notify.weigh.PLAN" to "On your weigh days",
        "notify.weigh.value.plan" to "On your weigh days · {days}",
        "notify.type.T2.sub.plan" to "On your weigh days in the morning, if you haven't weighed in that day. If your weight moves around a lot, sometimes an extra one.",
        "notify.weigh.planNote" to "Your weigh days also show in your week.",
    ),
)

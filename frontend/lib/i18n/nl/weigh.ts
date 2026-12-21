// D80 (docs/design/v4/weigh-days.md section 6, frozen by ADR 0022 F25 and ADR 0031 A6): copied verbatim, flat keys as in the
// table. tests/weighWordsParity.test.ts parses the table and fails when a row differs.
// The R-1 rewrites of the D79 rows (notify.weigh.value, notify.type.T2.sub) live in the generated notify dictionary only.
export const weigh = {
    "profile.weighDays": "Weegdagen",
    "profile.weighDays.none": "Geen vaste dagen",
    "profile.weighDays.note": "Op deze dagen staat Wegen in je week. Een weging telt zodra hij in Garmin Connect staat.",
    "week.weigh": "Wegen",
    "week.weigh.line": "{weigh} · {state}",
    "week.weigh.planned": "'s ochtends",
    "week.weigh.done": "✓ gewogen",
    "week.weigh.spokenDone": "Wegen: gewogen",
    "notify.weigh.PLAN": "Op je weegdagen",
    "notify.weigh.value.plan": "Op je weegdagen · {days}",
    "notify.type.T2.sub.plan": "Op je weegdagen 's ochtends, als je die dag nog niet gewogen bent. Schommelt je gewicht veel, dan soms een extra keer.",
    "notify.weigh.planNote": "Je weegdagen staan ook in je week.",
};

import type { Dict } from "../nl";

// D80 section 6, English column; see nl/weigh.ts.
export const weigh: Dict["weigh"] = {
    "profile.weighDays": "Weigh days",
    "profile.weighDays.none": "No set days",
    "profile.weighDays.note": "Your week shows a weigh-in on these days. A weigh-in counts once it's in Garmin Connect.",
    "week.weigh": "Weigh-in",
    "week.weigh.line": "{weigh} · {state}",
    "week.weigh.planned": "in the morning",
    "week.weigh.done": "✓ done",
    "week.weigh.spokenDone": "Weigh-in: done",
    "notify.weigh.PLAN": "On your weigh days",
    "notify.weigh.value.plan": "On your weigh days · {days}",
    "notify.type.T2.sub.plan": "On your weigh days in the morning, if you haven't weighed in that day. If your weight moves around a lot, sometimes an extra one.",
    "notify.weigh.planNote": "Your weigh days also show in your week.",
};

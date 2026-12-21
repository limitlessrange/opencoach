// "Which spot is asked" (design v5 §13.5, BL-263 and BL-295): the ONE rule behind the Vandaag card's questions, the "Nog N zere plekken"
// link, the spot page and the feel block's due rows. The app's twin is `SpotAsk.kt`.
//
// A spot that was open BEFORE today is asked, or one that has an answer of today (stored, "Weg" too, or held in the day's queue).
// A spot reported for the first time today (`since == today`, no answer) is asked nowhere: there is no yesterday to compare with,
// and the server refuses the answer (409 NO_FOLLOW_UP, `BodyEpisodes.openBeforeToday`).

/** The spot began before `date` (the status date, the sync zone's today). Calendar dates are ISO strings: they compare as text. */
export const openBeforeToday = (since: string, date: string): boolean => since < date;

/** Due: open before today and not answered yet today. */
export const isDue = (spot: { since: string; answeredToday: boolean }, date: string): boolean => !spot.answeredToday && openBeforeToday(spot.since, date);

/**
 * Asked at all today: due, or it has an answer of today. `answeredParts` = the parts the status or the day's queue holds an answer for
 * (a held answer too), so a spot answered "Weg" and reported again today (day 1) stays correctable.
 */
export const isAsked = (spot: { part: string; since: string; answeredToday: boolean }, date: string, answeredParts: ReadonlySet<string>): boolean =>
  spot.answeredToday || answeredParts.has(spot.part) || openBeforeToday(spot.since, date);

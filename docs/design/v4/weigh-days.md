# Weigh days in the week plan (owner 2026-12-02; D80)

- Status: **design ruling for both clients** (designer, 2026-12-02; app first, ADR 0028). The data (§7) and the T2
  rule (§5) need the architect (ADR 0031 freezes §6.1). Amends `week-coach.md` §2.1, §2.4, §4, §13;
  `notifications.md` §2.3, §6.1; `food-goal.md` §2.3.
- Input: owner "I try to weigh 3 times a week … add it in the week plan to weigh"; lead intent. Code read: app
  `PlanScreen.kt`, `WeightPage.kt`, `CoachSettings.kt`, `FixedMealPages.kt`, `GcChoices.kt`; web `week/Day.tsx`,
  `settings/FixedMealsGroup.tsx`, `notify/NotificationSettings.tsx`.
- No new colour, token or glyph. No weight number in this design (Week is seen on shared screens).

## 1. Where the person picks the days

A **coach profile** setting (`weighDays`, ISO weekdays; empty = no plan), beside "Afvallen of aankomen", usable
with the coach off. One editor, two doors:

| place | what | target |
|---|---|---|
| Settings › Coach › Wat de coach van je weet | read row `profile.weighDays` directly after "Afvallen of aankomen"; the form field in the same place, after "Hoe snel" and its note | the field itself (Opslaan, D2) |
| Gewicht (app and web) | door row `profile.weighDays` · value, after the "Afvallen of aankomen" door | profile form, scrolled and focused to the field (app `coach/coach-edit:weighDays`, web `?edit=weighDays`, as `:pace`) |
| Meldingen › Weegmoment page | row `profile.weighDays` · value (§5) | same deep link; Opslaan returns to Meldingen |

Not on Week (it shows the result) nor Vandaag (F24.6). Value: `{days}` as in `fixedMeal.line` (short names, ", ",
all seven `fixedMeal.everyDay`), capitalised when it opens the value ("Ma, wo, vr"); empty `profile.weighDays.none`.

## 2. The picker

```
Weegdagen                                                  <- legend, subhead ink2 (as "Hoe snel")
[ ✓ Ma ] [   Di ] [ ✓ Wo ] [   Do ]                        <- 4 + 3 equal cells, 44 pt, gap 8
[ ✓ Vr ] [   Za ] [   Zo ]
Op deze dagen staat Wegen in je week. Een weging telt      <- profile.weighDays.note, foot 13 ink2
zodra hij in Garmin Connect staat.
```
- **Seven independent toggles** (app `Role.Checkbox`, web native checkboxes in a `fieldset`), spoken with the long
  weekday. Selected = D72's answer look (knob + `edge` ring + ink ✓ + 640), not `GcFilterChips`' ink fill: three ink
  blocks would out-shout the form's one Opslaan (D6).
- **Equal-width grid, never a flow:** a flowing row reflows when the ✓ widens a chip and moves the next day under the
  thumb (the fixed-meal "Dagen" picker does this today). One row of 7 at a field width ≥ 600 (web 38rem), else 4 + 3
  (phone 393: cells 84; iPad sheet 548). AX sizes and web 200 %: 7 checkbox rows with long names, as "Maaltijden in
  je plan".
- No preset and no coach suggestion in v1; the empty default leaves Week unchanged for people who do not weigh.

## 3. The Week item

The **last line of the day's plan cell**, after workouts and meals, in the **meal-line grammar**: label 560 ink2, the
rest 400 ink, indented to the title column (52), min height 24, top 2, not tappable.

```
Wo 2 dec
▕░▓▓▓▓▓░▓▓▓▓▓▓▓▓▓▓▓░░░▏
07:00  Kracht onderlichaam                               ⌄
       ▁▃▅ Gewoon · 45 min
       Avondeten · Kip uit de oven
       Wegen · 's ochtends                                  <- planned (today, future, and a missed past day)
       Wegen · ✓ gewogen                                    <- a weigh-in of that local date exists
```
- **Why last.** Placed first it sits on the day's first baseline (the ledger aligns it with the date) and reads as
  the day's main item. No time in the 52 column, no stair, no 600 title: those make a session. No scale icon.
- **States.** Unplanned day: no line. Planned, no weigh-in: `week.weigh.planned` on every day, past included: a
  missed day looks exactly like a planned one, as a past PLANNED workout keeps its time and shows no status (no
  "gemist", no red, no count). Done: `week.weigh.done` (✓ + no-break space). Two weigh-ins: one line, still ✓.
- **A weigh-in on an unplanned day is not shown.** Week shows the plan and what happened to it (it shows no
  unplanned activity either); Gewicht is the log; a daily weigher would otherwise get seven lines.
- **Every view** (NONE, GENERATING, FAILED, DRAFT, ACCEPTED, Volgende week): the days come from the profile. No plan
  and no calendar (D49: no day list): only the weigh days are drawn, date head + line. Eerder deze week rows are
  unchanged; the line shows when expanded.
- **Wide ledger / iPad landscape 1180:** the same line, last in the plan cell; iPad portrait = phone layout.
- **AX5:** wraps after " · ", never inside "Wegen" or "✓ gewogen". Spoken after that day's meals; done reads
  `week.weigh.spokenDone` (VoiceOver would say "vinkje").
- **Height budget (§2.1):** + 26 pt per line; ≤ 2480 pt with three weigh days (was 2400).
- **Plan changed mid-week:** every day of the shown week reads the current days (no history). A removed day loses
  its line even if weighed (Gewicht keeps the weigh-in); an added past day shows planned or ✓.

## 4. Edge states

| case | what the person sees |
|---|---|
| no Garmin scale | nothing changes: the note says a weigh-in counts once it is in Garmin Connect; Gewicht's `weight.source` explains manual entry |
| no weigh-in ever (`weight.none`) | the picker works; Week shows planned lines; T2 as §5 |
| T2 off or Alles uit | Week still shows the lines (a plan, not a reminder) |
| weigh-in at 22:00 / 00:30 | counts for that sync-zone date (Garmin's calendar date rule) |
| no Garmin key / sync down | lines stay planned; T4 covers the connection |

## 5. Meldingen T2 (notifications.md §2.3, §6.1)

```
Soorten                                                (weigh days set)
  Weegmoment              Op je weegdagen · ma, wo, vr ›
  Op je weegdagen 's ochtends, als je die dag nog niet gewogen bent. …   <- notify.type.T2.sub.plan
page:  Op je weegdagen                          ✓      <- one ✓ list: notify.weigh.PLAN
       Uit                                             <- notify.weigh.OFF
       Weegdagen                       Ma, wo, vr ›    <- door §1
       Je weegdagen staan ook in je week. Je gewicht staat nooit in een melding.
```
- **Days set:** value `notify.weigh.value.plan` (or `notify.weigh.OFF`), sub `notify.type.T2.sub.plan`. The two
  lists become one ✓ list (Op je weegdagen | Uit) plus the Weegdagen row; web one select + the row. "Op je
  weegdagen" writes the stored `weighCadence` if not OFF, else `suggestedWeighCadence`; clearing the days brings the
  cadence back.
- **No days:** D79 unchanged, plus the Weegdagen row ("Geen vaste dagen") only if R-1 is ruled.
- **Push words unchanged:** `push.weighIn.body` ("… Eén keer is genoeg.") fits a planned morning.
- **Rule for ADR 0031:** on a planned day T2 is due in the morning (end of quiet hours to 12:00, at least 2 h) only if
  no weigh-in of that date exists after the refresh; priority and the cap hold it within the window, never into the
  next day (A2.4's "day after" would be unplanned). Ledger subject `plan:<date>`: editing the plan never sends twice.

## 6. Words (keys in the house style; both clients, parity tests)

| key | NL | EN |
|---|---|---|
| profile.weighDays | Weegdagen | Weigh days |
| profile.weighDays.none | Geen vaste dagen | No set days |
| profile.weighDays.note | Op deze dagen staat Wegen in je week. Een weging telt zodra hij in Garmin Connect staat. | Your week shows a weigh-in on these days. A weigh-in counts once it's in Garmin Connect. |
| week.weigh | Wegen | Weigh-in |
| week.weigh.line | {weigh} · {state} | {weigh} · {state} |
| week.weigh.planned | 's ochtends | in the morning |
| week.weigh.done | ✓ gewogen | ✓ done |
| week.weigh.spokenDone | Wegen: gewogen | Weigh-in: done |
| notify.weigh.PLAN | Op je weegdagen | On your weigh days |
| notify.weigh.value.plan | Op je weegdagen · {days} | On your weigh days · {days} |
| notify.type.T2.sub.plan | Op je weegdagen 's ochtends, als je die dag nog niet gewogen bent. Schommelt je gewicht veel, dan soms een extra keer. | On your weigh days in the morning, if you haven't weighed in that day. If your weight moves around a lot, sometimes an extra one. |
| notify.weigh.planNote | Je weegdagen staan ook in je week. | Your weigh days also show in your week. |

Only with R-1 (§8): `notify.weigh.day` and `notify.weigh.anyDay` go; `notify.weigh.value` becomes `{cadence}`;
`notify.type.T2.sub` becomes "Een herinnering als je een tijd niet gewogen bent. Schommelt je gewicht veel, dan soms
een extra keer." / "A reminder if you haven't weighed in for a while. If your weight moves around a lot, sometimes an
extra one." Reused: `fixedMeal.everyDay`, `notify.weigh.OFF`, `notify.weigh.note`, `profile.saved`, `action.notSaved`.

## 7. Data the clients need (proposal for the architect)

1. Coach profile: `weighDays: [1-7]` (ISO, distinct, sorted; `[]` = none), in `GET`/`PUT /api/coach/profile`.
2. `GET /api/week` day: `weighIn: "PLANNED" | "DONE" | null` (null = not a weigh day under the current plan; the
   server decides so both clients agree and no weight value is sent to Week).
3. `GET /api/notifications/settings` echoes `weighDays` read-only (the page needs one read).

## 8. Rulings the lead should make

- **R-1 (rule change): retire `weighDay`.** Else one screen holds "Weegdag" (D79, one day) and "Weegdagen" (the
  plan), near-identical words with different meanings. One fixed day = a plan of one day; without a plan T2 is the
  cadence on any day. Lost: "every 2 weeks on Sunday". `weighDay` shipped today; a WEEKLY + day row migrates to
  `weighDays = [day]`. Fallback: no Weegdagen row on the T2 page while no days are set.
- **R-2: A5 with a plan.** Extra pushes (grip NOISY) only on unplanned days, the 3 per ISO week counting planned
  ones; a 3-day plan gets none.
- **R-3:** the fixed-meal "Dagen" picker adopts §2's grid and selected look (same reflow bug). **Done** (D81
  amendment 2026-12-02, `polish-b1.md` §5 N8): ruled there, built in backlog batch 1 (app `FixedMealPages.kt` takes
  `GcDayToggles`; web `FixedMealsGroup.tsx` shares `WeighDaysPicker`'s grid as one `DayGrid`). No new word.
